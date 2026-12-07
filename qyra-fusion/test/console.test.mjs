/**
 * 控制台纯函数（AC7 的可测部分）：SSE 帧解析、`seq` 去重投影、`open` 不推进游标、
 * 决策 → 卡片文案、错误码 → 中文、降级禁用态。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import {
  applyFrame, artifactList, callList, connectionText, createProjection,
  firstPending, messageList, parseSseFrames,
} from '../public/js/sse-client.js';
import {
  ERROR_TEXT, approvalMetaRows, decisionInfo, errorText, formatBytes, hostStatus,
  isWriteBlocked, previewSrc, typeLabelBadge,
} from '../public/js/render.js';
import { ALL_CODES } from '../src/core/errors.mjs';

const OPEN_FRAME = 'event: open\nretry: 2000\ndata: {"sessionId":"s_1","resumeFrom":0,"snapshot":{"session":{"id":"s_1","mode":"ASK"},"messages":[],"pending":[],"preview":{"phase":"IDLE"},"artifacts":[],"mode":"ASK"}}\n\n';
const ITEM_FRAME = 'id: 1\nevent: item\ndata: {"seq":1,"sessionId":"s_1","type":"message.created","payload":{"messageId":"m_1","role":"user","text":"你好"}}\n\n';

test('parseSseFrames：解析帧字段并保留残留缓冲', () => {
  const first = parseSseFrames('', OPEN_FRAME + ITEM_FRAME + 'id: 2\nevent: it');
  assert.equal(first.frames.length, 2);
  assert.equal(first.frames[0].event, 'open');
  assert.equal(first.frames[0].id, null);
  assert.equal(first.frames[0].data.sessionId, 's_1');
  assert.equal(first.frames[1].id, 1);
  assert.equal(first.frames[1].data.type, 'message.created');
  assert.ok(first.buffer.startsWith('id: 2'));

  const second = parseSseFrames(first.buffer, 'em\ndata: {"seq":2,"type":"message.delta","payload":{"messageId":"m_1","chunk":"！"}}\n\n');
  assert.equal(second.frames.length, 1);
  assert.equal(second.frames[0].id, 2);
  assert.equal(second.buffer, '');
});

test('parseSseFrames：忽略注释行（心跳）与不完整块', () => {
  const parsed = parseSseFrames('', ': ping\n\n' + 'event: item\n');
  assert.equal(parsed.frames.length, 0);
  assert.ok(parsed.buffer.includes('event: item'));
});

test('open 帧不推进游标，且用快照覆盖本地状态', () => {
  const state = createProjection('s_1');
  const next = applyFrame(state, {
    id: null,
    event: 'open',
    data: {
      sessionId: 's_1',
      resumeFrom: 0,
      snapshot: {
        session: { id: 's_1', mode: 'ASK', title: '示例' },
        messages: [{
          messageId: 'm_0', role: 'user', text: '旧消息', revision: 1,
        }],
        pending: [],
        preview: { phase: 'IDLE', entry: 'demo/index.html' },
        artifacts: [],
        mode: 'ASK',
      },
    },
  });
  assert.equal(next.lastSeq, 0, 'open 帧不得推进游标');
  assert.equal(messageList(next).length, 1);
  assert.equal(next.session.title, '示例');
  assert.equal(next.preview.entry, 'demo/index.html');
});

test('seq 去重：同一帧重复应用结果不变（幂等 ADD-only）', () => {
  const state = createProjection('s_1');
  const frame = {
    id: 1, event: 'item', data: { seq: 1, type: 'message.created', payload: { messageId: 'm_1', role: 'assistant', text: 'A' } },
  };
  const once = applyFrame(state, frame);
  const twice = applyFrame(once, frame);
  assert.equal(once.lastSeq, 1);
  assert.equal(twice.lastSeq, 1);
  assert.equal(twice.messages.m_1.text, 'A');
  assert.equal(messageList(twice).length, 1);

  const delta = {
    id: 2, event: 'item', data: { seq: 2, type: 'message.delta', payload: { messageId: 'm_1', chunk: 'B', revision: 2 } },
  };
  const streamed = applyFrame(applyFrame(twice, delta), delta);
  assert.equal(streamed.messages.m_1.text, 'AB', '重复 delta 不得重复拼接');
});

test('乱序旧帧被丢弃（seq <= lastSeq）', () => {
  const state = { ...createProjection('s_1'), lastSeq: 5 };
  const stale = {
    id: 3, event: 'item', data: { seq: 3, type: 'message.created', payload: { messageId: 'm_x', role: 'user', text: 'x' } },
  };
  const next = applyFrame(state, stale);
  assert.equal(next.lastSeq, 5);
  assert.equal(Object.keys(next.messages).length, 0);
});

test('完整帧序列 → 消息/工具卡/产物/待审批投影', () => {
  let state = applyFrame(createProjection('s_1'), {
    id: null, event: 'open', data: { sessionId: 's_1', resumeFrom: 0, snapshot: { session: { mode: 'ASK' }, messages: [], pending: [], preview: null, artifacts: [], mode: 'ASK' } },
  });
  const push = (seq, type, payload) => {
    state = applyFrame(state, { id: seq, event: 'item', data: { seq, type, payload, turnId: 't_1' } });
  };
  push(1, 'message.created', { messageId: 'm_1', role: 'assistant', text: '' });
  push(2, 'message.delta', { messageId: 'm_1', chunk: '好的', revision: 1 });
  push(3, 'message.completed', { messageId: 'm_1', revision: 1 });
  push(4, 'tool.call', {
    callId: 'c_1', toolName: 'fs.write', capabilities: ['WRITE_WORKSPACE'], decision: 'ASK', status: 'running',
  });
  push(5, 'approval.requested', { id: 'p_1', toolName: 'fs.write', capabilities: ['WRITE_WORKSPACE'] });
  push(6, 'approval.resolved', { pendingId: 'p_1', decision: 'allow_once' });
  push(7, 'tool.result', { callId: 'c_1', status: 'ok', summary: '写入', durationMs: 12 });
  push(8, 'artifact.created', {
    id: 'a_1', project: 'demo', fileName: 'index.html', typeLabel: '文件', sizeBytes: 10, uri: '/v1/artifacts/a_1/raw',
  });
  push(9, 'preview.refresh', { path: 'demo/index.html', entry: 'demo/index.html', reason: 'watcher', merged: 1 });

  assert.equal(state.messages.m_1.text, '好的');
  assert.ok(state.messages.m_1.completedAt);
  assert.equal(state.calls.c_1.status, 'ok');
  assert.equal(state.calls.c_1.durationMs, 12);
  assert.equal(firstPending(state), null, '审批已处理应从 pending 移除');
  assert.equal(artifactList(state).length, 1);
  assert.equal(state.preview.entry, 'demo/index.html');
  assert.equal(state.preview.lastRefreshSeq, 9);
});

test('决策 → 卡片文案映射', () => {
  assert.equal(decisionInfo({ status: 'running', decision: 'ASK' }).label, '等待许可');
  assert.equal(decisionInfo({ status: 'ok' }).label, '完成');
  assert.equal(decisionInfo({ status: 'denied', errorCode: 'policy.denied_by_user' }).label, '已拒绝');
  assert.equal(decisionInfo({ status: 'denied', errorCode: 'policy.denied_by_plan' }).label, 'PLAN 拦截');
  assert.equal(decisionInfo({ status: 'denied', errorCode: 'policy.denied_by_mode' }).label, 'DENY 拦截');
  const failed = decisionInfo({ status: 'failed', errorCode: 'perm.device_control_unavailable' });
  assert.equal(failed.label, '失败');
  assert.ok(failed.note.includes('设备控制'));
});

test('错误码 → 中文：34 个码全部有文案，未知码回落原码', () => {
  for (const code of ALL_CODES) {
    assert.ok(ERROR_TEXT[code], `缺中文文案：${code}`);
    assert.equal(errorText(code), ERROR_TEXT[code]);
  }
  assert.equal(errorText('x.unknown'), 'x.unknown');
  assert.equal(errorText(''), '');
});

test('降级主机 → 写按钮禁用；就绪主机 → 可用', () => {
  assert.equal(isWriteBlocked({ state: 'degraded' }), true);
  assert.equal(isWriteBlocked({ state: 'disconnected' }), true);
  assert.equal(isWriteBlocked({ state: 'connecting' }), true);
  assert.equal(isWriteBlocked({ state: 'ready' }), false);
  assert.equal(isWriteBlocked(null), false);
  assert.equal(hostStatus({ state: 'degraded' }).label, '降级');
});

test('审批弹层元信息与预览地址', () => {
  const rows = approvalMetaRows({
    toolName: 'fs.write',
    capabilities: ['WRITE_WORKSPACE'],
    mode: 'ASK',
    argsPreview: { path: 'demo/index.html', bytes: 100 },
    rememberablePatterns: ['fs.write:demo/*'],
  });
  assert.equal(rows[0].key, '工具');
  assert.ok(rows.some((row) => row.key === 'path' && row.value === 'demo/index.html'));
  assert.ok(rows.some((row) => row.key === '可记住'));

  assert.equal(previewSrc('s_1', { entry: 'demo/index.html', lastRefreshSeq: 7 }), '/preview/s_1/demo/index.html?v=7');
  assert.equal(previewSrc('s_1', null), null);
  assert.equal(previewSrc('s_1', { entry: null }), null);
});

test('格式化与连接文案', () => {
  assert.equal(formatBytes(512), '512 B');
  assert.equal(formatBytes(2048), '2.0 KB');
  assert.equal(typeLabelBadge('APK'), 'APK');
  assert.equal(typeLabelBadge('未知'), '文件');
  assert.equal(connectionText('open'), '已连接');
  assert.equal(connectionText('closed'), '已断开');
  assert.equal(connectionText('connecting'), '连接中');
});

test('控制台静态装配：index.html 引用 /app.js，且 app.js 的相对 import 都能落到真实文件', async () => {
  const { readFile, stat } = await import('node:fs/promises');
  const path = await import('node:path');
  const { fileURLToPath } = await import('node:url');
  const publicDir = path.resolve(fileURLToPath(new URL('.', import.meta.url)), '..', 'public');

  const html = await readFile(path.join(publicDir, 'index.html'), 'utf8');
  assert.match(html, /<script type="module" src="\/app\.js"><\/script>/);

  const app = await readFile(path.join(publicDir, 'app.js'), 'utf8');
  const specifiers = [...app.matchAll(/from\s+'(\.[^']+)'/g)].map((match) => match[1]);
  assert.ok(specifiers.length >= 2, 'app.js 应当从 ./js/ 引入帧解析与文案模块');
  for (const specifier of specifiers) {
    const target = path.resolve(publicDir, specifier);
    const info = await stat(target); // 抛错即代表浏览器会 404、整个模块图不执行
    assert.ok(info.isFile(), `${specifier} 应指向真实文件`);
    assert.ok(target.startsWith(publicDir), `${specifier} 不应越出 public/`);
    // 浏览器解析相对路径时基准是 /app.js 所在目录 = public/ 根，因此必须形如 ./js/xxx.js
    assert.match(specifier, /^\.\/js\//, 'app.js 位于 public/ 根，子模块必须写成 ./js/xxx.js');
  }
});

test('控制台样式：hidden 属性必须能压过组件 display（横幅常驻回归）', async () => {
  const { readFile } = await import('node:fs/promises');
  const path = await import('node:path');
  const { fileURLToPath } = await import('node:url');
  const publicDir = path.resolve(fileURLToPath(new URL('.', import.meta.url)), '..', 'public');
  const css = await readFile(path.join(publicDir, 'styles.css'), 'utf8');
  assert.match(css, /\[hidden\]\s*\{\s*display:\s*none\s*!important;?\s*\}/);
  assert.match(css, /\.banner\s*\{[^}]*display:\s*flex/); // banner 自带 display:flex → 需要上面的 !important 兜底
});

test('工具入参预览 → 可读行（长文本截断、换行压平）', async () => {
  const { argRows } = await import('../public/js/render.js');
  const rows = argRows({
    path: 'demo/index.html',
    bytes: 1217,
    content: '<!doctype html>\n<html>\n' + 'x'.repeat(120),
  });
  assert.equal(rows[0].key, 'path');
  assert.equal(rows[0].value, 'demo/index.html');
  assert.equal(rows[0].long, false);
  assert.equal(rows[1].value, '1217');
  assert.equal(rows[2].long, true);
  assert.equal(rows[2].value.includes('\n'), false, '换行必须压平');
  assert.match(rows[2].value, /…（共 \d+ 字符）$/);
  assert.deepEqual(argRows(null), []);
  assert.deepEqual(argRows(undefined), []);
});

test('SseClient（fetch 流）连真服务器：open 帧不推进游标，增量帧推进 seq', async () => {
  const fsp = await import('node:fs/promises');
  const os = await import('node:os');
  const pathmod = await import('node:path');
  const { resolveConfig } = await import('../src/config.mjs');
  const { startServer } = await import('../bin/qyra.mjs');
  const { SseClient } = await import('../public/js/sse-client.js');

  const dir = await fsp.mkdtemp(pathmod.join(os.tmpdir(), 'qyra-sse-'));
  const app = await startServer(resolveConfig([
    '--port', '0', '--data', dir, '--poll-ms', '20', '--debounce-ms', '40',
  ]));
  const call = async (method, args = {}) => {
    const response = await fetch(`${app.url}/v1/rpc`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({
        type: 'client-request', rpcId: 'c1', method, payload: { args },
      }),
    });
    return (await response.json()).result;
  };
  const waitUntil = async (predicate, ms = 4000) => {
    const deadline = Date.now() + ms;
    while (!predicate()) {
      if (Date.now() > deadline) throw new Error('等待超时');
      // eslint-disable-next-line no-await-in-loop
      await new Promise((resolve) => { setTimeout(resolve, 20); });
    }
  };
  try {
    const sessionId = (await call('session.create', { title: 'sse 客户端' })).value.session.id;
    const statuses = [];
    /** @type {any[]} */
    const frames = [];
    let projection = createProjection(sessionId);
    const client = new SseClient({
      url: `${app.url}/v1/events?sessionId=${sessionId}`,
      lastEventId: 0,
      retryMs: 80,
      onStatus: (status) => statuses.push(status),
      onFrame: (frame) => {
        frames.push(frame);
        projection = applyFrame(projection, frame);
      },
    });
    client.connect();
    await waitUntil(() => frames.length >= 1);
    assert.equal(frames[0].event, 'open', '首帧必须是 open');
    assert.equal(frames[0].id, null, 'open 帧不携带 id');
    assert.ok(statuses.includes('open'));

    await call('prompt.send', { sessionId, text: '把按钮改成主色' });
    await waitUntil(() => messageList(projection).length >= 2 && projection.lastSeq >= 4);
    assert.ok(projection.lastSeq > 0, '增量帧必须推进游标');
    assert.equal(messageList(projection)[0].role, 'user');
    client.close();
  } finally {
    await app.close();
  }
});
