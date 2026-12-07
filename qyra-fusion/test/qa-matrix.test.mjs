/**
 * QA · AC2 对抗性验证：模式矩阵 12 组 + AUTO×CONTROL_DEVICE 强制 ASK + 审计可追溯。
 *
 * 断言依据：`docs/20-architecture.md` §3.7（14 行展开表 / 压缩 12 格）与
 * `docs/30-plan.md` §3 的 AC2 条目。
 *
 * 与工程师自测的区别：本文件同时用 `decide()` 纯函数与**真实内置工具 + 真实服务**
 * 两条路径验证同一张表，避免"表对而链路错"。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import {
  READ_CAPABILITIES, WRITE_CAPABILITIES, classify, decide, evaluate,
} from '../src/kernel/policy.mjs';
import { CAPABILITIES } from '../src/kernel/tools.mjs';
import {
  bootQa, shutdownQa, rpc, newSession, readEvents,
} from './qa-helpers.mjs';

/** 三类工具的代表能力集合（READ / WRITE / DEVICE）。 */
const CLASS_CAPS = Object.freeze({
  READ: ['READ_WORKSPACE'],
  WRITE: ['WRITE_WORKSPACE'],
  DEVICE: ['CONTROL_DEVICE'],
});

/**
 * §3.7 的 14 行展开表（逐字抄表，作为断言真值）。
 * @type {Array<{mode: string, cls: 'READ'|'WRITE'|'DEVICE',
 *   policy: 'AUTO_APPROVE'|'ASK', decision: string, code: string|null}>}
 */
const ROWS = [
  { mode: 'DENY', cls: 'READ', policy: 'AUTO_APPROVE', decision: 'ALLOW', code: null },
  { mode: 'DENY', cls: 'WRITE', policy: 'AUTO_APPROVE', decision: 'DENY', code: 'policy.denied_by_mode' },
  { mode: 'DENY', cls: 'DEVICE', policy: 'AUTO_APPROVE', decision: 'DENY', code: 'policy.denied_by_mode' },
  { mode: 'PLAN', cls: 'READ', policy: 'AUTO_APPROVE', decision: 'ALLOW', code: null },
  { mode: 'PLAN', cls: 'WRITE', policy: 'AUTO_APPROVE', decision: 'DENY', code: 'policy.denied_by_plan' },
  { mode: 'PLAN', cls: 'DEVICE', policy: 'AUTO_APPROVE', decision: 'DENY', code: 'policy.denied_by_plan' },
  { mode: 'ASK', cls: 'READ', policy: 'AUTO_APPROVE', decision: 'ALLOW', code: null },
  { mode: 'ASK', cls: 'WRITE', policy: 'AUTO_APPROVE', decision: 'ASK', code: 'policy.approval_required' },
  { mode: 'ASK', cls: 'WRITE', policy: 'ASK', decision: 'ASK', code: 'policy.approval_required' },
  { mode: 'ASK', cls: 'DEVICE', policy: 'ASK', decision: 'ASK', code: 'policy.approval_required' },
  { mode: 'AUTO', cls: 'READ', policy: 'AUTO_APPROVE', decision: 'ALLOW', code: null },
  { mode: 'AUTO', cls: 'WRITE', policy: 'AUTO_APPROVE', decision: 'ALLOW', code: null },
  { mode: 'AUTO', cls: 'WRITE', policy: 'ASK', decision: 'ASK', code: 'policy.approval_required' },
  { mode: 'AUTO', cls: 'DEVICE', policy: 'AUTO_APPROVE', decision: 'ASK', code: 'policy.approval_required' },
];

test('AC2-1：14 行展开表逐行一致，压缩后 12 个 (mode, cls) 格子全覆盖', () => {
  /** @type {Set<string>} */
  const covered = new Set();
  for (const row of ROWS) {
    const got = decide(row.mode, row.policy, CLASS_CAPS[row.cls]);
    assert.equal(
      got.decision,
      row.decision,
      `mode=${row.mode} cls=${row.cls} policy=${row.policy} 的 decision 应为 ${row.decision}，实际 ${got.decision}`,
    );
    assert.equal(got.code, row.code, `mode=${row.mode} cls=${row.cls} 的 code 应为 ${row.code}，实际 ${got.code}`);
    assert.equal(got.cls, row.cls, `classify 结果应为 ${row.cls}，实际 ${got.cls}`);
    covered.add(`${row.mode}|${row.cls}`);
  }
  assert.equal(covered.size, 12, `去重后应恰好 12 个格子，实际 ${covered.size}：${[...covered].sort().join(', ')}`);
});

test('AC2-2：D15 —— AUTO×DEVICE 在工具自述 AUTO_APPROVE 下仍强制 ASK', () => {
  const verdict = decide('AUTO', 'AUTO_APPROVE', ['CONTROL_DEVICE']);
  assert.equal(verdict.decision, 'ASK', 'AUTO 模式下设备控制必须降级为 ASK（安全底线高于便利）');
  assert.equal(verdict.code, 'policy.approval_required');
  // 同一条工具若"顺手"多声明写能力，仍属 DEVICE（CONTROL_DEVICE 优先）
  const mixed = decide('AUTO', 'AUTO_APPROVE', ['WRITE_WORKSPACE', 'CONTROL_DEVICE', 'EXECUTE_COMMANDS']);
  assert.equal(mixed.cls, 'DEVICE');
  assert.equal(mixed.decision, 'ASK');
});

test('AC2-3：ASK 模式不吃工具自述的 AUTO_APPROVE（全量询问）', () => {
  for (const policy of ['AUTO_APPROVE', 'ASK']) {
    const verdict = decide('ASK', policy, ['WRITE_WORKSPACE']);
    assert.equal(verdict.decision, 'ASK', `ASK 模式下 policy=${policy} 也必须询问`);
  }
});

test('AC2-4：decide() 是纯函数（同输入两次深相等，且不依赖调用顺序）', () => {
  const first = decide('AUTO', 'ASK', ['NETWORK_WRITE', 'READ_WORKSPACE']);
  const second = decide('AUTO', 'ASK', ['NETWORK_WRITE', 'READ_WORKSPACE']);
  assert.deepEqual(second, first);
  // 交叉调用后结果不变
  decide('DENY', 'AUTO_APPROVE', ['CONTROL_DEVICE']);
  assert.deepEqual(decide('AUTO', 'ASK', ['NETWORK_WRITE', 'READ_WORKSPACE']), first);
});

test('AC2-5：classify() 三类划分边界（14 项能力全部落位）', () => {
  for (const capability of CAPABILITIES) {
    const cls = classify([capability]);
    // CONTROL_DEVICE 不属于 READ/WRITE 任一词表，它是 DEVICE 类的唯一判据（§3.7）
    if (capability === 'CONTROL_DEVICE') {
      assert.equal(cls, 'DEVICE', 'CONTROL_DEVICE 单项即应判 DEVICE');
      continue;
    }
    if (READ_CAPABILITIES.includes(capability)) expectedRead(capability, cls);
    else if (WRITE_CAPABILITIES.includes(capability)) expectedWrite(capability, cls);
    else assert.fail(`能力 ${capability} 未归入 READ/WRITE 任一词表`);
  }
  assert.equal(classify(['READ_WORKSPACE', 'NETWORK_READ', 'USER_INTERACTION']), 'READ', '只读能力全集应判 READ');
  assert.equal(classify(['READ_WORKSPACE', 'WRITE_WORKSPACE']), 'WRITE', '只读+写入混合应判 WRITE');
  assert.equal(classify(['READ_DEVICE_SCREEN']), 'READ', 'READ_DEVICE_SCREEN 属只读集（§3.7 第 4 行注）');
});

function expectedRead(capability, cls) {
  assert.ok(['READ', 'DEVICE'].includes(cls), `只读能力 ${capability} 不应判为 ${cls}`);
}
function expectedWrite(capability, cls) {
  assert.ok(['WRITE', 'DEVICE'].includes(cls), `写入能力 ${capability} 不应判为 ${cls}`);
}

test('AC2-6：evaluate() 与 decide() 等价（工具对象便捷入口不引入第二套逻辑）', () => {
  for (const row of ROWS) {
    const tool = { permissionPolicy: row.policy, capabilities: CLASS_CAPS[row.cls] };
    assert.deepEqual(evaluate(row.mode, tool), decide(row.mode, row.policy, CLASS_CAPS[row.cls]));
  }
});

test('AC2-7：真实链路 —— 4 模式 × 3 类内置工具，判定与表中格子逐格一致', async () => {
  const instance = await bootQa('matrix');
  const { base, dir } = instance;
  try {
    // 预置一个只读目标文件（直接写盘，不经工具，避免依赖被测闸门）
    const { writeAndHash } = await import('./qa-helpers.mjs');
    await writeAndHash(`${dir}/workspace/qa-seed.txt`, 'qa-seed');

    /** 每个模式的期望 */
    const EXPECT = {
      DENY: {
        'fs.read': { status: 'ok' },
        'fs.write': { errorCode: 'policy.denied_by_mode' },
        'device.tap': { errorCode: 'policy.denied_by_mode' },
      },
      PLAN: {
        'fs.read': { status: 'ok' },
        'fs.write': { errorCode: 'policy.denied_by_plan' },
        'device.tap': { errorCode: 'policy.denied_by_plan' },
      },
      ASK: {
        'fs.read': { status: 'ok' },
        'fs.write': { status: 'approval_required' },
        'device.tap': { status: 'approval_required' },
      },
      AUTO: {
        'fs.read': { status: 'ok' },
        // fs.write 自述 ASK ⇒ AUTO×WRITE×ASK = ASK（表中第 13 行）
        'fs.write': { status: 'approval_required' },
        // D15 ⇒ AUTO×DEVICE 恒 ASK
        'device.tap': { status: 'approval_required' },
      },
    };

    const TOOL_ARGS = {
      'fs.read': { path: 'qa-seed.txt' },
      'fs.write': { path: 'qa-matrix.txt', content: 'x' },
      'device.tap': { x: 1, y: 2 },
    };

    for (const mode of ['DENY', 'PLAN', 'ASK', 'AUTO']) {
      const sessionId = await newSession(base, { mode });
      for (const toolName of Object.keys(EXPECT[mode])) {
        // eslint-disable-next-line no-await-in-loop
        const result = await rpc(base, 'tool.invoke', {
          sessionId, toolName, args: TOOL_ARGS[toolName],
        });
        const expect = EXPECT[mode][toolName];
        const label = `${mode} × ${toolName}`;
        if (expect.status) {
          assert.equal(result.ok, true, `${label} 应受理（ok:true），实际 ${JSON.stringify(result.error)}`);
          assert.equal(result.value.status, expect.status, `${label} 的 status 应为 ${expect.status}`);
        } else {
          assert.equal(result.ok, false, `${label} 应被拒，实际 status=${result.value && result.value.status}`);
          assert.equal(result.error.code, expect.errorCode, `${label} 的 code 应为 ${expect.errorCode}`);
        }
      }
    }

    // 审计：每个 (mode, tool) 判定至少一条 decision 记录，含 4 个必需字段
    const audit = await rpc(base, 'audit.list', { kind: 'decision', limit: 500 });
    assert.equal(audit.ok, true);
    const decisions = audit.value.entries;
    assert.ok(decisions.length >= 12, `12 次判定应至少 12 条 decision 审计，实际 ${decisions.length}`);
    for (const entry of decisions) {
      assert.ok(typeof entry.toolName === 'string' && entry.toolName, '审计缺 toolName');
      assert.ok(typeof entry.mode === 'string' && entry.mode, '审计缺 mode');
      assert.ok(['ALLOW', 'DENY', 'ASK'].includes(entry.decision), `审计 decision 非法：${entry.decision}`);
      assert.ok('code' in entry, '审计缺 code 字段（可为 null）');
    }
    // pendingId 字段必须存在（架构 P0-2 ④ 要求 toolName/mode/decision/code/pendingId 五字段）
    for (const entry of decisions) {
      assert.ok('pendingId' in entry, `审计缺 pendingId 字段：${JSON.stringify(entry)}`);
    }
  } finally {
    await shutdownQa(instance);
  }
});

test('AC2-8：被 PLAN/DENY 拦截时不产生任何 artifact.created（判定先于执行）', async () => {
  const instance = await bootQa('matrix-deny');
  const { base, dir } = instance;
  try {
    for (const mode of ['PLAN', 'DENY']) {
      const sessionId = await newSession(base, { mode });
      // eslint-disable-next-line no-await-in-loop
      const result = await rpc(base, 'tool.invoke', {
        sessionId, toolName: 'fs.write', args: { path: 'blocked.txt', content: 'should-not-land' },
      });
      assert.equal(result.ok, false, `${mode} 下 fs.write 必须被拒`);
      // eslint-disable-next-line no-await-in-loop
      const events = await readEvents(dir, sessionId);
      const created = events.filter((frame) => frame.itemType === 'artifact.created');
      assert.equal(created.length, 0, `${mode} 下不应出现 artifact.created，实际 ${created.length} 条`);
    }
  } finally {
    await shutdownQa(instance);
  }
});
