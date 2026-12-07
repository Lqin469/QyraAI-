/**
 * QA · 断线重连续传（AC7⑤ 的服务端+客户端契约面）。
 *
 * 依据实现方给的环境提示（待我自行验证，不作结论采信）：
 *   ① 控制台事件通道是 `fetch` 读流，不是 `EventSource` → 游标必须由客户端显式回传；
 *   ② 断线 3s 再起后应带游标续传且不重复。
 *
 * 本文件直接驱动**控制台真实模块** `public/js/sse-client.js`（它在 Node 下无 DOM 依赖），
 * 因此验的是"控制台真正会怎么重连"，不是我自己手搓的替代品。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import net from 'node:net';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { resolveConfig } from '../src/config.mjs';
import { startServer } from '../bin/qyra.mjs';
import {
  SseClient, applyFrame, createProjection, parseSseFrames,
} from '../public/js/sse-client.js';
import {
  bootQa, shutdownQa, rpc, newSession, readEvents, sleep,
} from './qa-helpers.mjs';

const PROJECT = path.resolve(fileURLToPath(import.meta.url), '..', '..');

/**
 * 取一个当前空闲端口（重连测试需要对同一 URL 重连，故不能用 `--port 0`）。
 * @returns {Promise<number>}
 */
async function freePort() {
  const probe = net.createServer();
  await new Promise((resolve) => { probe.listen(0, '127.0.0.1', resolve); });
  const { port } = probe.address();
  await new Promise((resolve) => { probe.close(resolve); });
  return port;
}

/**
 * 等到条件成立。
 * @param {() => boolean} predicate
 * @param {number} ms
 * @param {string} label
 * @returns {Promise<void>}
 */
async function waitUntil(predicate, ms, label) {
  const deadline = Date.now() + ms;
  while (Date.now() < deadline) {
    if (predicate()) return;
    // eslint-disable-next-line no-await-in-loop
    await sleep(20);
  }
  throw new Error(`等待超时：${label}`);
}

test('RECON-1：真实控制台客户端 —— 停服 3s 后带游标续传，不重复不丢（seq 连续）', async () => {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), 'qyra-qa-recon-'));
  const port = await freePort();
  const boot = async () => {
    const config = resolveConfig([
      '--port', String(port), '--data', dir, '--poll-ms', '20', '--debounce-ms', '40',
    ]);
    return startServer(config);
  };

  /** @type {any} */
  let app = null;
  /** @type {SseClient|null} */
  let client = null;
  try {
    app = await boot();
    const base = app.url;
    const sessionId = await newSession(base, { mode: 'ASK' });
    // 断线前先造 2 帧
    await rpc(base, 'tool.invoke', { sessionId, toolName: 'fs.list', args: {} });

    /** @type {Array<{id: number|null, event: string, type: string|null}>} */
    const received = [];
    /** @type {string[]} */
    const statuses = [];
    client = new SseClient({
      url: `${base}/v1/events?sessionId=${encodeURIComponent(sessionId)}`,
      retryMs: 120,
      onFrame: (frame) => received.push({
        id: frame.id, event: frame.event, type: (frame.data && frame.data.type) || null,
      }),
      onStatus: (status) => statuses.push(status),
    });
    client.connect();
    await waitUntil(() => received.filter((frame) => frame.id !== null).length >= 2, 5000, '首连收到 2 帧');

    // 再补 2 帧 → 共 4 帧
    await rpc(base, 'tool.invoke', { sessionId, toolName: 'fs.list', args: {} });
    await waitUntil(() => received.filter((frame) => frame.id !== null).length >= 4, 5000, '首连接收到 4 帧');
    const cursorBeforeDrop = client.lastEventId;
    assert.equal(cursorBeforeDrop, 4, `断线前客户端游标应为 4，实际 ${cursorBeforeDrop}`);

    // —— 断线：停服并保持 3 秒（按提示的现场条件）——
    await app.close();
    app = null;
    await sleep(3000);
    assert.ok(statuses.includes('closed'), `断线期间应上报 closed 状态，实际状态序列：${[...new Set(statuses)].join(',')}`);

    // —— 重连：同端口同数据根重新起 ——
    app = await boot();
    const base2 = app.url;
    assert.equal(base2, base, '重连目标 URL 必须与断线前一致（否则不是续传场景）');
    // 重启后再产生 2 帧（seq 应为 5、6，不得重置）
    await rpc(base2, 'tool.invoke', { sessionId, toolName: 'fs.list', args: {} });
    await waitUntil(
      () => received.filter((frame) => frame.id !== null).length >= 6,
      8000,
      '重连后续传收到全部 6 帧',
    );
    client.close();

    // —— 断言：不重复、不丢、严格递增 ——
    const ids = received.filter((frame) => frame.id !== null).map((frame) => frame.id);
    assert.deepEqual(
      ids,
      [1, 2, 3, 4, 5, 6],
      `续传后的 seq 序列应为 1..6（不重复不丢），实际 ${ids.join(',')}`,
    );
    assert.equal(new Set(ids).size, ids.length, '重连后出现了重复投递');
    const opens = received.filter((frame) => frame.event === 'open').length;
    assert.ok(opens >= 2, `应发生至少 2 次建连（open 帧），实际 ${opens} 次`);
    assert.equal(received.filter((frame) => frame.event === 'open' && frame.id !== null).length, 0, 'open 帧不得带 id');
    assert.ok(
      statuses.filter((status) => status === 'open').length >= 2,
      '应上报两次 open（首连 + 重连成功）',
    );

    // —— 服务端真值：seq 未重置、无空洞 ——
    const events = await readEvents(dir, sessionId);
    assert.deepEqual(events.map((frame) => frame.seq), [1, 2, 3, 4, 5, 6], '重启后服务端 seq 不得重置');
  } finally {
    if (client) client.close();
    if (app) await app.close().catch(() => {});
    await fsp.rm(dir, { recursive: true, force: true }).catch(() => {});
  }
});

test('RECON-2：控制台投影幂等 —— 同一帧重投两次不产生重复条目', () => {
  const frame = {
    id: 1,
    event: 'item',
    data: {
      seq: 1,
      type: 'message.created',
      payload: { messageId: 'm_1', role: 'user', text: '你好' },
    },
  };
  const once = applyFrame(createProjection('s_1'), frame);
  const twice = applyFrame(once, frame);
  assert.equal(once.messageOrder.length, 1);
  assert.deepEqual(twice.messageOrder, once.messageOrder, '重投同一 seq 不得新增条目');
  assert.deepEqual(twice.messages, once.messages, '重投同一 seq 不得改写内容');
  assert.equal(twice.lastSeq, 1);
});

test('RECON-3：回退/乱序帧被忽略（seq <= lastSeq 一律不应用）', () => {
  const base = applyFrame(createProjection('s_1'), {
    id: 5, event: 'item', data: { seq: 5, type: 'message.created', payload: { messageId: 'm_5', role: 'user', text: 'e' } },
  });
  for (const staleSeq of [5, 4, 1]) {
    const applied = applyFrame(base, {
      id: staleSeq,
      event: 'item',
      data: { seq: staleSeq, type: 'message.created', payload: { messageId: `m_${staleSeq}`, role: 'user', text: 'stale' } },
    });
    assert.equal(applied.lastSeq, 5, `seq=${staleSeq} 不应推进游标`);
    assert.deepEqual(applied.messageOrder, base.messageOrder, `seq=${staleSeq} 不应写入投影`);
  }
});

test('RECON-4：open 帧不推进游标（客户端与投影两侧都必须成立）', () => {
  // 投影侧：open 不把 lastSeq 拉高到 resumeFrom 之外
  const projection = applyFrame(createProjection('s_1'), {
    id: null,
    event: 'open',
    data: {
      sessionId: 's_1',
      resumeFrom: 0,
      snapshot: { session: { id: 's_1' }, messages: [], pending: [], artifacts: [], mode: 'ASK', preview: null },
    },
  });
  assert.equal(projection.lastSeq, 0, 'open 帧不得推进投影游标');
  // 客户端侧：open 无 id，故 lastEventId 保持
  const client = new SseClient({ url: 'http://127.0.0.1:1/v1/events?sessionId=s_1' });
  assert.equal(client.lastEventId, 0);
  client._dispatch({ id: null, event: 'open', data: { resumeFrom: 0 }, retry: 2000 });
  assert.equal(client.lastEventId, 0, 'open 帧不得推进客户端游标');
  client._dispatch({ id: 7, event: 'item', data: { seq: 7 } });
  assert.equal(client.lastEventId, 7);
  client._dispatch({ id: null, event: 'open', data: { resumeFrom: 7 } });
  assert.equal(client.lastEventId, 7, 'open 回显相同 resumeFrom 时游标不得变化');
});

test('RECON-5：帧解析 —— 跨 chunk 边界、retry 字段、open 无 id（控制台真实实现）', () => {
  const chunkOne = 'event: open\nretry: 2000\ndata: {"resumeFrom":0,"sessionId":"s_1"}\n\n'
    + 'id: 1\nevent: item\ndata: {"seq":1,"type":"message.delta","payload":{"chunk":"a"}}\n\nid: 2\nev';
  const first = parseSseFrames('', chunkOne);
  assert.equal(first.frames.length, 2, `首块应解析出 2 帧（open + id:1），实际 ${first.frames.length}`);
  assert.equal(first.frames[0].event, 'open');
  assert.equal(first.frames[0].id, null, 'open 帧解析后 id 必须为 null');
  assert.equal(first.frames[0].retry, 2000, 'retry 字段应被解析');
  assert.equal(first.frames[1].id, 1);
  // 半截帧留在 buffer，补齐后应能解析
  const second = parseSseFrames(first.buffer, 'ent: item\ndata: {"seq":2,"type":"end"}\n\n');
  assert.equal(second.frames.length, 1, '跨块边界的帧应被正确拼接解析');
  assert.equal(second.frames[0].id, 2);
  assert.equal(second.frames[0].event, 'item');
  assert.equal(second.buffer, '', '完整解析后缓冲应清空');
});

test('RECON-6（核验实现方提示①）：控制台确实不用 EventSource', async () => {
  const files = ['index.html', 'app.js', 'js/sse-client.js', 'js/render.js'];
  for (const file of files) {
    // eslint-disable-next-line no-await-in-loop
    const text = await fsp.readFile(path.join(PROJECT, 'public', file), 'utf8');
    assert.equal(/new\s+EventSource\s*\(/.test(text), false, `${file} 不应使用 EventSource（提示①称用 fetch 读流）`);
  }
  const clientSource = await fsp.readFile(path.join(PROJECT, 'public', 'js', 'sse-client.js'), 'utf8');
  assert.match(clientSource, /getReader\s*\(/, '客户端应通过 ReadableStream.getReader() 读流');
  assert.match(clientSource, /['"]last-event-id['"]/i, '客户端必须显式回传 last-event-id 游标');
  assert.match(clientSource, /lastEventId=\$\{/, '客户端应与查询参数 lastEventId 一并回传（双保险）');
});
