/**
 * QA · 端到端全链路（AC3 + AC5⑤ + AC7 的服务端可验证部分）。
 *
 * 真起服务、真 SSE、真写盘：prompt → 流式 → ASK 挂起 → allow_once → 写盘 →
 * artifact.created → preview.refresh → end，并断言 **帧顺序** 与 **seq 严格 +1 无空洞**、
 * 首帧 `open` 不带 `id:`。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import path from 'node:path';
import { seedDemo } from '../bin/qyra.mjs';
import { DEMO_PAGE_V2 } from '../src/engine/mock.mjs';
import {
  bootQa, shutdownQa, rpc, rpcRaw, newSession, readEvents, collectSse, sha256Of, sleep,
} from './qa-helpers.mjs';

/**
 * 期望出现的事件顺序：严格按 `docs/30-plan.md` P-C⑤ 的规范序
 * （`message.delta` → `tool.call` → `approval.requested` → `approval.resolved`
 *   → `artifact.created` → `preview.refresh` → `end`）。
 * `tool.result` 在架构里未规定与 `artifact.created` 的先后，故单独断言"存在于
 * approval.resolved 之后、end 之前"，不强行定序。
 * @type {string[]}
 */
const KEY_ORDER = [
  'message.created', // 用户消息
  'message.created', // 助手消息
  'tool.call',
  'approval.requested',
  'approval.resolved',
  'artifact.created',
  'preview.refresh',
  'end',
];

test('E2E-1：完整链路帧顺序严格符合 §5.1，seq 严格 +1 无空洞，open 无 id:', async () => {
  const instance = await bootQa('e2e-chain');
  const { base, dir } = instance;
  try {
    const session = await seedDemo(instance.app.ctx);
    const sessionId = session.id;
    const stream = collectSse(base, sessionId, null);

    // 首帧必须是 open，且不带 id:
    await stream.waitFor((frame) => frame.event === 'open', 5000);
    const openFrame = stream.frames[0];
    assert.equal(openFrame.event, 'open', '首帧必须是 open');
    assert.equal(openFrame.id, null, 'open 帧不带 id:');
    assert.equal(/^id:/m.test(openFrame.block), false, 'open 帧文本中不得出现 id: 行');
    assert.ok(openFrame.data.snapshot, 'open 帧应携带快照');
    assert.equal(openFrame.data.snapshot.mode, 'ASK', '示例会话应为 ASK 模式');

    const sent = await rpc(base, 'prompt.send', { sessionId, text: '把首页主色改成蓝色' });
    assert.equal(sent.ok, true, `prompt.send 失败：${JSON.stringify(sent.error)}`);
    assert.equal(typeof sent.value.turnId, 'string');
    assert.ok(sent.value.acceptedSeq >= 1, '受理即返回 acceptedSeq');

    // 等到 ASK 挂起，再批准
    const requested = await stream.waitFor(
      (frame) => frame.event === 'item' && frame.data.type === 'approval.requested',
      12000,
    );
    const pendingId = requested.data.payload.id;
    assert.equal(requested.data.payload.toolName, 'fs.write');
    assert.ok(requested.data.payload.argsPreview, '审批应带参数预览');

    const approved = await rpc(base, 'approval.respond', { sessionId, pendingId, decision: 'allow_once' });
    assert.equal(approved.ok, true, `批准失败：${JSON.stringify(approved.error)}`);
    assert.equal(approved.value.executed.status, 'ok', `批准后应执行成功：${JSON.stringify(approved.value.executed)}`);

    // 等到 end
    const endFrame = await stream.waitFor((frame) => frame.event === 'end', 15000);
    assert.equal(endFrame.data.payload.reason, 'done', '正常回合 end.reason 应为 done');
    await stream.waitQuiet(250);

    // —— 帧顺序断言 ——
    const items = stream.frames
      .filter((frame) => frame.event === 'item' || frame.event === 'end')
      .map((frame) => (frame.event === 'end' ? 'end' : frame.data.type));
    let cursor = 0;
    for (const expected of KEY_ORDER) {
      const found = items.indexOf(expected, cursor);
      assert.notEqual(found, -1, `帧顺序缺少 ${expected}；实际序列：${items.join(' → ')}`);
      cursor = found + 1;
    }
    // 流式：至少 3 条 message.delta，且都在 message.completed 之前
    const deltaCount = items.filter((type) => type === 'message.delta').length;
    assert.ok(deltaCount >= 3, `应有流式增量（≥3 条 message.delta），实际 ${deltaCount}`);
    assert.ok(items.includes('message.completed'), '助手消息应有 message.completed');
    // tool.result 必须落在 approval.resolved 之后、end 之前（工具卡终态不能丢）
    const resolvedAt = items.indexOf('approval.resolved');
    const resultAt = items.indexOf('tool.result');
    const endAt = items.indexOf('end');
    assert.ok(resultAt > resolvedAt, `tool.result 应在 approval.resolved 之后（resolved@${resolvedAt}, result@${resultAt}）`);
    assert.ok(resultAt < endAt, 'tool.result 应早于 end');
    // tool.call 在挂起时发出，decision 应为 ASK（挂起即挂起，不放行）
    const toolCall = stream.frames.find((frame) => frame.event === 'item' && frame.data.type === 'tool.call');
    assert.equal(toolCall.data.payload.toolName, 'fs.write');
    assert.equal(toolCall.data.payload.decision, 'ASK', 'tool.call 在挂起时刻的 decision 应为 ASK');
    // 终态由 tool.result 表达（status=ok），控制台据此把工具卡翻成成功
    const toolResult = stream.frames.find((frame) => frame.event === 'item' && frame.data.type === 'tool.result');
    assert.equal(toolResult.data.payload.status, 'ok', '获批后 tool.result 应为 ok');
    assert.equal(toolResult.data.payload.callId, toolCall.data.payload.callId, 'tool.result 必须回指同一 callId');
    // preview.refresh 必须在 end 之前
    const refreshIndex = stream.frames.findIndex(
      (frame) => frame.event === 'item' && frame.data.type === 'preview.refresh',
    );
    const endIndex = stream.frames.findIndex((frame) => frame.event === 'end');
    assert.ok(refreshIndex > 0 && refreshIndex < endIndex, 'preview.refresh 必须早于 end');

    // —— seq 严格 +1 无空洞 ——
    const seqs = stream.seqs();
    assert.ok(seqs.length >= 10, `本次回合应产生 ≥10 帧，实际 ${seqs.length}`);
    for (let index = 1; index < seqs.length; index += 1) {
      assert.equal(seqs[index], seqs[index - 1] + 1, `SSE 到达顺序的 seq 必须严格 +1：${seqs[index - 1]} → ${seqs[index]}`);
    }
    // 持久真值同样连续、且与 SSE 完全一致
    const events = await readEvents(dir, sessionId);
    const persisted = events.map((frame) => frame.seq);
    for (let index = 1; index < persisted.length; index += 1) {
      assert.equal(persisted[index], persisted[index - 1] + 1, 'events.jsonl 的 seq 必须无空洞');
    }
    assert.deepEqual(seqs, persisted, 'SSE 收到的 seq 集合必须与持久真值一致（不重不漏）');

    // —— 副作用落地 ——
    const target = path.join(dir, 'workspace', 'demo', 'index.html');
    const content = await fsp.readFile(target, 'utf8');
    assert.equal(content, DEMO_PAGE_V2, '写盘内容应为脚本 A 的 V2 页面');
    assert.ok(content.includes('#2f6fed'), '主色应改为 #2f6fed');
    const artifact = events.find((frame) => frame.itemType === 'artifact.created');
    assert.ok(artifact, '应产出 artifact.created');
    assert.equal(artifact.payload.fileName, 'index.html');
    assert.equal(artifact.payload.project, 'demo');
    assert.equal(await sha256Of(path.join(dir, 'artifacts', 'demo', 'index.html')), artifact.payload.sha256);
    // 事件序：artifact.created 晚于 approval.resolved
    const resolvedSeq = events.find((frame) => frame.itemType === 'approval.resolved').seq;
    assert.ok(artifact.seq > resolvedSeq, 'artifact.created 必须晚于 approval.resolved（先批准后落盘）');

    await stream.close();
  } finally {
    await shutdownQa(instance);
  }
});

test('E2E-2：ASSERT 拒绝路径 —— deny 后回合以 denied 收尾且零落盘', async () => {
  const instance = await bootQa('e2e-deny');
  const { base, dir } = instance;
  try {
    const session = await seedDemo(instance.app.ctx);
    const sessionId = session.id;
    const entry = path.join(dir, 'workspace', 'demo', 'index.html');
    const shaBefore = await sha256Of(entry);
    const stream = collectSse(base, sessionId, null);
    await stream.waitFor((frame) => frame.event === 'open');

    await rpc(base, 'prompt.send', { sessionId, text: '把首页主色改成蓝色' });
    const requested = await stream.waitFor(
      (frame) => frame.event === 'item' && frame.data.type === 'approval.requested',
      12000,
    );
    await rpc(base, 'approval.respond', {
      sessionId, pendingId: requested.data.payload.id, decision: 'deny',
    });
    const endFrame = await stream.waitFor((frame) => frame.event === 'end', 15000);
    assert.equal(endFrame.data.payload.reason, 'denied', '拒绝后回合应以 denied 收尾');
    await stream.waitQuiet(200);

    assert.equal(await sha256Of(entry), shaBefore, '拒绝后入口文件不得被改动');
    const events = await readEvents(dir, sessionId);
    assert.equal(events.filter((frame) => frame.itemType === 'artifact.created').length, 0, '拒绝后不得有产物事件');
    const errorFrame = events.find((frame) => frame.type === 'error');
    assert.ok(errorFrame, '拒绝后应推一帧 error（回合级错误）');
    assert.equal(errorFrame.payload.code, 'policy.denied_by_user');
    await stream.close();
  } finally {
    await shutdownQa(instance);
  }
});

test('E2E-3：PLAN 下设备控制脚本被拦，不弹审批、不入 pending', async () => {
  const instance = await bootQa('e2e-plan-device');
  const { base } = instance;
  try {
    const sessionId = await newSession(base, { mode: 'PLAN', title: 'qa-plan-device' });
    const stream = collectSse(base, sessionId, null);
    await stream.waitFor((frame) => frame.event === 'open');
    // 脚本 B（含 device.tap）
    await rpc(base, 'prompt.send', { sessionId, text: '点一下屏幕看看' });
    const endFrame = await stream.waitFor((frame) => frame.event === 'end', 12000);
    await stream.waitQuiet(200);
    assert.equal(endFrame.data.payload.reason, 'denied', 'PLAN 下设备控制应以 denied 收尾');
    const items = stream.frames.filter((frame) => frame.event === 'item').map((frame) => frame.data.type);
    assert.equal(items.includes('approval.requested'), false, 'PLAN 拦截不出弹层（不得有 approval.requested）');
    assert.ok(items.includes('tool.call'), '仍应出工具卡（可见"已被 PLAN 拦截"）');
    const pending = await rpc(base, 'approval.list', { sessionId });
    assert.equal(pending.value.pending.length, 0, 'PLAN 拦截不得留下 pending');
    await stream.close();
  } finally {
    await shutdownQa(instance);
  }
});

/**
 * 缺陷 D2 的 SSE 侧佐证：实时推给控制台的 `artifact.created` 帧里 `payload.seq` 也是 0，
 * 只有帧级 `id:` 是真实 seq。控制台若以 `payload.seq` 作产物键，重连后与即时渲染不一致。
 */
test('D2b 复现：实时 SSE 的 artifact.created 帧 payload.seq 应等于帧 id（当前为 0）', async () => {
  const instance = await bootQa('e2e-d2b');
  const { base } = instance;
  try {
    const sessionId = await newSession(base, { mode: 'ASK' });
    const stream = collectSse(base, sessionId, null);
    await stream.waitFor((frame) => frame.event === 'open');
    await rpc(base, 'artifact.save', {
      project: 'd2b', fileName: 'x.txt', text: 'live-seq', sessionId,
    });
    const frame = await stream.waitFor(
      (item) => item.event === 'item' && item.data.type === 'artifact.created',
      5000,
    );
    await sleep(50);
    assert.equal(
      frame.data.payload.seq,
      frame.id,
      `实时帧 payload.seq 应等于帧 id（id=${frame.id}，payload.seq=${frame.data.payload.seq}）`,
    );
    await stream.close();
  } finally {
    await shutdownQa(instance);
  }
});

/**
 * 缺陷 D2 同源第二症状（S3）：`tool.call` 帧的 `payload.pendingId` 恒为 null。
 *
 * §3.7 明示"审批通过后 … `pendingId` 保留在 `ToolCallRecord` 里可追溯"，但实现里
 * `emit('tool.call', record)` 先入队、`record.pendingId = pending.id` 后赋值，
 * 且帧在广播时已序列化 → 客户端拿到的永远是 null。
 * 根因指向：`src/kernel/rpc.mjs:301`（emit）与 `:328`（回填 pendingId），
 * 叠加 `src/core/bus.mjs:108`（浅拷贝 + 广播前序列化）。
 */
test('D2c 复现：tool.call 帧应保留 pendingId 以便追溯（当前恒为 null）', async () => {
  const instance = await bootQa('e2e-d2c');
  const { base, dir } = instance;
  try {
    const session = await seedDemo(instance.app.ctx);
    const sessionId = session.id;
    const stream = collectSse(base, sessionId, null);
    await stream.waitFor((frame) => frame.event === 'open');
    await rpc(base, 'prompt.send', { sessionId, text: '把首页主色改成蓝色' });
    const requested = await stream.waitFor(
      (frame) => frame.event === 'item' && frame.data.type === 'approval.requested',
      12000,
    );
    const pendingId = requested.data.payload.id;
    await rpc(base, 'approval.respond', { sessionId, pendingId, decision: 'allow_once' });
    await stream.waitFor((frame) => frame.event === 'end', 15000);
    await sleep(120);

    const events = await readEvents(dir, sessionId);
    const toolCall = events.find((frame) => frame.itemType === 'tool.call');
    assert.ok(toolCall, '应有 tool.call 帧');
    assert.equal(
      toolCall.payload.pendingId,
      pendingId,
      `tool.call.payload.pendingId 应回指 approval.requested 的 ${pendingId}，实际 ${JSON.stringify(toolCall.payload.pendingId)}`,
    );
    await stream.close();
  } finally {
    await shutdownQa(instance);
  }
});

/**
 * AC7④ 异常路径：**批准后执行失败**时，控制台工具卡必须收到终态。
 *
 * 验收口径（team-lead 第二轮追加）：
 * - 只有 **1 条** `tool.result(status:"failed")`，**不重复**（既不能 0 条卡在"已批准"，
 *   也不能 2 条让工具卡抖动/重复渲染）；
 * - 该终态必须**晚于** `approval.resolved`（否则卡片会先失败再"恢复成已批准"）；
 * - 错误码回指真实原因（`policy.write_out_of_bounds`），且 `callId` 与工具卡一致；
 * - 安全属性同步复核：越界目标文件从未被创建（闸门先于写盘）。
 */
test('AC7-4：批准后闸门失败 → 工具卡恰收到 1 条 failed 终态，且晚于 approval.resolved', async () => {
  const instance = await bootQa('e2e-toolcard-fail');
  const { base, dir } = instance;
  try {
    const sessionId = await newSession(base, { mode: 'ASK' });
    const stream = collectSse(base, sessionId, null);
    await stream.waitFor((frame) => frame.event === 'open', 5000);

    const invoked = await rpc(base, 'tool.invoke', {
      sessionId,
      toolName: 'fs.write',
      args: { path: '../../ac7-escape.txt', content: 'x' },
    });
    assert.equal(invoked.ok, true, '闸门在判定之后：应先挂起审批');
    assert.equal(invoked.value.status, 'approval_required');
    const { pendingId, callId } = invoked.value;

    // 订阅侧必须看到工具卡（ASK 态）
    const card = await stream.waitFor(
      (frame) => frame.event === 'item' && frame.data.type === 'tool.call',
      5000,
    );
    assert.equal(card.data.payload.callId, callId, '工具卡 callId 应与 invoke 响应一致');

    const approved = await rpcRaw(base, 'approval.respond', {
      sessionId, pendingId, decision: 'allow_once',
    });
    assert.equal(approved.status, 200, '业务失败仍须 HTTP 200');
    assert.equal(approved.result.ok, false, '批准后执行失败必须如实上报失败');
    assert.equal(approved.result.error.code, 'policy.write_out_of_bounds');
    // `extra` 按 errors.mjs 的 `toRpcError` 平铺进 error 对象（非 error.extra.*）
    assert.equal(approved.result.error.executed.status, 'failed', 'executed 应带失败终态');
    assert.equal(approved.result.error.executed.errorCode, 'policy.write_out_of_bounds');
    assert.equal(approved.result.error.callId, callId, '错误回执应回指 callId');

    // 静默窗口：等潜在重复帧也到齐
    await sleep(500);
    await stream.close();

    const events = await readEvents(dir, sessionId);
    const cards = events.filter((f) => f.itemType === 'tool.call' && f.payload.callId === callId);
    const results = events.filter((f) => f.itemType === 'tool.result' && f.payload.callId === callId);
    const resolved = events.filter((f) => f.itemType === 'approval.resolved');

    assert.equal(cards.length, 1, `同一 callId 只应有 1 张工具卡，实际 ${cards.length}`);
    assert.equal(
      results.length, 1,
      `批准后执行失败必须恰有 1 条 tool.result，实际 ${results.length} 条；`
      + `已发帧：${events.map((f) => f.itemType || f.type).join(',')}`,
    );
    assert.equal(results[0].payload.status, 'failed', '工具卡终态必须是 failed');
    assert.equal(results[0].payload.errorCode, 'policy.write_out_of_bounds');
    assert.equal(typeof results[0].payload.durationMs, 'number', '终态应带 durationMs');

    assert.equal(resolved.length, 1, 'approval.resolved 只应 1 条');
    assert.ok(
      results[0].seq > resolved[0].seq,
      `failed 终态必须晚于 approval.resolved（result.seq=${results[0].seq}, resolved.seq=${resolved[0].seq}）`,
    );

    // 失败路径不得产出产物
    assert.equal(
      events.filter((f) => f.itemType === 'artifact.created').length, 0,
      '被闸门拦下的调用不得产出 artifact.created',
    );
    // 安全属性：越界目标从未被创建
    assert.equal(await sha256Of(path.resolve(dir, '..', 'ac7-escape.txt')), null, '越界文件不应被创建');
    assert.equal(await sha256Of(path.join(dir, 'workspace', '..', '..', 'ac7-escape.txt')), null, '越界文件不应被创建（相对形态）');
  } finally {
    await shutdownQa(instance);
  }
});
