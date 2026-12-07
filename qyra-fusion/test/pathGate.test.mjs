/**
 * 路径闸门（AC4）：9 个参数名各 1 条越界样例 + 命令 cwd 越界 + 合法路径放行。
 * 越界码恒为 `policy.write_out_of_bounds`，`EXECUTE_COMMANDS` 无豁免。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { WorkspaceService } from '../src/kernel/workspace.mjs';
import {
  PATH_ARG_KEYS, guardArgs, guardCommand, normalizePath,
} from '../src/kernel/pathGate.mjs';

/**
 * @returns {Promise<{ws: WorkspaceService, root: string, outside: string}>}
 */
async function makeWorkspace() {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), 'qyra-gate-'));
  const root = path.join(dir, 'workspace');
  const outside = path.join(dir, 'outside');
  await fsp.mkdir(root, { recursive: true });
  await fsp.mkdir(outside, { recursive: true });
  const ws = new WorkspaceService({ dataRoot: dir, workspaceRoot: root });
  await ws.bind('s_1', '');
  return { ws, root, outside };
}

test('9 个路径参数名全部被闸门拦截（交替相对/绝对越界）', async () => {
  const { ws, root } = await makeWorkspace();
  assert.deepEqual([...PATH_ARG_KEYS], [
    'path', 'file', 'dir', 'source', 'target', 'root', 'cwd', 'workdir', 'destination',
  ]);
  let index = 0;
  for (const key of PATH_ARG_KEYS) {
    const sample = index % 2 === 0 ? '../../etc/passwd' : path.join(root, '..', 'outside', 'x.txt');
    index += 1;
    assert.throws(
      () => guardArgs({ [key]: sample }, ['WRITE_WORKSPACE'], ws, ''),
      (error) => {
        assert.equal(error.code, 'policy.write_out_of_bounds', `${key} 的越界码`);
        assert.ok(error.message.includes('不在工作区内'));
        return true;
      },
      `${key} 应被拦截`,
    );
  }
});

test('shell.exec 的 cwd 越界同样 → policy.write_out_of_bounds', async () => {
  const { ws } = await makeWorkspace();
  assert.throws(
    () => guardCommand({ argv: ['ls'], cwd: '/etc' }, ws, ''),
    (error) => error.code === 'policy.write_out_of_bounds',
  );
  assert.throws(
    () => guardCommand({ argv: ['ls'], cwd: '../../..' }, ws, ''),
    (error) => error.code === 'policy.write_out_of_bounds',
  );
});

test('shell.exec 只接受 argv[]（不接受 shell 字符串）', async () => {
  const { ws } = await makeWorkspace();
  assert.throws(
    () => guardCommand({ command: 'ls -la; rm -rf /' }, ws, ''),
    (error) => error.code === 'biz.invalid_args',
  );
  assert.throws(
    () => guardCommand({ argv: 'ls -la' }, ws, ''),
    (error) => error.code === 'biz.invalid_args',
  );
  assert.throws(
    () => guardCommand({ argv: ['curl', 'http://evil'] }, ws, ''),
    (error) => error.code === 'biz.invalid_args',
  );
});

test('合法相对路径放行，且落点在工作区内', async () => {
  const { ws, root } = await makeWorkspace();
  const guarded = guardArgs({ path: 'demo/index.html' }, ['WRITE_WORKSPACE'], ws, '');
  assert.equal(guarded.ok, true);
  assert.equal(guarded.abs.path, path.join(root, 'demo', 'index.html'));
  assert.equal(guarded.container.path, '/root/workspace/demo/index.html');
  assert.equal(ws.isInside(ws.resolveRoot(), guarded.abs.path), true);
});

test('容器路径 /root/workspace 前缀被归一化到工作区根', async () => {
  const { ws } = await makeWorkspace();
  const guarded = guardArgs({ path: '/root/workspace/demo/a.txt' }, ['WRITE_WORKSPACE'], ws, '');
  assert.equal(guarded.container.path, '/root/workspace/demo/a.txt');
  assert.equal(normalizePath('~/demo/a.txt', ws), '/root/workspace/demo/a.txt');
  const command = guardCommand({ argv: ['pwd'], cwd: '/root/workspace/demo' }, ws, '');
  assert.equal(command.containerCwd, '/root/workspace/demo');
});

test('符号链接逃逸被 realpath 判定拒绝', async (t) => {
  const { ws, root, outside } = await makeWorkspace();
  const link = path.join(root, 'sneaky');
  try {
    await fsp.symlink(outside, link, 'dir');
  } catch {
    try {
      // Windows 无管理员权限时用 junction（目录联接，同属重解析点）
      await fsp.symlink(outside, link, 'junction');
    } catch {
      t.skip('当前环境不支持创建符号链接/联接');
      return;
    }
  }
  assert.equal(ws.isInside(root, path.join(link, 'x')), false);
  assert.throws(
    () => guardArgs({ path: 'sneaky/x.txt' }, ['WRITE_WORKSPACE'], ws, ''),
    (error) => error.code === 'policy.write_out_of_bounds',
  );
});

test('空值与缺省键不触发闸门；全组合只校验出现的键', async () => {
  const { ws } = await makeWorkspace();
  const guarded = guardArgs({ path: '', file: undefined }, ['READ_WORKSPACE'], ws, '');
  assert.equal(guarded.paths.length, 0);
  const mixed = guardArgs({
    path: 'demo/a.txt', dir: 'demo', target: 'demo/b.txt',
  }, ['WRITE_WORKSPACE'], ws, '');
  assert.equal(mixed.paths.length, 3);
});
