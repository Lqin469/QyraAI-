/**
 * 契约层集成测试（AC1）：零依赖、可启动、`/v1/health`、`/v1/capabilities`、
 * `rpcId` 回传、未知方法、未知路由、SSE 首帧 `open` 无 `id:`、`Last-Event-ID` 续传。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { resolveConfig } from '../src/config.mjs';
import { ALL_CODES } from '../src/core/errors.mjs';
import { startServer } from '../bin/qyra.mjs';
import { ITEM_TYPES, METHOD_NAMES } from '../src/kernel/rpc.mjs';

const PROJECT = path.resolve(fileURLToPath(import.meta.url), '..', '..');

/**
 * @param {string=} tag
 * @returns {Promise<{app: any, dir: string}>}
 */
async function boot(tag = 'contract') {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), `qyra-${tag}-`));
  const config = resolveConfig(['--port', '0', '--data', dir, '--poll-ms', '20', '--debounce-ms', '40']);
  const app = await startServer(config);
  return { app, dir };
}

/**
 * @param {string} base
 * @param {string} method
 * @param {Record<string, unknown>} args
 * @param {string} rpcId
 * @returns {Promise<{status: number, body: any}>}
 */
async function rpc(base, method, args = {}, rpcId = 'r-1') {
  const response = await fetch(`${base}/v1/rpc`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({
      type: 'client-request', rpcId, method, payload: { args },
    }),
  });
  return { status: response.status, body: await response.json() };
}

/**
 * 读 SSE：返回已解析帧、原始块与关闭函数。
 * 采集策略：达到 `take` 帧，或连续 `idleMs` 无新数据即停止（避免等不到的帧把测试挂死）。
 * @param {string} base
 * @param {string} sessionId
 * @param {{lastEventId?: number|null, take?: number, idleMs?: number}=} options
 * @returns {Promise<{frames: any[], blocks: string[], close: () => void}>}
 */
async function openStream(base, sessionId, options = {}) {
  const headers = { accept: 'text/event-stream' };
  if (options.lastEventId !== undefined && options.lastEventId !== null) {
    headers['last-event-id'] = String(options.lastEventId);
  }
  const controller = new AbortController();
  const response = await fetch(`${base}/v1/events?sessionId=${encodeURIComponent(sessionId)}`, {
    headers, signal: controller.signal,
  });
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  const frames = [];
  const blocks = [];
  let buffer = '';
  const take = Number(options.take) || Number.MAX_SAFE_INTEGER;
  const idleMs = Number(options.idleMs) || 300;
  while (frames.length < take) {
    // eslint-disable-next-line no-await-in-loop
    const outcome = await Promise.race([
      reader.read(),
      new Promise((resolve) => {
        const timer = setTimeout(() => resolve({ timedOut: true }), idleMs);
        if (typeof timer.unref === 'function') timer.unref();
      }),
    ]);
    if (outcome.timedOut) break;
    if (outcome.done) break;
    buffer += decoder.decode(outcome.value, { stream: true });
    let index = buffer.indexOf('\n\n');
    while (index >= 0) {
      const block = buffer.slice(0, index);
      buffer = buffer.slice(index + 2);
      blocks.push(block);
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
  controller.abort();
  return { frames, blocks, close: () => controller.abort() };
}

test('AC1① package.json 无 dependencies / devDependencies', async () => {
  const raw = await fsp.readFile(path.join(PROJECT, 'package.json'), 'utf8');
  const pkg = JSON.parse(raw);
  assert.equal(pkg.type, 'module');
  assert.equal('dependencies' in pkg, false);
  assert.equal('devDependencies' in pkg, false);
  assert.equal(pkg.bin.qyra, 'bin/qyra.mjs');
  assert.equal(pkg.scripts.test, 'node --test');
});

test('AC1② src/ 与 bin/ 只 import node: 或相对路径', async () => {
  /** @type {string[]} */
  const files = [];
  const walk = async (dir) => {
    for (const entry of await fsp.readdir(dir, { withFileTypes: true })) {
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) await walk(full);
      else if (entry.name.endsWith('.mjs') || entry.name.endsWith('.js')) files.push(full);
    }
  };
  await walk(path.join(PROJECT, 'src'));
  await walk(path.join(PROJECT, 'bin'));
  assert.ok(files.length >= 20, `源文件数量异常：${files.length}`);
  for (const file of files) {
    // eslint-disable-next-line no-await-in-loop
    const text = await fsp.readFile(file, 'utf8');
    const matches = [...text.matchAll(/(?:from\s+|import\s+)['"]([^'"]+)['"]/g)];
    for (const match of matches) {
      const spec = match[1];
      const ok = spec.startsWith('node:') || spec.startsWith('./') || spec.startsWith('../');
      assert.ok(ok, `${path.relative(PROJECT, file)} 引入了第三方模块：${spec}`);
    }
  }
});

test('AC1③ 起服务后 /v1/health 返回 200 + ok + 契约版本', async () => {
  const { app } = await boot();
  try {
    const response = await fetch(`${app.url}/v1/health`);
    assert.equal(response.status, 200);
    const body = await response.json();
    assert.equal(body.ok, true);
    assert.equal(body.value.contract, 'qyra-contract/1');
    assert.equal(body.value.engine.kind, 'mock');
    assert.equal(typeof body.value.uptimeMs, 'number');
    assert.deepEqual(Object.keys(body.value.hosts).sort(), ['degraded', 'disconnected', 'ready']);
  } finally {
    await app.close();
  }
});

test('/v1/capabilities 含 tools/views/hosts/features 四段 + envelope', async () => {
  const { app } = await boot();
  try {
    const response = await fetch(`${app.url}/v1/capabilities`);
    const body = await response.json();
    assert.equal(body.ok, true);
    for (const key of ['tools', 'views', 'hosts', 'features', 'envelope']) {
      assert.ok(key in body.value, `缺少段：${key}`);
    }
    assert.ok(body.value.tools.length >= 8, '内置工具应 ≥ 8 个');
    assert.deepEqual(body.value.features.modes, ['DENY', 'PLAN', 'ASK', 'AUTO']);
    assert.deepEqual(body.value.features.events.frames, ['open', 'item', 'end', 'cancel', 'error']);
    assert.equal(body.value.features.events.resume, 'Last-Event-ID');
    assert.equal(body.value.features.preview.refresh.strategy, 'double-confirm');
    assert.equal(body.value.features.limits.maxRpcBytes, 8388608);
    assert.equal(body.value.envelope.contract, 'qyra-contract/1');
    assert.equal(body.value.features.itemTypes.length, 13);
  } finally {
    await app.close();
  }
});

test('34 个错误码四类齐全（无第五类）', () => {
  assert.equal(ALL_CODES.length, 34, `错误码数量应为 34，实际 ${ALL_CODES.length}`);
  const categories = new Set(ALL_CODES.map((code) => code.split('.')[0]));
  assert.deepEqual([...categories].sort(), ['biz', 'perm', 'policy', 'transport']);
  assert.equal(ALL_CODES.filter((code) => code.startsWith('transport.')).length, 7);
  assert.equal(ALL_CODES.filter((code) => code.startsWith('biz.')).length, 16);
  assert.equal(ALL_CODES.filter((code) => code.startsWith('perm.')).length, 4);
  assert.equal(ALL_CODES.filter((code) => code.startsWith('policy.')).length, 7);
});

test('未知方法 → HTTP 200 + result.ok:false + biz.unknown_method，rpcId 原样回传', async () => {
  const { app } = await boot();
  try {
    const { status, body } = await rpc(app.url, 'nope.nothing', {}, 'r-7f3a');
    assert.equal(status, 200);
    assert.equal(body.type, 'server-response');
    assert.equal(body.rpcId, 'r-7f3a');
    assert.equal(body.result.ok, false);
    assert.equal(body.result.error.code, 'biz.unknown_method');
    assert.ok(body.result.error.message.includes('未知方法'));
  } finally {
    await app.close();
  }
});

test('畸形请求 → 400 + transport.bad_request', async () => {
  const { app } = await boot();
  try {
    const bad = await fetch(`${app.url}/v1/rpc`, {
      method: 'POST', headers: { 'content-type': 'application/json' }, body: '{not json',
    });
    assert.equal(bad.status, 400);
    const body = await bad.json();
    assert.equal(body.error.code, 'transport.bad_request');

    const missing = await fetch(`${app.url}/v1/rpc`, {
      method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ rpcId: 'x' }),
    });
    assert.equal(missing.status, 400);
  } finally {
    await app.close();
  }
});

test('未知路由 → 404 + route-not-found', async () => {
  const { app } = await boot();
  try {
    const response = await fetch(`${app.url}/nope`);
    assert.equal(response.status, 404);
    const body = await response.json();
    assert.equal(body.error.code, 'route-not-found');
  } finally {
    await app.close();
  }
});

test('SSE 首帧是 open 且不带 id:，后续 item 的 seq 严格 +1', async () => {
  const { app } = await boot();
  try {
    const created = await rpc(app.url, 'session.create', { title: 'SSE 测试' });
    const sessionId = created.body.result.value.session.id;
    assert.equal(created.body.result.value.session.mode, 'ASK');

    const stream = await openStream(app.url, sessionId, { take: 1 });
    assert.equal(stream.frames[0].event, 'open');
    assert.equal(stream.frames[0].id, null);
    assert.equal(stream.blocks[0].includes('id:'), false, 'open 帧不得带 id:');
    assert.ok(stream.blocks[0].includes('retry: 2000'));
    assert.equal(stream.frames[0].data.sessionId, sessionId);
    assert.equal(stream.frames[0].data.resumeFrom, 0);

    // 起一个回合并收集 seq
    await rpc(app.url, 'prompt.send', { sessionId, text: '你好' });
    const more = await openStream(app.url, sessionId, { idleMs: 400 });
    const seqs = more.frames.filter((frame) => frame.id !== null).map((frame) => frame.id);
    assert.ok(seqs.length >= 3);
    for (let index = 1; index < seqs.length; index += 1) {
      assert.equal(seqs[index], seqs[index - 1] + 1, 'seq 必须严格 +1');
    }
  } finally {
    await app.close();
  }
});

test('Last-Event-ID: N 只回 seq > N（不重发）', async () => {
  const { app } = await boot();
  try {
    const created = await rpc(app.url, 'session.create', { title: '续传测试' });
    const sessionId = created.body.result.value.session.id;
    await rpc(app.url, 'prompt.send', { sessionId, text: '你好' });
    await new Promise((resolve) => setTimeout(resolve, 700));

    const first = await openStream(app.url, sessionId, { idleMs: 400 });
    const collected = first.frames.filter((frame) => frame.id !== null).map((frame) => frame.id);
    assert.ok(collected.length >= 3);
    const cursor = collected[collected.length - 1];

    const resumed = await openStream(app.url, sessionId, { lastEventId: cursor, idleMs: 250 });
    assert.equal(resumed.frames[0].event, 'open');
    assert.equal(resumed.frames[0].id, null);
    assert.equal(resumed.frames[0].data.resumeFrom, cursor);
    const resumedSeqs = resumed.frames.filter((frame) => frame.id !== null).map((frame) => frame.id);
    for (const seq of resumedSeqs) {
      assert.ok(seq > cursor, `不应重发：${seq} <= ${cursor}`);
      assert.equal(collected.includes(seq), false, `集合交集必须为空：${seq}`);
    }

    // 再追加一帧，验证续传连接只收到 seq > cursor
    await rpc(app.url, 'mode.set', { sessionId, mode: 'AUTO' });
    await new Promise((resolve) => setTimeout(resolve, 120));
    const after = await openStream(app.url, sessionId, { lastEventId: cursor, idleMs: 250 });
    const afterSeqs = after.frames.filter((frame) => frame.id !== null).map((frame) => frame.id);
    for (const seq of afterSeqs) {
      assert.ok(seq > cursor, `不应重发：${seq} <= ${cursor}`);
    }
  } finally {
    await app.close();
  }
});

test('非回环监听且未配 token → 拒绝启动（transport.token_required）', () => {
  assert.throws(
    () => resolveConfig(['--host', '0.0.0.0', '--port', '4317']),
    (error) => error.code === 'transport.token_required',
  );
  const ok = resolveConfig(['--host', '0.0.0.0', '--token', 'secret']);
  assert.equal(ok.token, 'secret');
  assert.equal(ok.loopback, false);
});


test('docs/contract.md 与实现逐项一致（方法名 / 错误码 / 帧名 / item 类型）', async () => {
  const doc = await fsp.readFile(path.join(PROJECT, 'docs', 'contract.md'), 'utf8');
  for (const method of METHOD_NAMES) {
    assert.ok(doc.includes(`\`${method}\``), `契约文档缺方法：${method}`);
  }
  for (const code of ALL_CODES) {
    assert.ok(doc.includes(`\`${code}\``), `契约文档缺错误码：${code}`);
  }
  for (const frame of ['open', 'item', 'end', 'cancel', 'error']) {
    assert.ok(doc.includes(`${frame}`), `契约文档缺帧名：${frame}`);
  }
  for (const type of ITEM_TYPES) {
    assert.ok(doc.includes(`\`${type}\``), `契约文档缺 item 类型：${type}`);
  }
  assert.equal(ITEM_TYPES.length, 13);
  assert.equal(METHOD_NAMES.length, 27);
  for (const keyword of ['maxRpcBytes', 'maxArtifactBytes', 'eventBuffer', 'CSP', 'nosniff']) {
    assert.ok(doc.includes(keyword), `契约文档缺限额/安全项：${keyword}`);
  }
});
