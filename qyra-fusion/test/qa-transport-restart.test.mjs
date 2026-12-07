/**
 * QA · 传输层（P0-1 / AC1）与「重启后 seq 续传」对抗性验证。
 *
 * 重启用例是重点：工程师自述修过该缺陷，因此必须**真起两次进程级实例**（同一 dataRoot），
 * 验证 ① seq 不重置 ② 旧事件不被覆盖 ③ `Last-Event-ID` 只回 `seq > from` ④ `open` 帧不带 `id:`。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { resolveConfig } from '../src/config.mjs';
import { startServer } from '../bin/qyra.mjs';
import {
  bootQa, shutdownQa, rpc, rpcRaw, newSession, readEvents, rawHttp,
  collectSse, sleep,
} from './qa-helpers.mjs';

test('TX-1：未知路由 → 404 + {"error":{"code":"route-not-found"}}', async () => {
  const instance = await bootQa('tx-404');
  try {
    const { base } = instance;
    for (const request of [
      ['GET', '/nope'],
      ['GET', '/v1/nope'],
      ['POST', '/v1/nope'],
      ['DELETE', '/v1/rpc'],
      ['GET', '/v1/events2'],
    ]) {
      // eslint-disable-next-line no-await-in-loop
      const response = await fetch(`${base}${request[1]}`, { method: request[0] });
      assert.equal(response.status, 404, `${request[0]} ${request[1]} 应 404`);
      const body = await response.json();
      assert.equal(body.error.code, 'route-not-found', `${request[0]} ${request[1]} 应返回 route-not-found`);
    }
  } finally {
    await shutdownQa(instance);
  }
});

test('TX-2：畸形 JSON / 缺 method / 非对象体 → 400 transport.bad_request', async () => {
  const instance = await bootQa('tx-400');
  try {
    const { base } = instance;
    const BAD = [
      ['not json at all', '非 JSON 文本'],
      ['{"type":"client-request",', '截断 JSON'],
      ['[]', '数组而非对象'],
      ['null', 'null'],
      ['{"type":"client-request","rpcId":"x"}', '缺 method'],
      ['{"type":"client-request","rpcId":"x","method":"   "}', 'method 为空白'],
      ['{"type":"client-request","rpcId":"x","method":123}', 'method 非字符串'],
    ];
    for (const [payload, label] of BAD) {
      // eslint-disable-next-line no-await-in-loop
      const response = await fetch(`${base}/v1/rpc`, {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: payload,
      });
      assert.equal(response.status, 400, `${label} 应 400，实际 ${response.status}`);
      const body = await response.json();
      assert.equal(body.error.code, 'transport.bad_request', `${label} 应为 transport.bad_request`);
    }
  } finally {
    await shutdownQa(instance);
  }
});

test('TX-3：载荷 > 8MB → 413 transport.payload_too_large（不读完整请求体即判定）', async () => {
  const instance = await bootQa('tx-413');
  try {
    const { base } = instance;
    const limit = 8388608;
    const response = await rawHttp(base, {
      method: 'POST',
      pathname: '/v1/rpc',
      headers: { 'content-type': 'application/json', 'content-length': String(limit + 1) },
      body: '{}',
    });
    assert.equal(response.status, 413, `超过 8MB 应 413，实际 ${response.status}：${response.body.slice(0, 200)}`);
    const body = JSON.parse(response.body.slice(response.body.indexOf('{')) || '{}');
    assert.equal(body.error.code, 'transport.payload_too_large');

    // 边界：恰好 8MB 的合法 JSON 不被 413 拦住（会因业务参数失败，但状态码必须 200）
    const pad = 'x'.repeat(limit - 200);
    const exact = JSON.stringify({
      type: 'client-request', rpcId: 'r', method: 'tool.list', payload: { args: { pad } },
    });
    const buffered = Buffer.from(exact);
    const exactResponse = await rawHttp(base, {
      method: 'POST',
      pathname: '/v1/rpc',
      headers: { 'content-type': 'application/json', 'content-length': String(buffered.length) },
      body: buffered,
    });
    assert.equal(exactResponse.status, 200, `恰好 8MB 应 200（业务失败也是 200），实际 ${exactResponse.status}`);
  } finally {
    await shutdownQa(instance);
  }
});

test('TX-4：未知方法 → HTTP 200 + result.ok:false + biz.unknown_method，且 rpcId 原样回传', async () => {
  const instance = await bootQa('tx-unknown');
  try {
    const { base } = instance;
    for (const rpcId of ['r-7f3a', '', '中文-id', 42]) {
      // eslint-disable-next-line no-await-in-loop
      const response = await fetch(`${base}/v1/rpc`, {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({
          type: 'client-request', rpcId, method: 'biz.unknown_method', payload: { args: {} },
        }),
      });
      assert.equal(response.status, 200, '未知方法仍是业务失败，HTTP 200');
      const body = await response.json();
      assert.equal(body.type, 'server-response');
      assert.equal(body.rpcId, rpcId, `rpcId 必须原样回传，期望 ${JSON.stringify(rpcId)}，实际 ${JSON.stringify(body.rpcId)}`);
      assert.equal(body.result.ok, false);
      assert.equal(body.result.error.code, 'biz.unknown_method');
    }
    // 缺 rpcId → 回传 null（不报错）
    const noId = await fetch(`${base}/v1/rpc`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ type: 'client-request', method: 'biz.unknown_method', payload: { args: {} } }),
    });
    assert.equal(noId.status, 200);
    const noIdBody = await noId.json();
    assert.equal(noIdBody.rpcId, null, '缺 rpcId 时应回传 null');
    assert.equal(noIdBody.result.error.code, 'biz.unknown_method');
  } finally {
    await shutdownQa(instance);
  }
});

test('TX-5：SSE open 帧不带 id:，且 Last-Event-ID: N 只回 seq > N', async () => {
  const instance = await bootQa('tx-resume');
  try {
    const { base, dir } = instance;
    const sessionId = await newSession(base, { mode: 'ASK' });
    // 造 4 帧（两次 fs.read = 2 帧/次）
    for (let round = 0; round < 2; round += 1) {
      // eslint-disable-next-line no-await-in-loop
      await rpc(base, 'tool.invoke', { sessionId, toolName: 'fs.list', args: {} });
    }
    const events = await readEvents(dir, sessionId);
    assert.ok(events.length >= 4, `应有至少 4 帧，实际 ${events.length}`);
    const cursor = events[1].seq;
    const expectedTail = events.filter((frame) => frame.seq > cursor).map((frame) => frame.seq);

    // 1) 首次连接：open 无 id，且从 0 回放全部
    const first = collectSse(base, sessionId, null);
    await first.waitFor((frame) => frame.event === 'open');
    await first.waitFor((frame) => frame.id === events[events.length - 1].seq);
    const openFrame = first.frames.find((frame) => frame.event === 'open');
    assert.equal(openFrame.id, null, 'open 帧不得带 id:（否则会推进客户端 Last-Event-ID）');
    assert.equal(/^id:/m.test(openFrame.block), false, `open 帧文本里不得出现 id: 行，实际：${openFrame.block}`);
    assert.equal(openFrame.data.resumeFrom, 0, '未带游标时 open.resumeFrom 应为 0（从 1 开始回放）');
    assert.ok(openFrame.data.snapshot, 'open 帧必须携带快照');
    assert.equal(first.seqs()[0], 1, '未指定游标时应从 seq 1 开始回放');
    await first.close();

    // 2) 带 Last-Event-ID：只回 seq > cursor
    const resumed = collectSse(base, sessionId, cursor);
    await resumed.waitFor((frame) => frame.event === 'open');
    await resumed.waitFor((frame) => frame.id === expectedTail[expectedTail.length - 1]);
    const resumedSeqs = [...new Set(resumed.seqs())].sort((a, b) => a - b);
    assert.deepEqual(resumedSeqs, expectedTail, `Last-Event-ID=${cursor} 应只回 ${expectedTail.join(',')}，实际 ${resumedSeqs.join(',')}`);
    assert.equal(resumedSeqs.every((seq) => seq > cursor), true, '不得重发已确认 seq');
    const resumedOpen = resumed.frames.find((frame) => frame.event === 'open');
    assert.equal(resumedOpen.data.resumeFrom, cursor, 'open 帧应回显 resumeFrom');
    await resumed.close();

    // 3) 游标为最大 seq：不得回放任何历史帧
    const maxCursor = events[events.length - 1].seq;
    const empty = collectSse(base, sessionId, maxCursor);
    await empty.waitFor((frame) => frame.event === 'open');
    await empty.waitQuiet(300);
    assert.deepEqual(empty.seqs(), [], `Last-Event-ID=${maxCursor} 不应重发任何帧`);
    await empty.close();
  } finally {
    await shutdownQa(instance);
  }
});

test('TX-6：重启进程后 seq 不重置、旧事件不被覆盖、新帧严格 = 上一轮末尾 +1', async () => {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), 'qyra-qa-restart-'));
  /** @param {string} tag */
  const boot = async (tag) => {
    const config = resolveConfig([
      '--port', '0', '--data', dir, '--poll-ms', '20', '--debounce-ms', '40',
    ]);
    return { app: await startServer(config), tag };
  };

  let first;
  let second;
  try {
    // —— 第一轮 ——
    first = await boot('first');
    const sessionId = await newSession(first.app.url, { mode: 'ASK', title: '重启前会话' });
    await rpc(first.app.url, 'tool.invoke', { sessionId, toolName: 'fs.list', args: {} });
    await rpc(first.app.url, 'tool.invoke', { sessionId, toolName: 'fs.list', args: {} });
    await rpc(first.app.url, 'preview.setPhase', { sessionId, phase: 'GENERATING_UI' });
    const beforeEvents = await readEvents(dir, sessionId);
    const lastSeqBefore = beforeEvents[beforeEvents.length - 1].seq;
    assert.ok(lastSeqBefore >= 5, `重启前应有 ≥5 帧，实际 ${lastSeqBefore}`);
    // 记录字节级快照，用于验证"不覆盖旧消息"
    const eventsFile = path.join(dir, 'sessions', sessionId, 'events.jsonl');
    const bytesBefore = await fsp.readFile(eventsFile, 'utf8');
    const beforeLines = bytesBefore.split('\n').filter((line) => line.trim());
    const sessionBefore = await rpc(first.app.url, 'session.get', { sessionId });

    await first.app.close();
    first = null;
    await sleep(120);

    // —— 第二轮（同一 dataRoot，新进程）——
    second = await boot('second');
    const base = second.app.url;
    // 1) seq 未重置
    const sessionAfter = await rpc(base, 'session.get', { sessionId });
    assert.equal(sessionAfter.ok, true, '重启后会话必须仍可读');
    assert.equal(
      sessionAfter.value.session.lastSeq,
      lastSeqBefore,
      `重启后 lastSeq 必须保持 ${lastSeqBefore}（不得重置）`,
    );
    assert.equal(sessionAfter.value.session.title, sessionBefore.value.session.title, '会话标题应保留');
    assert.equal(sessionAfter.value.session.preview.phase, 'GENERATING_UI', '预览阶段应保留');

    // 2) 旧事件未被覆盖
    const bytesAfter = await fsp.readFile(eventsFile, 'utf8');
    const afterLines = bytesAfter.split('\n').filter((line) => line.trim());
    assert.ok(afterLines.length >= beforeLines.length, '重启不得截断事件真值');
    for (let index = 0; index < beforeLines.length; index += 1) {
      assert.equal(afterLines[index], beforeLines[index], `第 ${index + 1} 行旧事件被改写（不覆盖原则被破坏）`);
    }

    // 3) 新帧 seq 严格接续
    const invoked = await rpc(base, 'tool.invoke', { sessionId, toolName: 'fs.list', args: {} });
    assert.equal(invoked.ok, true, `重启后工具调用应可执行：${JSON.stringify(invoked.error)}`);
    await sleep(100);
    const afterEvents = await readEvents(dir, sessionId);
    const newFrames = afterEvents.filter((frame) => frame.seq > lastSeqBefore);
    assert.equal(newFrames.length, 2, `一次 fs.list 应产出 2 帧（tool.call + tool.result），实际 ${newFrames.length}`);
    assert.equal(newFrames[0].seq, lastSeqBefore + 1, `重启后首帧 seq 应为 ${lastSeqBefore + 1}`);
    assert.equal(newFrames[1].seq, lastSeqBefore + 2, 'seq 必须严格 +1，不得跳号');
    // seq 无空洞
    const allSeqs = afterEvents.map((frame) => frame.seq);
    for (let index = 1; index < allSeqs.length; index += 1) {
      assert.equal(allSeqs[index], allSeqs[index - 1] + 1, `seq 出现空洞：${allSeqs[index - 1]} → ${allSeqs[index]}`);
    }

    // 4) 重启后续传：Last-Event-ID = 重启前末帧 ⇒ 只回重启后新帧
    const resumed = collectSse(base, sessionId, lastSeqBefore);
    await resumed.waitFor((frame) => frame.event === 'open');
    await resumed.waitFor((frame) => frame.id === lastSeqBefore + 2);
    const seqs = [...new Set(resumed.seqs())].sort((a, b) => a - b);
    assert.deepEqual(
      seqs,
      [lastSeqBefore + 1, lastSeqBefore + 2],
      `重启后续传应只回 [${lastSeqBefore + 1}, ${lastSeqBefore + 2}]，实际 ${seqs.join(',')}`,
    );
    await resumed.close();

    // 5) 全量重放仍包含重启前的消息（不丢历史）
    const full = collectSse(base, sessionId, null);
    await full.waitFor((frame) => frame.event === 'open');
    await full.waitFor((frame) => frame.id === lastSeqBefore + 2);
    const fullSeqs = [...new Set(full.seqs())].sort((a, b) => a - b);
    assert.equal(fullSeqs.length, lastSeqBefore + 2, `全量重放应覆盖 1..${lastSeqBefore + 2}，实际 ${fullSeqs.length} 帧`);
    assert.equal(fullSeqs[0], 1, '全量重放必须从 seq 1 开始（历史未丢）');
    await full.close();
  } finally {
    if (first) await first.app.close().catch(() => {});
    if (second) await second.app.close().catch(() => {});
    await fsp.rm(dir, { recursive: true, force: true }).catch(() => {});
  }
});

test('TX-7：重复重启两次仍连续（防止"只修一次"）', async () => {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), 'qyra-qa-restart2-'));
  const boot = async () => {
    const config = resolveConfig(['--port', '0', '--data', dir, '--poll-ms', '20', '--debounce-ms', '40']);
    return startServer(config);
  };
  try {
    let app = await boot();
    const sessionId = await newSession(app.url, { mode: 'ASK' });
    await rpc(app.url, 'tool.invoke', { sessionId, toolName: 'fs.list', args: {} });
    /** @type {number[]} */
    const checkpoints = [];
    for (let round = 0; round < 2; round += 1) {
      const before = await readEvents(dir, sessionId);
      const lastSeq = before[before.length - 1].seq;
      checkpoints.push(lastSeq);
      await app.close();
      await sleep(100);
      app = await boot();
      // eslint-disable-next-line no-await-in-loop
      const invoked = await rpc(app.url, 'tool.invoke', { sessionId, toolName: 'fs.list', args: {} });
      assert.equal(invoked.ok, true, `第 ${round + 2} 轮调用失败：${JSON.stringify(invoked.error)}`);
      // eslint-disable-next-line no-await-in-loop
      await sleep(80);
      // eslint-disable-next-line no-await-in-loop
      const after = await readEvents(dir, sessionId);
      const fresh = after.filter((frame) => frame.seq > lastSeq);
      assert.equal(fresh.length, 2);
      assert.equal(fresh[0].seq, lastSeq + 1, `第 ${round + 2} 轮重启后 seq 未接续`);
    }
    assert.equal(checkpoints.length, 2);
    await app.close();
  } finally {
    await fsp.rm(dir, { recursive: true, force: true }).catch(() => {});
  }
});
