/**
 * QA · AC5（产物落盘/校验/标签/索引/事件时序）+ AC6（预览阶段机/半写/合并刷新）对抗性验证。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import path from 'node:path';
import { typeLabelOf, PROJECT_NAME_RULES } from '../src/kernel/artifacts.mjs';
import { FileWatcher, ILLEGAL_TRANSITIONS, LEGAL_EDGES, PHASES } from '../src/kernel/preview.mjs';
import {
  bootQa, shutdownQa, rpc, rpcRaw, newSession, readEvents, sha256Of, sleep,
} from './qa-helpers.mjs';

/** 期望的 8 类类型标签（AC5③）。 */
const TYPE_LABELS = Object.freeze([
  ['a.apk', 'APK'],
  ['a.aab', 'AAB'],
  ['a.jar', 'JAR'],
  ['a.zip', 'ZIP'],
  ['a.txt', 'TXT'],
  ['a.pdf', 'PDF'],
  ['a.png', '图片'],
  ['a.bin', '文件'],
]);

test('AC5-1：同字节流连续保存三次 → 3 个文件，名字 a.apk / a_1.apk / a_2.apk，sha256 全等', async () => {
  const instance = await bootQa('artifact-dedup');
  const { base, dir } = instance;
  try {
    const content = Buffer.from('QYRA-APK-BYTES-0123456789');
    const base64 = content.toString('base64');
    const expectedSha = (await import('node:crypto')).createHash('sha256').update(content).digest('hex');
    /** @type {string[]} */
    const names = [];
    /** @type {string[]} */
    const shas = [];
    for (let round = 0; round < 3; round += 1) {
      // eslint-disable-next-line no-await-in-loop
      const saved = await rpc(base, 'artifact.save', {
        project: 'demo', fileName: 'a.apk', contentBase64: base64,
      });
      assert.equal(saved.ok, true, `第 ${round + 1} 次保存应成功：${JSON.stringify(saved.error)}`);
      names.push(saved.value.artifact.fileName);
      shas.push(saved.value.artifact.sha256);
    }
    assert.deepEqual(names, ['a.apk', 'a_1.apk', 'a_2.apk'], '重名必须递增 _1/_2，不得覆盖');
    assert.deepEqual(shas, [expectedSha, expectedSha, expectedSha], '三次保存内容 sha256 必须一致');
    const ids = new Set();
    for (const name of names) {
      const file = path.join(dir, 'artifacts', 'demo', name);
      // eslint-disable-next-line no-await-in-loop
      assert.equal(await sha256Of(file), expectedSha, `${name} 落盘内容与期望不一致`);
      ids.add(file);
    }
    assert.equal(ids.size, 3, '必须落成 3 个物理文件');
  } finally {
    await shutdownQa(instance);
  }
});

test('AC5-2：非法项目名（非空 5 条）全部拒为 biz.invalid_project_name + 中文原因；64 字符边界合法', async () => {
  const instance = await bootQa('artifact-name');
  const { base } = instance;
  try {
    const BAD = [
      ['a'.repeat(PROJECT_NAME_RULES.maxLength + 1), '超过'],
      ['a:b', '字符'],
      ['..', '..'],
      ['.hidden', '开头'],
      ['trailing.', '结尾'],
    ];
    for (const [project, reasonHint] of BAD) {
      // eslint-disable-next-line no-await-in-loop
      const result = await rpcRaw(base, 'artifact.save', { project, fileName: 'x.txt', text: 'x' });
      assert.equal(result.status, 200, `项目名 ${JSON.stringify(project)} 属业务失败，HTTP 应 200`);
      assert.equal(result.result.ok, false, `非法项目名 ${JSON.stringify(project)} 未被拒绝`);
      assert.equal(
        result.result.error.code,
        'biz.invalid_project_name',
        `项目名 ${JSON.stringify(project)}（${reasonHint}）应返回 biz.invalid_project_name，`
        + `实际 ${result.result.error.code}`,
      );
      assert.match(
        String(result.result.error.message),
        /项目名不合法/,
        `message 应含中文原因（提示 ${reasonHint}），实际：${result.result.error.message}`,
      );
      assert.ok(
        String(result.result.error.message).length > '项目名不合法'.length,
        `message 应给出具体原因，实际：${result.result.error.message}`,
      );
    }
    // 边界：恰好 64 字符必须合法
    const boundary = 'b'.repeat(PROJECT_NAME_RULES.maxLength);
    const ok = await rpcRaw(base, 'artifact.save', { project: boundary, fileName: 'ok.txt', text: 'x' });
    assert.equal(ok.result.ok, true, '恰好 64 字符的项目名应合法');
  } finally {
    await shutdownQa(instance);
  }
});

/**
 * 缺陷 D3 复现（S3，不阻塞交付）：空项目名走 RPC 时返回 `biz.invalid_args`，
 * 而 AC5② 明确把"空"列为应返回 `biz.invalid_project_name` + 中文原因的情形。
 *
 * 根因指向：`src/kernel/rpc.mjs:688` 的 `argString(args, 'project')` 在进入
 * `src/kernel/artifacts.mjs:57 validateProjectName` 之前就以"缺少参数"短路，
 * 使 `validateProjectName('')` 的"项目名不能为空"分支经 RPC 不可达（单元测试绿、接口口径错）。
 */
test('D3 复现：空项目名应返回 biz.invalid_project_name（当前为 biz.invalid_args）', async () => {
  const instance = await bootQa('d3-repro');
  try {
    const { base } = instance;
    const result = await rpcRaw(base, 'artifact.save', { project: '', fileName: 'x.txt', text: 'x' });
    assert.equal(result.result.ok, false, '空项目名必须被拒');
    assert.equal(
      result.result.error.code,
      'biz.invalid_project_name',
      `空项目名应返回 biz.invalid_project_name（AC5②），实际 ${result.result.error.code}：${result.result.error.message}`,
    );
    assert.match(String(result.result.error.message), /项目名不合法/);
  } finally {
    await shutdownQa(instance);
  }
});

test('AC5-3：8 类类型标签全覆盖（单元 + 落盘后一致）', async () => {
  for (const [fileName, label] of TYPE_LABELS) {
    assert.equal(typeLabelOf(fileName), label, `${fileName} 的 typeLabel 应为 ${label}`);
  }
  // 大小写不敏感
  assert.equal(typeLabelOf('A.APK'), 'APK', '扩展名应大小写不敏感');
  const instance = await bootQa('artifact-label');
  try {
    const { base } = instance;
    for (const [fileName, label] of TYPE_LABELS) {
      // eslint-disable-next-line no-await-in-loop
      const saved = await rpc(base, 'artifact.save', { project: 'labels', fileName, text: 'x' });
      assert.equal(saved.ok, true, `${fileName} 保存失败：${JSON.stringify(saved.error)}`);
      assert.equal(saved.value.artifact.typeLabel, label);
    }
  } finally {
    await shutdownQa(instance);
  }
});

test('AC5-4：索引项字段齐全（11 字段）+ 类型标签 + MIME 对照', async () => {
  const instance = await bootQa('artifact-index');
  const { base } = instance;
  try {
    const saved = await rpc(base, 'artifact.save', {
      project: 'idx', fileName: 'shot.png', text: 'not-a-real-png',
    });
    assert.equal(saved.ok, true);
    const id = saved.value.artifact.id;
    const listed = await rpc(base, 'artifact.list', { project: 'idx' });
    assert.equal(listed.ok, true);
    const found = listed.value.artifacts.find((item) => item.id === id);
    assert.ok(found, '落盘后必须可从 artifact.list 查到');
    const REQUIRED = [
      'id', 'project', 'fileName', 'extension', 'mime', 'typeLabel',
      'sizeBytes', 'lastModified', 'path', 'uri', 'sha256',
    ];
    for (const field of REQUIRED) {
      assert.ok(field in found, `索引项缺字段：${field}`);
      assert.notEqual(found[field], undefined, `索引项字段 ${field} 不应为 undefined`);
    }
    assert.equal(found.mime, 'image/png');
    assert.equal(found.typeLabel, '图片');
    assert.equal(found.uri, `/v1/artifacts/${id}/raw`);
    assert.equal(typeof found.sizeBytes, 'number');
    assert.ok(!Number.isNaN(Date.parse(found.lastModified)), 'lastModified 应为可解析时间');
  } finally {
    await shutdownQa(instance);
  }
});

test('AC5-5：artifact.created 在 save() 返回前已落 in events.jsonl，且响应里的 seq 与持久帧一致', async () => {
  const instance = await bootQa('artifact-event');
  const { base, dir } = instance;
  try {
    const sessionId = await newSession(base, { mode: 'ASK' });
    const saved = await rpc(base, 'artifact.save', {
      project: 'evt', fileName: 'index.html', text: '<h1>hi</h1>', sessionId,
    });
    assert.equal(saved.ok, true, `保存失败：${JSON.stringify(saved.error)}`);
    const artifact = saved.value.artifact;
    // 紧接响应之后立刻读真值文件：事件必须已经在盘上（不是等 SSE）
    const events = await readEvents(dir, sessionId);
    const frame = events.find((item) => item.itemType === 'artifact.created'
      && item.payload && item.payload.id === artifact.id);
    assert.ok(frame, `events.jsonl 缺少 artifact.created（id=${artifact.id}）`);
    assert.equal(artifact.seq, frame.seq, '响应里的 artifact.seq 应等于持久帧的 seq');
    // 该帧必须是本会话最后一条（落盘即出事件，响应之后才可能有后续帧）
    assert.equal(events[events.length - 1].seq, frame.seq, 'artifact.created 应为当前最后一帧');
    // 文件大小与事件一致
    assert.equal(artifact.sizeBytes, Buffer.byteLength('<h1>hi</h1>'));
  } finally {
    await shutdownQa(instance);
  }
});

test('AC5-6：产物取件 /v1/artifacts/:id/raw 返回 200、content-type 与 mime 一致', async () => {
  const instance = await bootQa('artifact-raw');
  const { base } = instance;
  try {
    const saved = await rpc(base, 'artifact.save', {
      project: 'raw', fileName: 'note.txt', text: 'hello-raw',
    });
    const artifact = saved.value.artifact;
    const response = await fetch(`${base}${artifact.uri}`);
    assert.equal(response.status, 200, '取件应 200');
    assert.equal(response.headers.get('content-type'), artifact.mime, 'content-type 应与索引 mime 一致');
    assert.equal(response.headers.get('x-content-type-options'), 'nosniff');
    assert.equal(await response.text(), 'hello-raw', '取件内容必须与落盘一致');

    // 未知 id → biz.not_found（映射 404）
    const missing = await fetch(`${base}/v1/artifacts/a_nope/raw`);
    assert.equal(missing.status, 404, '未知产物应 404');
    const body = await missing.json();
    assert.equal(body.error.code, 'biz.not_found');
  } finally {
    await shutdownQa(instance);
  }
});

/**
 * 缺陷 D2 复现（S3，不阻塞交付，但破坏"可重放"语义）：
 * `artifact.created` 帧的 `payload.seq` 恒为 0，而 `frame.seq` 与 RPC 响应里的
 * `artifact.seq` 是真实 seq。重放 `events.jsonl`（或收到实时 SSE 帧）的客户端拿到的是 0，
 * 与即时响应不一致 → 以 `payload.seq` 作键的产物投影在重连/重启后会错位。
 *
 * 根因指向：`src/kernel/artifacts.mjs:231-240` —— `artifact.seq` 初始写死 0，
 * 作为 `payload` 传入 `bus.append`（`src/core/bus.mjs:108` 浅拷贝、117 行前已序列化落盘），
 * 拿到 `frame.seq` 后才回填 `artifact.seq`，此时事件已经持久化并广播完毕。
 */
test('D2 复现：artifact.created 帧的 payload.seq 应等于 frame.seq（当前恒为 0）', async () => {
  const instance = await bootQa('d2-repro');
  const { base, dir } = instance;
  try {
    const sessionId = await newSession(base, { mode: 'ASK' });
    const saved = await rpc(base, 'artifact.save', {
      project: 'd2', fileName: 'x.txt', text: 'payload-seq', sessionId,
    });
    const events = await readEvents(dir, sessionId);
    const frame = events.find((item) => item.itemType === 'artifact.created'
      && item.payload && item.payload.id === saved.value.artifact.id);
    assert.ok(frame, '缺少 artifact.created 帧');
    assert.equal(
      frame.payload.seq,
      frame.seq,
      `持久帧的 payload.seq 应等于帧 seq（frame.seq=${frame.seq}，payload.seq=${frame.payload.seq}），`
      + '否则重放/SSE 客户端看到的产物 seq 与响应不一致',
    );
  } finally {
    await shutdownQa(instance);
  }
});
test('AC6-1：5 条非法阶段迁移全被拒，且 phase 保持原值', async () => {
  const instance = await bootQa('preview-illegal');
  const { base } = instance;
  try {
    for (const [from, to] of ILLEGAL_TRANSITIONS) {
      const sessionId = await newSession(base, { mode: 'ASK' });
      // 先把会话驱动到 from 阶段（沿合法边逐跳）
      // eslint-disable-next-line no-await-in-loop
      for (const step of pathToPhase(from)) {
        // eslint-disable-next-line no-await-in-loop
        const moved = await rpc(base, 'preview.setPhase', { sessionId, phase: step });
        assert.equal(moved.ok, true, `合法迁移 ${step} 失败：${JSON.stringify(moved.error)}`);
      }
      // eslint-disable-next-line no-await-in-loop
      const current = await rpc(base, 'preview.get', { sessionId });
      assert.equal(current.value.preview.phase, from, `前置条件失败：当前应为 ${from}`);
      // eslint-disable-next-line no-await-in-loop
      const illegal = await rpcRaw(base, 'preview.setPhase', { sessionId, phase: to });
      assert.equal(illegal.status, 200, '非法迁移属业务失败，HTTP 应 200');
      assert.equal(illegal.result.ok, false, `${from}→${to} 应被拒`);
      assert.equal(illegal.result.error.code, 'policy.invalid_phase_transition');
      assert.equal(illegal.result.error.from, from);
      assert.equal(illegal.result.error.to, to);
      // eslint-disable-next-line no-await-in-loop
      const after = await rpc(base, 'preview.get', { sessionId });
      assert.equal(after.value.preview.phase, from, `${from}→${to} 被拒后 phase 必须保持不变`);
    }
  } finally {
    await shutdownQa(instance);
  }
});

/**
 * 给出从 IDLE 走到目标阶段的合法跳序列。
 * @param {string} phase
 * @returns {string[]}
 */
function pathToPhase(phase) {
  if (phase === 'IDLE') return [];
  if (phase === 'GENERATING_UI') return ['GENERATING_UI'];
  if (phase === 'AWAITING_CONFIRM') return ['GENERATING_UI', 'AWAITING_CONFIRM'];
  if (phase === 'DEVELOPING_BACKEND') return ['GENERATING_UI', 'AWAITING_CONFIRM', 'DEVELOPING_BACKEND'];
  throw new Error(`未知阶段：${phase}`);
}

test('AC6-2：7 条合法迁移逐条通过；自迁移 X→X 幂等且不发 preview.phase 事件', async () => {
  const instance = await bootQa('preview-legal');
  const { base, dir } = instance;
  try {
    // 逐条验证边表（每条边用独立会话，避免相互干扰）
    for (const [from, targets] of LEGAL_EDGES.entries()) {
      for (const to of targets) {
        const sessionId = await newSession(base, { mode: 'ASK' });
        // eslint-disable-next-line no-await-in-loop
        for (const step of pathToPhase(from)) {
          // eslint-disable-next-line no-await-in-loop
          await rpc(base, 'preview.setPhase', { sessionId, phase: step });
        }
        // eslint-disable-next-line no-await-in-loop
        const moved = await rpcRaw(base, 'preview.setPhase', { sessionId, phase: to });
        assert.equal(moved.result.ok, true, `合法边 ${from}→${to} 应通过：${JSON.stringify(moved.result.error)}`);
        assert.equal(moved.result.value.preview.phase, to);
      }
    }
    // 自迁移
    const sessionId = await newSession(base, { mode: 'ASK' });
    await rpc(base, 'preview.setPhase', { sessionId, phase: 'GENERATING_UI' });
    const before = await readEvents(dir, sessionId);
    const phaseFramesBefore = before.filter((frame) => frame.itemType === 'preview.phase').length;
    const self = await rpcRaw(base, 'preview.setPhase', { sessionId, phase: 'GENERATING_UI' });
    assert.equal(self.result.ok, true, '自迁移应幂等成功');
    const after = await readEvents(dir, sessionId);
    const phaseFramesAfter = after.filter((frame) => frame.itemType === 'preview.phase').length;
    assert.equal(phaseFramesAfter, phaseFramesBefore, '自迁移不得产生 preview.phase 事件');
  } finally {
    await shutdownQa(instance);
  }
});

test('AC6-3：双次确认 —— 半写不刷新、写完只刷新一次（注入时钟，确定性）', () => {
  /** @type {{at: number}} */
  const clock = { at: 1000 };
  /** @type {{mtimeMs: number, sizeBytes: number}} */
  let stat = { mtimeMs: 100, sizeBytes: 10 };
  /** @type {Array<{path: string, merged: number, atStat: string}>} */
  const refreshes = [];
  const watcher = new FileWatcher({
    getStat: () => ({ ...stat }),
    entry: 'index.html',
    now: () => clock.at,
    pollMs: 10,
    debounceMs: 40,
    baseline: { mtimeMs: 100, sizeBytes: 10 },
    onRefresh: (decision) => {
      refreshes.push({ ...decision, atStat: `${stat.mtimeMs}:${stat.sizeBytes}` });
    },
  });

  // 稳态基线：不触发
  watcher.tick();
  assert.equal(refreshes.length, 0, '稳态不应刷新');

  // 写一半（mtime/size 变化）→ 只观测到变化，不刷新
  stat = { mtimeMs: 200, sizeBytes: 5 };
  clock.at += 10;
  watcher.tick();
  assert.equal(refreshes.length, 0, '半写的第一跳不应刷新');

  // 写余下 → 又一次变化
  stat = { mtimeMs: 300, sizeBytes: 20 };
  clock.at += 10;
  watcher.tick();
  assert.equal(refreshes.length, 0, '第二次变化的当跳仍不应刷新');

  // 稳定判定 + debounce 窗口过去
  clock.at += 10;
  watcher.tick(); // 连续两次同版本 ⇒ stable，登记 pending
  clock.at += 100;
  watcher.tick(); // 窗口到期 ⇒ 刷新
  assert.equal(refreshes.length, 1, `半写+写完应恰好 1 次刷新，实际 ${refreshes.length}`);
  assert.equal(refreshes[0].atStat, '300:20', '刷新必须发生"写完"之后（观测到最终版本）');
  assert.equal(refreshes[0].path, 'index.html');

  // 再稳态若干跳：不得重复刷新
  for (let i = 0; i < 3; i += 1) {
    clock.at += 100;
    watcher.tick();
  }
  assert.equal(refreshes.length, 1, '稳态后不得重复刷新');
});

test('AC6-4：连续写合并 —— 100ms 内 8 次写，刷新次数 ∈ [1,2] 且 ≠ 8（注入时钟）', () => {
  /** @type {{at: number}} */
  const clock = { at: 1000 };
  /** @type {{mtimeMs: number, sizeBytes: number}} */
  let stat = { mtimeMs: 100, sizeBytes: 10 };
  const refreshes = [];
  const watcher = new FileWatcher({
    getStat: () => ({ ...stat }),
    entry: 'index.html',
    now: () => clock.at,
    pollMs: 10,
    debounceMs: 40,
    baseline: { mtimeMs: 100, sizeBytes: 10 },
    onRefresh: (decision) => refreshes.push(decision),
  });
  watcher.tick();
  // 8 次快速写：每 10ms 一次
  for (let index = 0; index < 8; index += 1) {
    stat = { mtimeMs: 200 + index, sizeBytes: 10 + index };
    clock.at += 10;
    watcher.tick();
  }
  // 稳定窗口 + debounce
  for (let index = 0; index < 6; index += 1) {
    clock.at += 20;
    watcher.tick();
  }
  assert.ok(refreshes.length >= 1, '连续写必须至少刷新一次');
  assert.ok(refreshes.length <= 2, `连续写 8 次应合并为 1~2 次刷新，实际 ${refreshes.length}`);
  assert.notEqual(refreshes.length, 8, '不得 8 次全发');
});

test('AC6-5：真实服务下连写 8 次 → preview.refresh ∈ [1,2]', async () => {
  const instance = await bootQa('preview-merge');
  const { base, dir } = instance;
  try {
    const sessionId = await newSession(base, { mode: 'ASK' });
    const entry = path.join(dir, 'workspace', 'demo', 'index.html');
    await fsp.mkdir(path.dirname(entry), { recursive: true });
    await fsp.writeFile(entry, '<h1>v0</h1>');
    const opened = await rpc(base, 'preview.open', { sessionId, path: 'demo/index.html' });
    assert.equal(opened.ok, true, `预览打开失败：${JSON.stringify(opened.error)}`);

    const startSeq = (await readEvents(dir, sessionId)).length;
    for (let index = 1; index <= 8; index += 1) {
      // eslint-disable-next-line no-await-in-loop
      await fsp.writeFile(entry, `<h1>v${index}</h1>`);
      // eslint-disable-next-line no-await-in-loop
      await sleep(6);
    }
    await sleep(600);
    const events = await readEvents(dir, sessionId);
    const refreshes = events.slice(startSeq).filter((frame) => frame.itemType === 'preview.refresh');
    assert.ok(refreshes.length >= 1, '连续写必须触发刷新');
    assert.ok(refreshes.length <= 2, `8 次连写应合并为 1~2 次刷新，实际 ${refreshes.length}`);
    const last = refreshes[refreshes.length - 1];
    assert.equal(last.payload.path, 'demo/index.html');
    assert.equal(last.payload.reason, 'watcher');
  } finally {
    await shutdownQa(instance);
  }
});

test('AC6-6：非法阶段名 → biz.invalid_args（与非法迁移区分开）', async () => {
  const instance = await bootQa('preview-badphase');
  try {
    const { base } = instance;
    const sessionId = await newSession(base, { mode: 'ASK' });
    const bad = await rpcRaw(base, 'preview.setPhase', { sessionId, phase: 'RUNNING' });
    assert.equal(bad.result.ok, false);
    assert.equal(bad.result.error.code, 'biz.invalid_args', '未知阶段名应报参数不合法，而非迁移非法');
    const phase = await rpc(base, 'preview.get', { sessionId });
    assert.equal(phase.value.preview.phase, 'IDLE', '失败后阶段必须不变');
    assert.equal(PHASES.length, 4);
  } finally {
    await shutdownQa(instance);
  }
});
