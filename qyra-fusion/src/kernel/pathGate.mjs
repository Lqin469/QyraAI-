/**
 * 路径闸门：9 个路径参数名 + 命令 `cwd` 强制。
 *
 * 铁律（C5 / N2）：
 * - 9 个参数名（`path/file/dir/source/target/root/cwd/workdir/destination`）
 *   只要出现在工具参数里，就必须 `realpath` 后 `isInside(workspaceRoot)`。
 * - **没有豁免**：`EXECUTE_COMMANDS` 不是例外，命令工具同样强制 `cwd`，
 *   并且只接受 `argv[]`（D7：不接受 shell 字符串）。
 * - 越界统一码：`policy.write_out_of_bounds`。
 */

import path from 'node:path';
import { fail } from '../core/errors.mjs';
import { CONTAINER_ROOT } from './workspace.mjs';

/** 9 个受控路径参数名（顺序即文档顺序）。 */
export const PATH_ARG_KEYS = Object.freeze([
  'path', 'file', 'dir', 'source', 'target', 'root', 'cwd', 'workdir', 'destination',
]);

/** 命令工具必须绑定的 `cwd` 键。 */
export const COMMAND_CWD_KEYS = Object.freeze(['cwd', 'workdir']);

/** 命令白名单：只允许这些程序名（`argv[0]`），其余拒绝。 */
export const COMMAND_ALLOWLIST = Object.freeze([
  'ls', 'cat', 'head', 'tail', 'wc', 'grep', 'find', 'echo', 'pwd', 'mkdir',
  'cp', 'mv', 'node', 'npm', 'git', 'python3', 'sed', 'sort', 'uniq', 'diff',
]);

/**
 * 归一化单个路径字符串（不落盘、不判定越界）。
 * @param {string} raw
 * @param {import('./workspace.mjs').WorkspaceService} workspace
 * @param {string=} boundRel
 * @returns {string} 容器路径写法（`/root/workspace/...`）
 */
export function normalizePath(raw, workspace, boundRel = '') {
  const abs = workspace.toAbs(raw, boundRel);
  return workspace.toContainer(abs);
}

/**
 * 校验一个路径值；越界抛 `policy.write_out_of_bounds`。
 * @param {string} key
 * @param {unknown} value
 * @param {import('./workspace.mjs').WorkspaceService} workspace
 * @param {string} boundRel
 * @returns {{key: string, abs: string, container: string}}
 */
function guardOne(key, value, workspace, boundRel) {
  const text = typeof value === 'string' ? value : String(value);
  const abs = workspace.toAbs(text, boundRel);
  if (!workspace.isInside(workspace.resolveRoot(), abs)) {
    throw fail(
      'policy.write_out_of_bounds',
      `路径越界：${text} 不在工作区内`,
      { path: text, key },
    );
  }
  return { key, abs, container: workspace.toContainer(abs) };
}

/**
 * 校验全部 9 个路径参数名。
 * @param {Record<string, unknown>} args
 * @param {string[]} capabilities
 * @param {import('./workspace.mjs').WorkspaceService} workspace
 * @param {string=} boundRel
 * @returns {{ok: true, args: Record<string, unknown>,
 *   abs: Record<string, string>, container: Record<string, string>,
 *   paths: Array<{key: string, abs: string, container: string}>}}
 */
export function guardArgs(args, capabilities, workspace, boundRel = '') {
  const source = args && typeof args === 'object' ? args : {};
  /** @type {Record<string, string>} */
  const abs = {};
  /** @type {Record<string, string>} */
  const container = {};
  /** @type {Array<{key: string, abs: string, container: string}>} */
  const paths = [];
  for (const key of PATH_ARG_KEYS) {
    if (!(key in source)) continue;
    const value = source[key];
    if (value === undefined || value === null || value === '') continue;
    const guarded = guardOne(key, value, workspace, boundRel);
    abs[key] = guarded.abs;
    container[key] = guarded.container;
    paths.push(guarded);
  }
  // `capabilities` 仅用于审计可读性，闸门判定不因能力豁免（C5：无例外）。
  void capabilities;
  return {
    ok: true, args: { ...source }, abs, container, paths,
  };
}

/**
 * 命令闸门：强制 `argv[]` + 强制 `cwd` 在工作区内。
 * @param {Record<string, unknown>} args
 * @param {import('./workspace.mjs').WorkspaceService} workspace
 * @param {string=} boundRel
 * @returns {{argv: string[], cwd: string, containerCwd: string}}
 */
export function guardCommand(args, workspace, boundRel = '') {
  const source = args && typeof args === 'object' ? args : {};
  const argv = source.argv;
  if (!Array.isArray(argv) || argv.length === 0 || argv.some((item) => typeof item !== 'string')) {
    throw fail('biz.invalid_args', 'shell.exec 只接受非空字符串数组 argv[]（不接受 shell 字符串）');
  }
  const program = path.basename(String(argv[0]));
  if (!COMMAND_ALLOWLIST.includes(program)) {
    throw fail('biz.invalid_args', `命令不在白名单内：${program}`);
  }
  const rawCwd = source.cwd !== undefined && source.cwd !== null && source.cwd !== ''
    ? source.cwd
    : (source.workdir !== undefined && source.workdir !== null && source.workdir !== '')
      ? source.workdir
      : '';
  const cwdAbs = rawCwd
    ? workspace.toAbs(String(rawCwd), boundRel)
    : (boundRel ? path.join(workspace.resolveRoot(), boundRel) : workspace.resolveRoot());
  if (!workspace.isInside(workspace.resolveRoot(), cwdAbs)) {
    throw fail(
      'policy.write_out_of_bounds',
      `路径越界：${String(rawCwd)} 不在工作区内`,
      { path: String(rawCwd), key: 'cwd' },
    );
  }
  return {
    argv: argv.map((item) => String(item)),
    cwd: cwdAbs,
    containerCwd: workspace.toContainer(cwdAbs),
  };
}

/**
 * 容器路径前缀（供壳侧展示）。
 */
export { CONTAINER_ROOT };
