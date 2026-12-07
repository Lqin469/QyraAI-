/**
 * 预览（AC6）：5 条非法迁移、7 条合法迁移、自迁移幂等不发事件、
 * 双次确认（半写只刷 1 次）、100ms 内 8 次写合并为 1–2 次刷新。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { SessionRepo } from '../src/store/repos.mjs';
import { EventBus } from '../src/core/bus.mjs';
import { WorkspaceService } from '../src/kernel/workspace.mjs';
import {
  FileWatcher, ILLEGAL_TRANSITIONS, LEGAL_EDGES, PHASES, PreviewController,
} from '../src/kernel/preview.mjs';

/**
 * @returns {Promise<{sessions: SessionRepo, bus: EventBus, preview: PreviewController, dir: string}>}
 */
async function makeController(pollMs = 10, debounceMs = 30) {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), 'qyra-prev-'));
  const sessions = new SessionRepo({ dataRoot: dir, pollMs, debounceMs });
  await sessions.load();
  const bus = new EventBus({
    persist: async (sessionId, frame) => sessions.appendEvent(sessionId, frame),
  });
  const workspace = new WorkspaceService({
    dataRoot: dir,
    workspaceRoot: path.join(dir, 'workspace'),
  });
  const preview = new PreviewController({
    bus, sessions, workspace, pollMs, debounceMs,
  });
  return {
    sessions, bus, preview, dir,
  };
}

/**
 * @param {EventBus} bus
 * @param {string} sessionId
 * @returns {any[]}
 */
function phaseEvents(bus, sessionId) {
  return bus.replay(sessionId, 0).filter((frame) => frame.itemType === 'preview.phase');
}

test('5 条非法迁移全部拒绝，且 phase 保持迁移前的值', async () => {
  const { sessions, preview } = await makeController();
  assert.equal(ILLEGAL_TRANSITIONS.length, 5);
  for (const [from, to] of ILLEGAL_TRANSITIONS) {
    const session = await sessions.create({ title: `非法 ${from}→${to}` });
    await sessions.patch(session.id, { preview: { phase: from } });
    await assert.rejects(
      () => preview.setPhase(session.id, to),
      (error) => {
        assert.equal(error.code, 'policy.invalid_phase_transition');
        assert.ok(error.message.includes(from) && error.message.includes(to));
        return true;
      },
      `${from}→${to} 应被拒绝`,
    );
    assert.equal(preview.get(session.id).phase, from, `${from}→${to} 被拒后 phase 不得改变`);
  }
});

test('7 条合法迁移逐条通过并各发 1 条 preview.phase', async () => {
  const { sessions, bus, preview } = await makeController();
  const edges = [...LEGAL_EDGES.entries()].flatMap(([from, list]) => list.map((to) => [from, to]));
  assert.equal(edges.length, 7, `合法边应为 7 条，实际 ${edges.length}`);
  for (const [from, to] of edges) {
    const session = await sessions.create({ title: `合法 ${from}→${to}` });
    await sessions.patch(session.id, { preview: { phase: from } });
    await preview.setPhase(session.id, to, 'test');
    assert.equal(preview.get(session.id).phase, to);
    const events = phaseEvents(bus, session.id);
    assert.equal(events.length, 1);
    assert.deepEqual(events[0].payload.from, from);
    assert.deepEqual(events[0].payload.to, to);
  }
});

test('自迁移 X→X 幂等成功且不发事件', async () => {
  const { sessions, bus, preview } = await makeController();
  const session = await sessions.create({ title: '幂等' });
  await preview.setPhase(session.id, 'GENERATING_UI');
  const before = phaseEvents(bus, session.id).length;
  const result = await preview.setPhase(session.id, 'GENERATING_UI');
  assert.equal(result.phase, 'GENERATING_UI');
  assert.equal(phaseEvents(bus, session.id).length, before, '自迁移不得新增事件');
  for (const phase of PHASES) {
    const other = await sessions.create({ title: `自迁移 ${phase}` });
    await sessions.patch(other.id, { preview: { phase } });
    const count = phaseEvents(bus, other.id).length;
    await preview.setPhase(other.id, phase);
    assert.equal(phaseEvents(bus, other.id).length, count);
    assert.equal(preview.get(other.id).phase, phase);
  }
});

test('未知阶段 → biz.invalid_args', async () => {
  const { sessions, preview } = await makeController();
  const session = await sessions.create({ title: '未知阶段' });
  await assert.rejects(
    () => preview.setPhase(session.id, 'BUILDING_EVERYTHING'),
    (error) => error.code === 'biz.invalid_args',
  );
});

test('setMode：INTERACT/PICK/DRAW 合法，自迁移不发事件，非法值 → biz.invalid_mode', async () => {
  const { sessions, bus, preview } = await makeController();
  const session = await sessions.create({ title: '模式' });
  await preview.setMode(session.id, 'PICK');
  assert.equal(preview.get(session.id).mode, 'PICK');
  const modeEvents = () => bus.replay(session.id, 0).filter((frame) => frame.itemType === 'preview.mode');
  assert.equal(modeEvents().length, 1);
  await preview.setMode(session.id, 'PICK');
  assert.equal(modeEvents().length, 1);
  await assert.rejects(
    () => preview.setMode(session.id, 'ZOOM'),
    (error) => error.code === 'biz.invalid_mode',
  );
});

test('双次确认：半写（先写一半、等 1 个 poll、再写余下）只触发 1 次刷新', () => {
  /** @type {{mtimeMs: number, sizeBytes: number}} */
  let stat = { mtimeMs: 1000, sizeBytes: 100 };
  let clock = 0;
  /** @type {any[]} */
  const refreshes = [];
  let ticks = 0;
  /** @type {number|null} */
  let refreshAtTick = null;
  const watcher = new FileWatcher({
    entry: 'demo/index.html',
    baseline: { ...stat },
    getStat: () => stat,
    now: () => clock,
    pollMs: 10,
    debounceMs: 150,
    onRefresh: (decision) => {
      refreshes.push({ ...decision, tick: ticks });
      if (refreshAtTick === null) refreshAtTick = ticks;
    },
  });

  // 写一半
  stat = { mtimeMs: 1010, sizeBytes: 50 };
  ticks += 1; watcher.tick();
  clock += 10;
  ticks += 1; watcher.tick(); // 第一次稳定确认（进入 debounce 窗口）
  assert.equal(refreshes.length, 0, 'debounce 未到时不得刷新');

  // 等 1 个 poll 后再写余下
  clock += 10;
  stat = { mtimeMs: 1020, sizeBytes: 100 };
  ticks += 1; watcher.tick();
  clock += 10;
  ticks += 1; watcher.tick(); // 第二次稳定确认（合并进同一窗口）

  // 推进到 debounce 之后
  clock = 200;
  ticks += 1; watcher.tick();
  assert.equal(refreshes.length, 1, `半写只应触发 1 次刷新，实际 ${refreshes.length}`);
  assert.ok(refreshes[0].merged >= 2, '合并计数应 ≥ 2');
  assert.equal(refreshes[0].tick, 5, '刷新必须发生在第二次写之后');

  // 静置若干 tick，不得再刷
  for (let index = 0; index < 5; index += 1) {
    clock += 10;
    ticks += 1;
    watcher.tick();
  }
  assert.equal(refreshes.length, 1);
});

test('100ms 内连续写 8 次 → preview.refresh 次数 ∈ [1,2] 且 ≠ 8', () => {
  /** @type {{mtimeMs: number, sizeBytes: number}} */
  let stat = { mtimeMs: 2000, sizeBytes: 10 };
  let clock = 0;
  /** @type {any[]} */
  const refreshes = [];
  const watcher = new FileWatcher({
    entry: 'demo/index.html',
    baseline: { ...stat },
    getStat: () => stat,
    now: () => clock,
    pollMs: 10,
    debounceMs: 150,
    onRefresh: (decision) => refreshes.push(decision),
  });
  for (let index = 0; index < 8; index += 1) {
    stat = { mtimeMs: 2001 + index, sizeBytes: 10 + index };
    clock += 12;
    watcher.tick();
  }
  // 静置到 debounce 结束
  for (let index = 0; index < 30; index += 1) {
    clock += 20;
    watcher.tick();
  }
  assert.ok(refreshes.length >= 1, '至少要刷新 1 次');
  assert.ok(refreshes.length <= 2, `刷新次数应 ≤ 2，实际 ${refreshes.length}`);
  assert.notEqual(refreshes.length, 8);
});

test('文件不存在时 tick 不抛异常，也不刷新', () => {
  const watcher = new FileWatcher({
    entry: 'missing.html',
    getStat: () => null,
    now: () => 0,
    onRefresh: () => {
      throw new Error('不应刷新');
    },
  });
  const decision = watcher.tick();
  assert.equal(decision.changed, false);
});

test('preview.open 拒绝越界路径，并把入口写入会话快照', async () => {
  const { sessions, preview, dir } = await makeController();
  const session = await sessions.create({ title: '打开预览' });
  const workspaceRoot = path.join(dir, 'workspace');
  await fsp.mkdir(path.join(workspaceRoot, 'demo'), { recursive: true });
  await fsp.writeFile(path.join(workspaceRoot, 'demo', 'index.html'), '<h1>1</h1>', 'utf8');
  await assert.rejects(
    () => preview.open(session.id, '../../etc/passwd'),
    (error) => error.code === 'policy.write_out_of_bounds',
  );
  const state = await preview.open(session.id, 'demo/index.html');
  assert.equal(state.entry, 'demo/index.html');
  assert.equal(state.project, 'demo');
  assert.ok(state.baseline && state.baseline.sizeBytes > 0);
  preview.unwatch(session.id);
  preview.closeAll();
});
