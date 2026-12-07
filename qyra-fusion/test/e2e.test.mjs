/**
 * 端到端集成（AC3 + AC5⑥ + AC7⑤ 的服务端部分）：真起服务、真 SSE。
 *
 * 覆盖：prompt → 流式 → 工具卡 → ASK（零副作用）→ 批准 → 写盘 → 产物 → 预览刷新 → end；
 * 拒绝路径；`degraded` 写禁；`Last-Event-ID` 续传；产物取件。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import crypto from 'node:crypto';
import os from 'node:os';
import path from 'node:path';
import { resolveConfig } from '../src/config.mjs';
import { seedDemo, startServer } from '../bin/qyra.mjs';

const sleep = (ms) => new Promise((resolve) => { setTimeout(resolve, ms); });

/**
 * @param {string=} tag
 * @returns {Promise<{app: any, dir: string, config: any}>}
 */
async function boot(tag = 'e2e', seed = false) {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), `qyra-${tag}-`));
  const config = resolveConfig([
    '--port', '0', '--data', dir, '--poll-ms', '20', '--debounce-ms', '40', '--demo',
  ]);
  const app = await startServer(config);
  if (seed) await seedDemo(app.ctx);
  return { app, dir, config };
}

/**
 * @param {string} base
 * @param {string} method
 * @param {Record<string, unknown>} args
 * @returns {Promise<any>} `result`
 */
async function rpc(base, method, args = {}) {
  const response = await fetch(`${base}/v1/rpc`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({
      type: 'client-request', rpcId: `r-${method}`, method, payload: { args },
    }),
  });
  const body = await response.json();
  assert.equal(response.status, 200, `${method} 应返回 200`);
  return body.result;
}

/**
 * 打开一条 SSE 连接并持续收集帧。
 * @param {string} base
 * @param {string} sessionId
 * @param {number|null=} lastEventId
 * @returns {{frames: any[], waitFor: (pred: (f: any) => boolean, ms?: number) => Promise<any>,
 *   typeSeqs: () => string[], close: () => void}}
 */
function collect(base, sessionId, lastEventId = null) {
  const controller = new AbortController();
  /** @type {any[]} */
  const frames = [];
  const headers = { accept: 'text/event-stream' };
  if (lastEventId !== null) headers['last-event-id'] = String(lastEventId);
  const reading = (async () => {
    const response = await fetch(`${base}/v1/events?sessionId=${encodeURIComponent(sessionId)}`, {
      headers, signal: controller.signal,
    });
    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    for (;;) {
      // eslint-disable-next-line no-await-in-loop
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      let index = buffer.indexOf('\n\n');
      while (index >= 0) {
        const block = buffer.slice(0, index);
        buffer = buffer.slice(index + 2);
        const event = /^event: (.+)$/m.exec(block);
        const data = /^data: (.+)$/m.exec(block);
        const id = /^id: (\d+)$/m.exec(block);
        if (event) {
          frames.push({
            event: event[1],
            id: id ? Number(id[1]) : null,
            data: data ? JSON.parse(data[1]) : null,
            block,
          });
        }
        index = buffer.indexOf('\n\n');
      }
    }
  })().catch(() => {});
  const waitFor = async (predicate, ms = 6000) => {
    const started = Date.now();
    while (Date.now() - started < ms) {
      const found = frames.find(predicate);
      if (found) return found;
      // eslint-disable-next-line no-await-in-loop
      await sleep(15);
    }
    throw new Error(`等待事件超时；已收到：${frames.map((f) => `${f.event}:${f.data && f.data.type}`).join(',')}`);
  };
  const typeSeqs = () => frames.map((frame) => (frame.event === 'open'
    ? 'open'
    : `${frame.data.type || frame.event}@${frame.id}`));
  return {
    frames, waitFor, typeSeqs, close: () => controller.abort(),
  };
}

/**
 * @param {string} file
 * @returns {Promise<string|null>}
 */
async function hashOf(file) {
  try {
    const buffer = await fsp.readFile(file);
    return crypto.createHash('sha256').update(buffer).digest('hex');
  } catch {
    return null;
  }
}

/**
 * @param {string} dir
 * @returns {Promise<boolean>}
 */
async function hasSourceDir(dir) {
  try {
    const entries = await fsp.readdir(dir, { withFileTypes: true });
    for (const entry of entries) {
      if (!entry.isDirectory()) continue;
      if (entry.name === 'source') return true;
      // eslint-disable-next-line no-await-in-loop
      if (await hasSourceDir(path.join(dir, entry.name))) return true;
    }
    return false;
  } catch {
    return false;
  }
}

test('完整回合：流式 → ASK（零副作用）→ 批准 → 写盘 → 产物 → 预览刷新 → end', async () => {
  const { app, config } = await boot();
  const demoFile = path.join(config.workspaceRoot, 'demo', 'index.html');
  try {
    await fsp.mkdir(path.join(config.workspaceRoot, 'demo'), { recursive: true });
    await fsp.writeFile(demoFile, '<!doctype html><h1>改前</h1>', 'utf8');
    const hashBefore = await hashOf(demoFile);
    const listBefore = await fsp.readdir(path.join(config.workspaceRoot, 'demo'));

    const created = await rpc(app.url, 'session.create', { title: '改主色' });
    const sessionId = created.value.session.id;
    // 用户打开预览 ⇒ 内核开始监听入口文件（双次确认轮询）
    const opened = await rpc(app.url, 'preview.open', { sessionId, path: 'demo/index.html' });
    assert.equal(opened.ok, true);
    assert.equal(opened.value.preview.entry, 'demo/index.html');
    const stream = collect(app.url, sessionId);
    await stream.waitFor((frame) => frame.event === 'open');

    const accepted = await rpc(app.url, 'prompt.send', { sessionId, text: '把首页按钮改成主色' });
    assert.equal(accepted.ok, true);
    assert.ok(accepted.value.turnId.startsWith('t_'));
    assert.ok(accepted.value.acceptedSeq >= 1, '受理即返回 acceptedSeq');
    assert.equal(
      stream.frames.some((frame) => frame.event === 'end'),
      false,
      'prompt.send 必须"受理即返回"，不能等回合结束',
    );

    // 流式增量
    const delta = await stream.waitFor((frame) => frame.data?.type === 'message.delta');
    assert.ok(typeof delta.data.payload.chunk === 'string');

    // 工具卡（decision 已填）
    const toolCall = await stream.waitFor((frame) => frame.data?.type === 'tool.call');
    assert.equal(toolCall.data.payload.toolName, 'fs.write');
    assert.equal(toolCall.data.payload.decision, 'ASK');
    assert.equal(toolCall.data.payload.argsRedacted, true);
    assert.equal('args' in toolCall.data.payload, false, '事件里不得出现 args 原文');

    // 审批弹层所需字段
    const approval = await stream.waitFor((frame) => frame.data?.type === 'approval.requested');
    const pending = approval.data.payload;
    for (const key of ['id', 'sessionId', 'callId', 'toolName', 'capabilities', 'mode',
      'title', 'summary', 'argsPreview', 'rememberablePatterns', 'createdAt', 'expiresAt', 'status']) {
      assert.ok(key in pending, `PendingApproval 缺字段：${key}`);
    }
    assert.equal(pending.status, 'pending');
    assert.ok(pending.argsPreview.path === 'demo/index.html');

    // —— AC3：挂起期间零副作用 ——
    assert.equal(await hashOf(demoFile), hashBefore, 'ASK 期间目标文件 sha256 必须不变');
    assert.deepEqual(await fsp.readdir(path.join(config.workspaceRoot, 'demo')), listBefore);
    assert.equal(await hasSourceDir(config.artifactsRoot), false, '不得产生 source/ 子目录');
    const eventsBefore = await fsp.readFile(
      path.join(config.dataRoot, 'sessions', sessionId, 'events.jsonl'), 'utf8',
    );
    assert.equal(eventsBefore.includes('artifact.created'), false, '挂起期间不得出现 artifact.created');

    // 批准一次
    const allowed = await rpc(app.url, 'approval.respond', {
      sessionId, pendingId: pending.id, decision: 'allow_once',
    });
    assert.equal(allowed.ok, true);
    assert.equal(allowed.value.resumed, true);
    assert.equal(allowed.value.executed.status, 'ok');

    await stream.waitFor((frame) => frame.data?.type === 'approval.resolved');
    const artifactFrame = await stream.waitFor((frame) => frame.data?.type === 'artifact.created');
    const artifact = artifactFrame.data.payload;
    assert.equal(artifact.project, 'demo');
    assert.equal(artifact.fileName, 'index.html');
    assert.ok(artifact.sha256.length === 64);
    assert.equal(artifact.uri, `/v1/artifacts/${artifact.id}/raw`);

    const refresh = await stream.waitFor((frame) => frame.data?.type === 'preview.refresh');
    assert.equal(refresh.data.payload.entry, 'demo/index.html');
    assert.equal(refresh.data.payload.reason, 'watcher');
    assert.ok(refresh.data.payload.merged >= 1);

    const end = await stream.waitFor((frame) => frame.event === 'end');
    assert.equal(end.data.payload.reason, 'done');
    assert.ok(end.id > refresh.id, 'preview.refresh 必须先于 end');

    // 文件已写、内容与产物一致
    assert.notEqual(await hashOf(demoFile), hashBefore);
    const written = await fsp.readFile(demoFile, 'utf8');
    assert.ok(written.includes('#2f6fed'), '主色已改');
    assert.equal(await hashOf(artifact.path), artifact.sha256);

    // 全序列次序
    const order = stream.typeSeqs();
    const indexOf = (label) => order.findIndex((item) => item.startsWith(label));
    assert.ok(indexOf('message.delta') >= 0, `缺 message.delta：${order.join(',')}`);
    assert.ok(indexOf('message.delta') < indexOf('tool.call'));
    assert.ok(indexOf('tool.call') < indexOf('approval.requested'));
    assert.ok(indexOf('approval.requested') < indexOf('approval.resolved'));
    assert.ok(indexOf('approval.resolved') < indexOf('artifact.created'));
    assert.ok(indexOf('artifact.created') < indexOf('preview.refresh'));
    assert.ok(indexOf('preview.refresh') < indexOf('end'));

    // AC5⑥ 产物取件
    const raw = await fetch(`${app.url}${artifact.uri}`);
    assert.equal(raw.status, 200);
    assert.ok(String(raw.headers.get('content-type')).startsWith('text/html'));
    assert.equal(raw.headers.get('x-content-type-options'), 'nosniff');
    const bytes = Buffer.from(await raw.arrayBuffer());
    assert.equal(crypto.createHash('sha256').update(bytes).digest('hex'), artifact.sha256);

    const download = await fetch(`${app.url}${artifact.uri}?download=1`);
    assert.ok(String(download.headers.get('content-disposition')).startsWith('attachment'));

    // 预览路由带 CSP 且不含远程 URL
    const preview = await fetch(`${app.url}/preview/${sessionId}/demo/index.html`);
    assert.equal(preview.status, 200);
    const csp = String(preview.headers.get('content-security-policy'));
    assert.ok(csp.length > 0);
    assert.equal(/https?:\/\//.test(csp), false, 'CSP 不得包含远程来源');
    assert.ok(csp.includes("connect-src 'none'"));

    // 会话投影一致
    const snapshot = await rpc(app.url, 'session.get', { sessionId });
    assert.equal(snapshot.value.messages.length >= 2, true);
    assert.equal(snapshot.value.preview.entry, 'demo/index.html');
    assert.ok(snapshot.value.preview.lastRefreshSeq >= refresh.id);
    stream.close();
  } finally {
    await app.close();
  }
});

test('AC3 拒绝路径：deny → policy.denied_by_user 且仍无副作用', async () => {
  const { app, config } = await boot('deny');
  const demoFile = path.join(config.workspaceRoot, 'demo', 'index.html');
  try {
    await fsp.mkdir(path.join(config.workspaceRoot, 'demo'), { recursive: true });
    await fsp.writeFile(demoFile, '<h1>keep</h1>', 'utf8');
    const hashBefore = await hashOf(demoFile);
    const created = await rpc(app.url, 'session.create', { title: '拒绝' });
    const sessionId = created.value.session.id;
    const stream = collect(app.url, sessionId);
    await stream.waitFor((frame) => frame.event === 'open');
    await rpc(app.url, 'prompt.send', { sessionId, text: '改主色' });
    const approval = await stream.waitFor((frame) => frame.data?.type === 'approval.requested');
    const denied = await rpc(app.url, 'approval.respond', {
      sessionId, pendingId: approval.data.payload.id, decision: 'deny',
    });
    assert.equal(denied.ok, true);
    assert.equal(denied.value.executed, null);
    const result = await stream.waitFor((frame) => frame.data?.type === 'tool.result');
    assert.equal(result.data.payload.status, 'denied');
    assert.equal(result.data.payload.errorCode, 'policy.denied_by_user');
    const end = await stream.waitFor((frame) => frame.event === 'end');
    assert.equal(end.data.payload.reason, 'denied');
    assert.equal(await hashOf(demoFile), hashBefore, '拒绝后文件必须不变');
    stream.close();
  } finally {
    await app.close();
  }
});

test('PLAN 模式拦截设备控制（不发弹层，直接 errors + end denied）', async () => {
  const { app } = await boot('plan');
  try {
    const created = await rpc(app.url, 'session.create', { title: 'PLAN', mode: 'PLAN' });
    const sessionId = created.value.session.id;
    const stream = collect(app.url, sessionId);
    await stream.waitFor((frame) => frame.event === 'open');
    await rpc(app.url, 'prompt.send', { sessionId, text: '点击屏幕坐标 (100,200)' });
    const toolCall = await stream.waitFor((frame) => frame.data?.type === 'tool.call');
    assert.equal(toolCall.data.payload.toolName, 'device.tap');
    assert.equal(toolCall.data.payload.decision, 'DENY');
    assert.equal(toolCall.data.payload.decisionCode, 'policy.denied_by_plan');
    assert.equal(
      stream.frames.some((frame) => frame.data?.type === 'approval.requested'),
      false,
      'PLAN 不应出现审批弹层',
    );
    const error = await stream.waitFor((frame) => frame.event === 'error');
    assert.equal(error.data.payload.code, 'policy.denied_by_plan');
    const end = await stream.waitFor((frame) => frame.event === 'end');
    assert.equal(end.data.payload.reason, 'denied');
    const pending = await rpc(app.url, 'approval.list', { sessionId });
    assert.equal(pending.value.pending.length, 0);
    stream.close();
  } finally {
    await app.close();
  }
});

test('AUTO 模式下设备控制仍降级 ASK（D15）', async () => {
  const { app } = await boot('auto');
  try {
    const created = await rpc(app.url, 'session.create', { title: 'AUTO', mode: 'AUTO' });
    const sessionId = created.value.session.id;
    const stream = collect(app.url, sessionId);
    await stream.waitFor((frame) => frame.event === 'open');
    await rpc(app.url, 'prompt.send', { sessionId, text: '点击屏幕' });
    const approval = await stream.waitFor((frame) => frame.data?.type === 'approval.requested');
    assert.equal(approval.data.payload.toolName, 'device.tap');
    assert.deepEqual(approval.data.payload.capabilities, ['CONTROL_DEVICE']);
    const list = await rpc(app.url, 'approval.list', { sessionId });
    assert.equal(list.value.pending.length, 1);
    // 清理：拒绝掉，避免回合悬挂
    await rpc(app.url, 'approval.respond', {
      sessionId, pendingId: approval.data.payload.id, decision: 'deny',
    });
    stream.close();
  } finally {
    await app.close();
  }
});

test('degraded 主机禁止写入类操作（biz.degraded_write_forbidden）', async () => {
  const { app } = await boot('degraded');
  try {
    const created = await rpc(app.url, 'session.create', { title: '降级' });
    const sessionId = created.value.session.id;
    const upsert = await rpc(app.url, 'host.upsert', {
      label: '不可达主机', baseUrl: 'http://127.0.0.1:9', kind: 'remote',
    });
    assert.equal(upsert.ok, true);
    const hostId = upsert.value.host.id;
    assert.equal('token' in upsert.value.host, false, 'token 不得外发');

    const selected = await rpc(app.url, 'host.select', { hostId });
    assert.equal(selected.ok, true);
    assert.equal(selected.value.state, 'degraded');

    // 内置本机不可被 upsert 改名（否则顶栏"本机"会被误写成远程标签）
    const localBefore = (await fetch(`${app.url}/v1/capabilities`).then((res) => res.json()))
      .value.hosts.find((host) => host.id === 'h_local');
    const rename = await rpc(app.url, 'host.upsert', { label: '远程·不可达' });
    assert.equal(rename.ok, true);
    assert.equal(rename.value.host.id, 'h_local');
    assert.equal(rename.value.host.label, localBefore.label, '本机标签必须保持不变');
    const hostsAfter = (await fetch(`${app.url}/v1/capabilities`).then((res) => res.json())).value.hosts;
    assert.equal(hostsAfter.filter((host) => host.id === 'h_local').length, 1, '本机不得被复制/覆盖');

    // 把会话挂到降级主机上（真值以 hostId 为准）
    const moved = await rpc(app.url, 'session.create', { title: '远程会话', hostId });
    assert.equal(moved.ok, true);
    const remoteSessionId = moved.value.session.id;
    const write = await rpc(app.url, 'tool.invoke', {
      sessionId: remoteSessionId, toolName: 'fs.write', args: { path: 'demo/x.txt', content: 'x' },
    });
    assert.equal(write.ok, false);
    assert.equal(write.error.code, 'biz.degraded_write_forbidden');

    // 只读仍然允许
    const read = await rpc(app.url, 'tool.invoke', { sessionId: remoteSessionId, toolName: 'fs.list', args: {} });
    assert.equal(read.ok, true);

    // prompt 也应被拒
    const prompt = await rpc(app.url, 'prompt.send', { sessionId: remoteSessionId, text: '你好' });
    assert.equal(prompt.ok, false);
    assert.equal(prompt.error.code, 'biz.degraded_write_forbidden');
    void sessionId;
  } finally {
    await app.close();
  }
});

test('Last-Event-ID 续传：重连后收到的 seq 集合与断开前交集为空', async () => {
  const { app } = await boot('resume');
  try {
    const created = await rpc(app.url, 'session.create', { title: '续传', mode: 'AUTO' });
    const sessionId = created.value.session.id;
    const first = collect(app.url, sessionId);
    await first.waitFor((frame) => frame.event === 'open');
    await rpc(app.url, 'prompt.send', { sessionId, text: '你好' });
    const ask = await first.waitFor((frame) => frame.data?.type === 'approval.requested');
    await rpc(app.url, 'approval.respond', {
      sessionId, pendingId: ask.data.payload.id, decision: 'allow_once',
    });
    await first.waitFor((frame) => frame.event === 'end');
    const receivedBefore = first.frames.filter((frame) => frame.id !== null).map((frame) => frame.id);
    assert.ok(receivedBefore.length >= 4);
    const cursor = receivedBefore[receivedBefore.length - 1];
    first.close();

    // 断开期间继续产生帧
    await rpc(app.url, 'mode.set', { sessionId, mode: 'AUTO' });
    await rpc(app.url, 'mode.set', { sessionId, mode: 'PLAN' });

    const resumed = collect(app.url, sessionId, cursor);
    const open = await resumed.waitFor((frame) => frame.event === 'open');
    assert.equal(open.id, null, 'open 帧不带 id:');
    assert.equal(open.data.resumeFrom, cursor);
    await sleep(300);
    const seqs = resumed.frames.filter((frame) => frame.id !== null).map((frame) => frame.id);
    const intersection = seqs.filter((seq) => receivedBefore.includes(seq));
    assert.deepEqual(intersection, [], '续传不得重发已收到的帧');
    for (const seq of seqs) assert.ok(seq > cursor);
    resumed.close();
  } finally {
    await app.close();
  }
});

test('产物/预览/插件/审计路由与错误码', async () => {
  const { app } = await boot('routes', true);
  try {
    const created = await rpc(app.url, 'session.create', { title: '路由' });
    const sessionId = created.value.session.id;

    const missing = await fetch(`${app.url}/v1/artifacts/a_nope/raw`);
    assert.equal(missing.status, 404);
    assert.equal((await missing.json()).error.code, 'biz.not_found');

    const previewMissing = await fetch(`${app.url}/preview/${sessionId}/nope.html`);
    assert.equal(previewMissing.status, 404);

    const plugins = await fetch(`${app.url}/v1/plugins`).then((response) => response.json());
    assert.equal(Array.isArray(plugins.value.views), true);
    assert.ok(plugins.value.views.some((view) => view.viewId === 'demo.hello'));

    const caps = await fetch(`${app.url}/v1/capabilities`).then((response) => response.json());
    assert.deepEqual(
      plugins.value.views.map((view) => view.viewId).sort(),
      caps.value.views.map((view) => view.viewId).sort(),
      'GET /v1/plugins 的 views 必须与 capabilities.views 一致',
    );

    const invoke = await rpc(app.url, 'plugin.invoke', {
      pluginId: 'demo', viewId: 'demo.hello', action: 'render', args: { sessionId },
    });
    assert.equal(invoke.ok, true);
    assert.ok(String(invoke.value.result.html).includes('demo.hello'));

    const unknownView = await rpc(app.url, 'plugin.invoke', {
      pluginId: 'demo', viewId: 'demo.nope', action: 'render',
    });
    assert.equal(unknownView.ok, false);
    assert.equal(unknownView.error.code, 'biz.unknown_view');

    const asset = await fetch(`${app.url}/v1/plugins/demo/demo.hello/index.html`);
    assert.equal(asset.status, 200);
    const pluginCsp = String(asset.headers.get('content-security-policy'));
    assert.ok(pluginCsp.includes("script-src 'self'"));
    assert.equal(/https?:\/\//.test(pluginCsp), false);

    const escaped = await fetch(`${app.url}/v1/plugins/demo/demo.hello/..%2f..%2f..%2fhosts.json`);
    assert.ok([400, 404].includes(escaped.status), `越界资源应被拒，实际 ${escaped.status}`);

    const audit = await rpc(app.url, 'audit.list', { limit: 50 });
    assert.ok(Array.isArray(audit.value.entries));

    const snapshot = await rpc(app.url, 'session.export', { sessionId });
    assert.ok(Array.isArray(snapshot.value.bundle.events));
    assert.ok(snapshot.value.bundle.session.id === sessionId);
  } finally {
    await app.close();
  }
});

/**
 * 跑完一个回合：自动批准（相当于人点"允许一次"），直到 `session.status === 'idle'`。
 * @param {string} base
 * @param {string} sessionId
 * @param {number=} timeoutMs
 * @returns {Promise<any>}
 */
async function drainTurn(base, sessionId, timeoutMs = 10000) {
  const deadline = Date.now() + timeoutMs;
  for (;;) {
    // eslint-disable-next-line no-await-in-loop
    const snapshot = (await rpc(base, 'session.get', { sessionId })).value;
    for (const pending of snapshot.pending) {
      // eslint-disable-next-line no-await-in-loop
      await rpc(base, 'approval.respond', { sessionId, pendingId: pending.id, decision: 'allow_once' });
    }
    if (snapshot.session.status === 'idle' && snapshot.pending.length === 0) return snapshot;
    if (Date.now() > deadline) throw new Error('回合未在超时内结束');
    // eslint-disable-next-line no-await-in-loop
    await sleep(50);
  }
}

test('重启后 id 接续：新回合不得覆盖旧消息（回归：m_N / t_N 计数回填）', async () => {
  const { app, config } = await boot('restart');
  const base = app.url;
  const sessionId = (await rpc(base, 'session.create', { title: '重启验证' })).value.session.id;
  await rpc(base, 'prompt.send', { sessionId, text: '把按钮改成主色' });
  const first = await drainTurn(base, sessionId);
  assert.equal(first.messages.length, 2, '第一回合应有 user + assistant');
  assert.ok(first.messages[1].text.includes('#2f6fed'), '第一回合正文应完整');
  const firstIds = first.messages.map((message) => message.messageId);
  await app.close();

  const second = await startServer(config);
  try {
    await rpc(second.url, 'prompt.send', { sessionId, text: '把按钮改成主色' });
    const snapshot = await drainTurn(second.url, sessionId);
    assert.equal(snapshot.messages.length, 4, '两回合共 4 条消息，不得因 id 复用被覆盖');
    const ids = new Set(snapshot.messages.map((message) => message.messageId));
    assert.equal(ids.size, 4, '重启后 messageId 必须唯一');
    assert.deepEqual(snapshot.messages.slice(0, 2).map((message) => message.messageId), firstIds, '旧消息 id 不得被新回合顶替');
    assert.equal(
      snapshot.messages.map((message) => message.role).join(','),
      'user,assistant,user,assistant',
      '消息顺序必须是先旧后新',
    );
    assert.ok(snapshot.messages[1].text.includes('#2f6fed'), '旧回合正文不得被新回合覆盖');
    assert.ok(snapshot.messages[3].completedAt !== null, '新回合正文应完成');
  } finally {
    await second.close();
  }
});
