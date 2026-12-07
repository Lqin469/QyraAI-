/**
 * 模式决策表（AC2）：14 行表 → 压缩 12 格全覆盖 + 纯函数性 + 审计落盘 + 审批引擎超时。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { resolveConfig } from '../src/config.mjs';
import {
  ApprovalEngine, MODE_ORDER, classify, decide,
} from '../src/kernel/policy.mjs';
import { startServer } from '../bin/qyra.mjs';

/** 每类工具的代表能力集。 */
const CAPS = {
  READ: ['READ_WORKSPACE'],
  WRITE: ['WRITE_WORKSPACE'],
  DEVICE: ['CONTROL_DEVICE'],
};

/** 架构 §3.7 的 14 行判定表（唯一实现依据）。 */
const TABLE = [
  { mode: 'DENY', cls: 'READ', policy: 'AUTO_APPROVE', decision: 'ALLOW', code: null },
  { mode: 'DENY', cls: 'WRITE', policy: 'AUTO_APPROVE', decision: 'DENY', code: 'policy.denied_by_mode' },
  { mode: 'DENY', cls: 'DEVICE', policy: 'ASK', decision: 'DENY', code: 'policy.denied_by_mode' },
  { mode: 'PLAN', cls: 'READ', policy: 'AUTO_APPROVE', decision: 'ALLOW', code: null },
  { mode: 'PLAN', cls: 'WRITE', policy: 'ASK', decision: 'DENY', code: 'policy.denied_by_plan' },
  { mode: 'PLAN', cls: 'DEVICE', policy: 'ASK', decision: 'DENY', code: 'policy.denied_by_plan' },
  { mode: 'ASK', cls: 'READ', policy: 'AUTO_APPROVE', decision: 'ALLOW', code: null },
  { mode: 'ASK', cls: 'WRITE', policy: 'AUTO_APPROVE', decision: 'ASK', code: 'policy.approval_required' },
  { mode: 'ASK', cls: 'WRITE', policy: 'ASK', decision: 'ASK', code: 'policy.approval_required' },
  { mode: 'ASK', cls: 'DEVICE', policy: 'ASK', decision: 'ASK', code: 'policy.approval_required' },
  { mode: 'AUTO', cls: 'READ', policy: 'AUTO_APPROVE', decision: 'ALLOW', code: null },
  { mode: 'AUTO', cls: 'WRITE', policy: 'AUTO_APPROVE', decision: 'ALLOW', code: null },
  { mode: 'AUTO', cls: 'WRITE', policy: 'ASK', decision: 'ASK', code: 'policy.approval_required' },
  { mode: 'AUTO', cls: 'DEVICE', policy: 'AUTO_APPROVE', decision: 'ASK', code: 'policy.approval_required' },
];

test('决策表 14 行逐行断言 decision 与 code', () => {
  for (const row of TABLE) {
    const verdict = decide(row.mode, row.policy, CAPS[row.cls]);
    assert.equal(classify(CAPS[row.cls]), row.cls, `分类错误：${row.cls}`);
    assert.equal(verdict.decision, row.decision, `${row.mode}×${row.cls}×${row.policy} 决策`);
    assert.equal(verdict.code, row.code, `${row.mode}×${row.cls}×${row.policy} 错误码`);
  }
});

test('压缩后 12 个 (mode, 工具类) 格子全部被覆盖', () => {
  const cells = new Set(TABLE.map((row) => `${row.mode}:${row.cls}`));
  assert.equal(cells.size, 12, `应有 12 个格子，实际 ${cells.size}`);
  for (const mode of MODE_ORDER) {
    for (const cls of Object.keys(CAPS)) {
      assert.ok(cells.has(`${mode}:${cls}`), `缺格子：${mode}×${cls}`);
    }
  }
});

test('AUTO × DEVICE × AUTO_APPROVE 仍为 ASK（D15 强制降级）', () => {
  const verdict = decide('AUTO', 'AUTO_APPROVE', ['CONTROL_DEVICE', 'READ_DEVICE_SCREEN']);
  assert.equal(verdict.cls, 'DEVICE');
  assert.equal(verdict.decision, 'ASK');
  assert.equal(verdict.code, 'policy.approval_required');
});

test('decide() 是纯函数（同输入两次深相等，且不依赖顺序）', () => {
  for (const row of TABLE) {
    const a = decide(row.mode, row.policy, CAPS[row.cls]);
    const b = decide(row.mode, row.policy, CAPS[row.cls]);
    assert.deepEqual(a, b);
    assert.deepEqual(Object.keys(a), ['decision', 'code', 'cls']);
  }
  // 输入不被修改
  const caps = ['WRITE_WORKSPACE'];
  decide('ASK', 'ASK', caps);
  assert.deepEqual(caps, ['WRITE_WORKSPACE']);
});

test('非法模式 → biz.invalid_mode', () => {
  assert.throws(() => decide('YOLO', 'ASK', CAPS.READ), (error) => error.code === 'biz.invalid_mode');
});

test('classify：READ/WRITE/DEVICE 三类边界', () => {
  assert.equal(classify(['READ_WORKSPACE', 'NETWORK_READ']), 'READ');
  assert.equal(classify(['READ_DEVICE_SCREEN', 'USER_INTERACTION']), 'READ');
  assert.equal(classify(['WRITE_WORKSPACE']), 'WRITE');
  assert.equal(classify(['EXECUTE_COMMANDS']), 'WRITE');
  assert.equal(classify(['CONTROL_DEVICE']), 'DEVICE');
  assert.equal(classify(['CONTROL_DEVICE', 'WRITE_WORKSPACE']), 'DEVICE');
  assert.equal(classify([]), 'WRITE', '空能力集不能当只读放行');
});

test('审批引擎：pending 表、前缀记忆、撤销、超时（注入时钟）', async () => {
  let clock = 1_700_000_000_000;
  const engine = new ApprovalEngine({ now: () => clock, timeoutMs: 120000 });
  const pending = await engine.request({
    sessionId: 's_1',
    callId: 'c_1',
    toolName: 'fs.write',
    capabilities: ['WRITE_WORKSPACE'],
    args: { path: 'demo/index.html', content: 'x' },
    patterns: ['fs.write:demo/*'],
    argsPreview: { path: 'demo/index.html' },
  });
  assert.equal(pending.id, 'p_1');
  assert.equal(pending.status, 'pending');
  assert.equal('args' in pending, false, 'args 原文不得外发');
  assert.deepEqual(engine.list('s_1').map((item) => item.id), ['p_1']);
  assert.equal(engine.list('s_9').length, 0);

  const resolved = await engine.respond('s_1', 'p_1', 'allow_prefix');
  assert.equal(resolved.decision, 'allow_prefix');
  assert.equal(resolved.args.path, 'demo/index.html', '内核内部可取回 args');
  assert.equal(engine.isRemembered('s_1', 'fs.write:demo/*'), true);
  assert.equal(engine.listPrefixes().includes('fs.write:demo/*'), true);
  assert.equal(engine.list('s_1').length, 0);

  assert.equal(await engine.revoke('s_1', 'fs.write:demo/*'), true);
  assert.equal(engine.isRemembered('s_1', 'fs.write:demo/*'), false);
  assert.equal(await engine.revoke('s_1', 'nope:*'), false);

  const p2 = await engine.request({
    sessionId: 's_1', callId: 'c_2', toolName: 'fs.write', args: {}, patterns: ['fs.write:*'],
  });
  clock += 120001;
  const expired = await engine.expire(clock);
  assert.deepEqual(expired.map((item) => item.id), [p2.id]);
  await assert.rejects(
    () => engine.respond('s_1', p2.id, 'allow_once'),
    (error) => error.code === 'perm.approval_not_found',
  );
});

test('审批引擎：不存在/重复决策 → perm.approval_not_found；非法决策 → biz.invalid_args', async () => {
  const engine = new ApprovalEngine({ now: () => 0 });
  const created = await engine.request({
    sessionId: 's_1', callId: 'c_1', toolName: 'fs.write', args: {},
  });
  await assert.rejects(
    () => engine.respond('s_1', 'p_999', 'allow_once'),
    (error) => error.code === 'perm.approval_not_found',
  );
  await assert.rejects(
    () => engine.respond('s_1', created.id, 'maybe'),
    (error) => error.code === 'biz.invalid_args',
  );
  await engine.respond('s_1', created.id, 'allow_once');
  await assert.rejects(
    () => engine.respond('s_1', created.id, 'allow_once'),
    (error) => error.code === 'perm.approval_not_found',
  );
});

test('每次判定在 audit 落 1 行，含 toolName/mode/decision/code/pendingId', async () => {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), 'qyra-policy-'));
  const config = resolveConfig(['--port', '0', '--data', dir, '--poll-ms', '20', '--debounce-ms', '40']);
  const app = await startServer(config);
  try {
    const created = await fetch(`${app.url}/v1/rpc`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({
        type: 'client-request', rpcId: 'r1', method: 'session.create', payload: { args: { title: '审计' } },
      }),
    }).then((response) => response.json());
    const sessionId = created.result.value.session.id;

    /** @param {string} method @param {Record<string, unknown>} args */
    const call = (method, args) => fetch(`${app.url}/v1/rpc`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({
        type: 'client-request', rpcId: 'r2', method, payload: { args },
      }),
    }).then((response) => response.json());

    // ① ASK + READ → ALLOW
    const read = await call('tool.invoke', { sessionId, toolName: 'fs.list', args: {} });
    assert.equal(read.result.ok, true);
    // ② PLAN + WRITE → denied_by_plan
    await call('mode.set', { sessionId, mode: 'PLAN' });
    const plan = await call('tool.invoke', { sessionId, toolName: 'fs.write', args: { path: 'x.txt', content: 'x' } });
    assert.equal(plan.result.ok, false);
    assert.equal(plan.result.error.code, 'policy.denied_by_plan');
    // ③ DENY + DEVICE → denied_by_mode
    await call('mode.set', { sessionId, mode: 'DENY' });
    const deny = await call('tool.invoke', { sessionId, toolName: 'device.tap', args: { x: 1, y: 2 } });
    assert.equal(deny.result.error.code, 'policy.denied_by_mode');
    // ④ AUTO + DEVICE → approval_required（强制降级）
    await call('mode.set', { sessionId, mode: 'AUTO' });
    const ask = await call('tool.invoke', { sessionId, toolName: 'device.tap', args: { x: 1, y: 2 } });
    assert.equal(ask.result.ok, true);
    assert.equal(ask.result.value.status, 'approval_required');
    assert.equal(ask.result.value.decision, 'ASK');

    const audit = await call('audit.list', { sessionId, kind: 'decision' });
    const entries = audit.result.value.entries;
    assert.equal(entries.length, 4, `判定审计应有 4 条，实际 ${entries.length}`);
    for (const entry of entries) {
      for (const key of ['toolName', 'mode', 'decision', 'code', 'pendingId']) {
        assert.ok(key in entry, `审计缺少字段：${key}`);
      }
    }
    const codes = entries.map((entry) => entry.code);
    assert.ok(codes.includes('policy.denied_by_plan'));
    assert.ok(codes.includes('policy.denied_by_mode'));
    assert.ok(codes.includes('policy.approval_required'));
    // 审计行已落盘（按日 JSONL）
    const auditFile = path.join(dir, 'audit', `${new Date().toISOString().slice(0, 10)}.jsonl`);
    const lines = (await fsp.readFile(auditFile, 'utf8')).trim().split('\n');
    assert.ok(lines.length >= 4);
  } finally {
    await app.close();
  }
});
