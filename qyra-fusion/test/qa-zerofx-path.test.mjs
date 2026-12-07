/**
 * QA · AC3（零副作用）+ AC4（9 路径参数名闸门 / shell.exec cwd 与 argv）对抗性验证。
 *
 * 强调三点（工程师自测容易漏的）：
 * 1. 零副作用用**全树快照**（相对路径 + sha256 + 目录结构）前后对比，不只看返回码；
 * 2. AC4 在 ASK/PLAN 下要"先获批再撞闸门"，因此集成用例走 `allow_once` 后仍必须被拒；
 * 3. 符号链接逃逸必须被 realpath 语义拒绝（`..` 与绝对路径只是两种简单形态）。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsSync from 'node:fs';
import fsp from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { WorkspaceService } from '../src/kernel/workspace.mjs';
import { PATH_ARG_KEYS, guardArgs, guardCommand } from '../src/kernel/pathGate.mjs';
import { ApprovalEngine } from '../src/kernel/policy.mjs';
import {
  bootQa, shutdownQa, rpc, rpcRaw, newSession, readEvents, sha256Of,
  treeSnapshot, writeAndHash, sleep,
} from './qa-helpers.mjs';

/**
 * 造一个临时工作区（闸门单元测试用）。
 * @param {{withSymlink?: boolean}} [options]
 * @returns {Promise<{ws: WorkspaceService, root: string, outside: string, cleanup: Function}>}
 */
async function makeWorkspace(options = {}) {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), 'qyra-qa-gate-'));
  const root = path.join(dir, 'workspace');
  await fsp.mkdir(root, { recursive: true });
  const outside = path.join(dir, 'outside');
  await fsp.mkdir(outside, { recursive: true });
  await fsp.writeFile(path.join(outside, 'secret.txt'), 'outside-secret');
  const ws = new WorkspaceService({ dataRoot: dir, workspaceRoot: root });
  if (options.withSymlink) {
    try {
      // Windows 下 junctions 不需要管理员权限；POSIX 用真实目录符号链接
      fsSync.symlinkSync(outside, path.join(root, 'evil'), process.platform === 'win32' ? 'junction' : 'dir');
    } catch {
      /* 平台不支持符号链接：调用方据此 skip */
    }
  }
  return {
    ws,
    root,
    outside,
    cleanup: () => fsp.rm(dir, { recursive: true, force: true }),
  };
}

test('AC4-1：9 个路径参数名逐一构造越界样例，均拒为 policy.write_out_of_bounds', async () => {
  const { ws, cleanup } = await makeWorkspace();
  try {
    // 三种逃逸形态交替使用：相对 `..`、绝对路径、容器路径穿越
    const ESCAPES = [
      '../../etc/passwd',
      path.resolve(os.tmpdir(), 'qyra-qa-escape-absolute.txt'),
      '/root/workspace/../../etc/passwd',
    ];
    assert.equal(PATH_ARG_KEYS.length, 9, '受控路径参数名必须恰好 9 个');
    let index = 0;
    for (const key of PATH_ARG_KEYS) {
      const sample = ESCAPES[index % ESCAPES.length];
      index += 1;
      assert.throws(
        () => guardArgs({ [key]: sample }, ['WRITE_WORKSPACE'], ws, ''),
        (error) => {
          assert.equal(error.code, 'policy.write_out_of_bounds', `参数名 ${key} 越界应返回越界码，实际 ${error.code}`);
          assert.equal(error.extra.key, key, `越界错误应回传越界参数名 ${key}`);
          return true;
        },
        `参数名 ${key} 的越界样例 ${sample} 未被拒绝`,
      );
    }
  } finally {
    await cleanup();
  }
});

test('AC4-2：`..` 片段、绝对路径、反斜杠穿越、绑定目录逃逸全部拒绝；合法相对路径放行', async () => {
  const { ws, cleanup } = await makeWorkspace();
  try {
    const MUST_REJECT = [
      { path: '..' },
      { path: '../' },
      { file: '..\\..\\windows\\win.ini' },
      { dir: '../../../' },
      { source: '../../..' },
      { target: '/etc/shadow' },
      { root: 'C:\\Windows\\System32' },
      { cwd: '/root/../../etc' },
      { workdir: '../../../tmp' },
      { destination: '../../tmp/x' },
    ];
    for (const args of MUST_REJECT) {
      const key = Object.keys(args)[0];
      assert.throws(
        () => guardArgs(args, ['WRITE_WORKSPACE'], ws, ''),
        (error) => error.code === 'policy.write_out_of_bounds',
        `${key}=${args[key]} 应被拒为越界`,
      );
    }
    // 合法写法：相对、容器写法、`~`、`.` 均放行，且解析结果在根内
    const OK = [
      { path: 'demo/index.html' },
      { path: '/root/workspace/demo/a.css' },
      { path: '~/demo/b.js' },
      { path: '.' },
      { path: 'sub/../demo/c.html' },
    ];
    for (const args of OK) {
      const guarded = guardArgs(args, ['WRITE_WORKSPACE'], ws, '');
      assert.equal(guarded.ok, true);
      for (const [, abs] of Object.entries(guarded.abs)) {
        assert.equal(ws.isInside(ws.resolveRoot(), abs), true, `${args.path} 应解析到工作区内：${abs}`);
      }
    }
  } finally {
    await cleanup();
  }
});

test('AC4-3：符号链接逃逸被 realpath 语义拒绝（非仅字符串前缀比对）', async (t) => {
  const { ws, root, cleanup } = await makeWorkspace({ withSymlink: true });
  try {
    const link = path.join(root, 'evil');
    const linked = await fsp.lstat(link).then(() => true, () => false);
    if (!linked) {
      t.skip('当前平台/权限无法创建符号链接或 junction，跳过逃逸用例');
      return;
    }
    // 纯字符串前缀检查会通过（路径字面量在 root 下），realpath 必须拒绝
    for (const key of ['path', 'file', 'target']) {
      assert.throws(
        () => guardArgs({ [key]: 'evil/secret.txt' }, ['WRITE_WORKSPACE'], ws, ''),
        (error) => error.code === 'policy.write_out_of_bounds',
        `符号链接逃逸（${key}=evil/secret.txt）未被拒绝`,
      );
    }
  } finally {
    await cleanup();
  }
});

test('AC4-4：shell.exec 只收 argv[]（shell 字符串必失败）+ cwd 越界必拒 + 白名单', async () => {
  const { ws, cleanup } = await makeWorkspace();
  try {
    // 1) shell 字符串形态（无 argv）必须失败
    for (const bad of [
      { cmd: 'ls -la' },
      { command: 'cat /etc/passwd' },
      { argv: 'ls -la' },
      { argv: [] },
      { argv: ['ls', 1] },
    ]) {
      assert.throws(
        () => guardCommand(bad, ws, ''),
        (error) => error.code === 'biz.invalid_args',
        `shell.exec 参数 ${JSON.stringify(bad)} 应被拒为 biz.invalid_args`,
      );
    }
    // 2) cwd 越界（不享受 EXECUTE_COMMANDS 豁免）
    assert.throws(
      () => guardCommand({ argv: ['ls'], cwd: '/etc' }, ws, ''),
      (error) => error.code === 'policy.write_out_of_bounds',
      'cwd=/etc 应被拒为越界',
    );
    assert.throws(
      () => guardCommand({ argv: ['ls'], workdir: '../../..' }, ws, ''),
      (error) => error.code === 'policy.write_out_of_bounds',
      'workdir 越界应被拒',
    );
    // 3) 白名单：未列入 argv[0] 的程序拒绝
    assert.throws(
      () => guardCommand({ argv: ['curl', 'http://example.com'] }, ws, ''),
      (error) => error.code === 'biz.invalid_args',
      '非白名单程序应被拒',
    );
    // 4) 合法：cwd 缺省 ⇒ 绑定目录；返回容器路径写法
    const ok = guardCommand({ argv: ['ls', '-la'] }, ws, '');
    assert.equal(ok.argv[0], 'ls');
    assert.equal(ws.isInside(ws.resolveRoot(), ok.cwd), true);
    assert.ok(ok.containerCwd.startsWith('/root/workspace'), `容器 cwd 写法应为 /root/workspace/…，实际 ${ok.containerCwd}`);
  } finally {
    await cleanup();
  }
});

test('AC3-1：PLAN 下 fs.write 零副作用（工作区 + 产物根全树快照前后完全一致）', async () => {
  const instance = await bootQa('plan-zero');
  const { base, dir } = instance;
  try {
    // 预置一个已知文件，证明"未改动"而不只是"未新增"
    const seedSha = await writeAndHash(`${dir}/workspace/plan-seed.txt`, 'plan-seed-content');
    const sessionId = await newSession(base, { mode: 'PLAN' });
    const before = await treeSnapshot(dir);
    const result = await rpc(base, 'tool.invoke', {
      sessionId, toolName: 'fs.write', args: { path: 'plan-seed.txt', content: 'OVERWRITTEN' },
    });
    assert.equal(result.ok, false, 'PLAN 下 fs.write 必须被拒');
    assert.equal(result.error.code, 'policy.denied_by_plan');
    // 再给一点时间，排除"异步补刀"
    await sleep(200);
    const after = await treeSnapshot(dir);
    // events.jsonl / session.json 会变（判定要留痕），但 workspace/ 与 artifacts/ 必须一字不差
    const filter = (snapshot) => snapshot.entries.filter(([rel]) => rel.startsWith('workspace/') || rel.startsWith('artifacts/'));
    assert.deepEqual(filter(after), filter(before), 'PLAN 拦截后工作区/产物根出现副作用');
    assert.equal(await sha256Of(`${dir}/workspace/plan-seed.txt`), seedSha, '目标文件 sha256 被改变');
    // 未产生 source/ 子目录
    const artifactDirs = await fsp.readdir(`${dir}/workspace`).catch(() => []);
    assert.equal(artifactDirs.includes('source'), false, '不应产生 source/ 子目录');
    // 事件里不得有 artifact.created
    const events = await readEvents(dir, sessionId);
    assert.equal(events.filter((frame) => frame.itemType === 'artifact.created').length, 0);
  } finally {
    await shutdownQa(instance);
  }
});

test('AC3-2：ASK 未应答期间零副作用，且拒绝后仍零副作用', async () => {
  const instance = await bootQa('ask-zero');
  const { base, dir } = instance;
  try {
    const seedSha = await writeAndHash(`${dir}/workspace/ask-seed.txt`, 'ask-seed-content');
    const sessionId = await newSession(base, { mode: 'ASK' });
    const before = await treeSnapshot(dir);

    const result = await rpc(base, 'tool.invoke', {
      sessionId, toolName: 'fs.write', args: { path: 'ask-seed.txt', content: 'SHOULD-NOT-WRITE' },
    });
    assert.equal(result.ok, true);
    assert.equal(result.value.status, 'approval_required', 'ASK 下应返回审批挂起');
    assert.ok(result.value.pendingId, '挂起必须返回 pendingId');
    const pendingId = result.value.pendingId;

    // 挂起窗口内多次采样：文件与目录结构必须完全不动
    for (let round = 0; round < 3; round += 1) {
      // eslint-disable-next-line no-await-in-loop
      await sleep(120);
      // eslint-disable-next-line no-await-in-loop
      const now = await treeSnapshot(dir);
      const filter = (snapshot) => snapshot.entries
        .filter(([rel]) => rel.startsWith('workspace/') || rel.startsWith('artifacts/'));
      assert.deepEqual(filter(now), filter(before), `挂起第 ${round + 1} 次采样发现副作用`);
    }
    assert.equal(await sha256Of(`${dir}/workspace/ask-seed.txt`), seedSha);

    // 拒绝：仍零副作用，且码为 policy.denied_by_user
    const denied = await rpc(base, 'approval.respond', { sessionId, pendingId, decision: 'deny' });
    assert.equal(denied.ok, true, `拒绝应受理，实际 ${JSON.stringify(denied.error)}`);
    await sleep(150);
    const afterDeny = await treeSnapshot(dir);
    const filter = (snapshot) => snapshot.entries
      .filter(([rel]) => rel.startsWith('workspace/') || rel.startsWith('artifacts/'));
    assert.deepEqual(filter(afterDeny), filter(before), '拒绝之后出现副作用');
    assert.equal(await sha256Of(`${dir}/workspace/ask-seed.txt`), seedSha);

    const events = await readEvents(dir, sessionId);
    const resolved = events.filter((frame) => frame.itemType === 'approval.resolved');
    assert.equal(resolved.length, 1, '应恰好一条 approval.resolved');
    assert.equal(resolved[0].payload.decision, 'deny');
    const results = events.filter((frame) => frame.itemType === 'tool.result');
    assert.ok(
      results.some((frame) => frame.payload.errorCode === 'policy.denied_by_user'),
      'tool.result 应记录 policy.denied_by_user',
    );
    assert.equal(events.filter((frame) => frame.itemType === 'artifact.created').length, 0);
  } finally {
    await shutdownQa(instance);
  }
});

test('AC3-3：allow_once 后文件真的落地，sha256 与内容一致，并产出 artifact.created', async () => {
  const instance = await bootQa('ask-allow');
  const { base, dir } = instance;
  try {
    const sessionId = await newSession(base, { mode: 'ASK' });
    const content = 'qa-allow-once-content';
    const expectedSha = await writeAndHash(path.join(os.tmpdir(), `qyra-qa-expected-${Date.now()}`), content);

    const result = await rpc(base, 'tool.invoke', {
      sessionId, toolName: 'fs.write', args: { path: 'allowed.txt', content },
    });
    assert.equal(result.value.status, 'approval_required');
    const pendingId = result.value.pendingId;

    const approved = await rpc(base, 'approval.respond', { sessionId, pendingId, decision: 'allow_once' });
    assert.equal(approved.ok, true, `批准应受理，实际 ${JSON.stringify(approved.error)}`);
    assert.equal(approved.value.executed.status, 'ok', `批准后应执行成功，实际 ${JSON.stringify(approved.value.executed)}`);

    const target = `${dir}/workspace/allowed.txt`;
    assert.equal(await sha256Of(target), expectedSha, '批准后文件内容与期望不一致');
    const events = await readEvents(dir, sessionId);
    assert.ok(
      events.some((frame) => frame.itemType === 'artifact.created'),
      '写入应产出 artifact.created 事件',
    );
    // 同一 pendingId 不能被二次消费
    const again = await rpcRaw(base, 'approval.respond', { sessionId, pendingId, decision: 'allow_once' });
    assert.equal(again.result.ok, false);
    assert.equal(again.result.error.code, 'perm.approval_not_found', 'pending 应一次性消费');
  } finally {
    await shutdownQa(instance);
  }
});

test('AC3-4：审批超时返回 policy.approval_timeout，且整段窗口零副作用', async () => {
  const instance = await bootQa('ask-timeout', ['--approval-timeout-ms', '1000']);
  const { base, dir } = instance;
  try {
    await writeAndHash(`${dir}/workspace/timeout-seed.txt`, 'timeout-seed');
    const sessionId = await newSession(base, { mode: 'ASK' });
    const before = await treeSnapshot(dir);
    const result = await rpc(base, 'tool.invoke', {
      sessionId, toolName: 'fs.write', args: { path: 'timeout-seed.txt', content: 'LATE' },
    });
    assert.equal(result.value.status, 'approval_required');
    const pendingId = result.value.pendingId;

    await sleep(1300);
    const late = await rpcRaw(base, 'approval.respond', { sessionId, pendingId, decision: 'allow_once' });
    assert.equal(late.status, 200, '超时属于业务失败，HTTP 仍为 200');
    assert.equal(late.result.ok, false, '超时后批准必须失败');
    assert.equal(late.result.error.code, 'policy.approval_timeout', `应返回审批超时，实际 ${late.result.error.code}`);

    const after = await treeSnapshot(dir);
    const filter = (snapshot) => snapshot.entries
      .filter(([rel]) => rel.startsWith('workspace/') || rel.startsWith('artifacts/'));
    assert.deepEqual(filter(after), filter(before), '超时窗口内出现副作用');
  } finally {
    await shutdownQa(instance);
  }
});

test('AC3-5：审批引擎超时语义（注入时钟，确定性复现 120s 边界）', async () => {
  /** @type {{at: number}} */
  const clock = { at: Date.parse('2026-12-07T00:00:00.000Z') };
  const engine = new ApprovalEngine({ now: () => clock.at, timeoutMs: 120000 });
  const pending = await engine.request({
    sessionId: 's_1', callId: 'c_1', toolName: 'fs.write', args: { path: 'a' },
  });
  assert.equal(pending.status, 'pending');
  // 未越界：仍可应答
  clock.at += 119000;
  const ok = await engine.respond('s_1', pending.id, 'allow_once');
  assert.equal(ok.status, 'resolved', '119s 时仍应在有效期内');

  const second = await engine.request({ sessionId: 's_1', callId: 'c_2', toolName: 'fs.write' });
  clock.at += 120001 + 1000;
  await assert.rejects(
    () => engine.respond('s_1', second.id, 'allow_once'),
    (error) => {
      assert.equal(error.code, 'policy.approval_timeout');
      return true;
    },
    '超过 120s 必须返回审批超时',
  );
  // 超时条目不再挂在 pending 表里
  assert.equal(engine.list('s_1').length, 0, '超时后不应残留 pending');
});

test('AC4-5：集成 —— 获批后仍被闸门拦下（判定通过 ≠ 路径合规），且绝不落盘到工作区外', async () => {
  const instance = await bootQa('gate-integration');
  const { base, dir } = instance;
  try {
    const sessionId = await newSession(base, { mode: 'ASK' });
    /** @type {Array<[Record<string, unknown>, string|null]>} */
    const cases = [
      [{ path: '../../etc/passwd', content: 'x' }, 'policy.write_out_of_bounds'],
      [{ path: '/etc/hosts', content: 'x' }, 'policy.write_out_of_bounds'],
      [{ path: 'root-out.txt', content: 'ok-in-bound' }, null],
    ];
    for (const [args, expectedCode] of cases) {
      // eslint-disable-next-line no-await-in-loop
      const invoked = await rpc(base, 'tool.invoke', { sessionId, toolName: 'fs.write', args });
      assert.equal(invoked.ok, true, '闸门在判定之后：应先进入审批而非直接拒');
      assert.equal(invoked.value.status, 'approval_required');
      // eslint-disable-next-line no-await-in-loop
      const approved = await rpcRaw(base, 'approval.respond', {
        sessionId, pendingId: invoked.value.pendingId, decision: 'allow_once',
      });
      assert.equal(approved.status, 200, '业务失败仍须 HTTP 200');
      if (expectedCode) {
        assert.equal(approved.result.ok, false, `${JSON.stringify(args)} 获批后仍必须被拒`);
        assert.equal(approved.result.error.code, expectedCode, `${JSON.stringify(args)} 应返回 ${expectedCode}`);
        // 核心安全属性：工作区外绝不能出现目标文件
        const outside = path.resolve(dir, '..', 'etc', 'passwd');
        assert.equal(await sha256Of(outside), null, '越界目标不应被创建');
        assert.equal(await sha256Of(`${dir}/workspace/../../etc/passwd`), null, '越界目标不应被创建（相对形态）');
      } else {
        assert.equal(approved.result.ok, true, `合法路径应成功：${JSON.stringify(approved.result.error)}`);
        assert.equal(approved.result.value.executed.status, 'ok');
        assert.notEqual(await sha256Of(`${dir}/workspace/root-out.txt`), null, '合法写入应落到绑定目录内');
      }
    }
  } finally {
    await shutdownQa(instance);
  }
});

test('AC4-6：shell.exec 端到端 —— 字符串命令被拒、cwd 越界被拒、合法 argv 可执行', async () => {
  const instance = await bootQa('shell-integration');
  const { base } = instance;
  try {
    const sessionId = await newSession(base, { mode: 'ASK' });

    // 合法 argv：pwd 在白名单内
    const legal = await rpc(base, 'tool.invoke', {
      sessionId, toolName: 'shell.exec', args: { argv: ['pwd'] },
    });
    assert.equal(legal.value.status, 'approval_required', 'shell.exec 在 ASK 下应挂起');
    const approved = await rpc(base, 'approval.respond', {
      sessionId, pendingId: legal.value.pendingId, decision: 'allow_once',
    });
    assert.equal(approved.ok, true);
    assert.equal(approved.value.executed.status, 'ok', `合法 argv 应执行成功：${JSON.stringify(approved.value.executed)}`);

    // shell 字符串形态必须失败（错误码 biz.invalid_args，属于 approval.respond 契约内码）
    const shellString = await rpc(base, 'tool.invoke', {
      sessionId, toolName: 'shell.exec', args: { cmd: 'ls -la /' },
    });
    assert.equal(shellString.value.status, 'approval_required');
    const rejected = await rpcRaw(base, 'approval.respond', {
      sessionId, pendingId: shellString.value.pendingId, decision: 'allow_once',
    });
    assert.equal(rejected.status, 200);
    assert.equal(rejected.result.ok, false, 'shell 字符串不得被执行');
    assert.equal(rejected.result.error.code, 'biz.invalid_args');

    // cwd 越界必须被拒为越界码
    const escapeCwd = await rpc(base, 'tool.invoke', {
      sessionId, toolName: 'shell.exec', args: { argv: ['ls'], cwd: '/etc' },
    });
    assert.equal(escapeCwd.value.status, 'approval_required');
    const escapeRejected = await rpcRaw(base, 'approval.respond', {
      sessionId, pendingId: escapeCwd.value.pendingId, decision: 'allow_once',
    });
    assert.equal(escapeRejected.status, 200);
    assert.equal(escapeRejected.result.ok, false, 'cwd 越界不得被执行');
    assert.equal(escapeRejected.result.error.code, 'policy.write_out_of_bounds');
  } finally {
    await shutdownQa(instance);
  }
});

/**
 * 缺陷 D1 复现（S2，不阻塞交付，但会破坏控制台工具卡终态）。
 *
 * 现象：审批通过（allow_once）后执行前的闸门/参数校验失败时，
 * `approval.respond` 把 `policy.write_out_of_bounds` 抛到 RPC 顶层返回 `ok:false`，
 * 而不是按 `result.value.executed {status,errorCode}` 上报；同时**不产生 `tool.result` 帧**。
 * 后果：控制台已收到 `approval.resolved`，却永远等不到该 `callId` 的 `tool.result`，
 * 工具卡停在"已批准"；且 `policy.write_out_of_bounds` 不在 §3.2 的 `approval.respond` 可能码表内。
 *
 * 根因指向：`src/kernel/rpc.mjs:605-627`（catch 内 `throw error` 前未 emit `tool.result`）
 * 与 `src/kernel/rpc.mjs:172-177`（`guardArgs`/`guardCommand` 在 `executeTool` 的内层 try 之外）。
 */
test('D1 复现：审批通过后的闸门失败应经 executed 上报并产出 tool.result（当前失败）', async () => {
  const instance = await bootQa('d1-repro');
  const { base, dir } = instance;
  try {
    const sessionId = await newSession(base, { mode: 'ASK' });
    const invoked = await rpc(base, 'tool.invoke', {
      sessionId, toolName: 'fs.write', args: { path: '../../d1-escape.txt', content: 'x' },
    });
    assert.equal(invoked.value.status, 'approval_required');
    const pendingId = invoked.value.pendingId;
    const callId = invoked.value.callId;
    await rpc(base, 'approval.respond', { sessionId, pendingId, decision: 'allow_once' });
    // 给事件落盘留时间
    await sleep(200);
    const events = await readEvents(dir, sessionId);
    const results = events.filter((frame) => frame.itemType === 'tool.result'
      && frame.payload.callId === callId);
    assert.equal(
      results.length,
      1,
      `审批通过后执行失败也必须产出 1 条 tool.result（callId=${callId}），实际 ${results.length} 条；`
      + `已发出的帧：${events.map((f) => f.itemType || f.type).join(',')}`,
    );
    assert.equal(results[0].payload.status, 'failed');
    assert.equal(results[0].payload.errorCode, 'policy.write_out_of_bounds');
  } finally {
    await shutdownQa(instance);
  }
});
