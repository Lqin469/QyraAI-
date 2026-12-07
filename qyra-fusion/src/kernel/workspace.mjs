/**
 * 工作区服务：根、会话绑定目录、容器路径↔宿主路径、越界判定（含符号链接）、会话排他锁。
 *
 * 路径归一化口径：
 * - `/root/workspace/<rel>` 是容器内写法，等价于工作区根下的 `<rel>`。
 * - `~` / `~/…` 视为工作区根。
 * - 相对路径相对「会话绑定目录」解析。
 * - 其余绝对路径原样保留（随后必然被 `isInside` 拒绝）。
 */

import fsp from 'node:fs/promises';
import fsSync from 'node:fs';
import path from 'node:path';
import { fail } from '../core/errors.mjs';

/** 容器内工作区前缀（虚构路径，不对应任何真实 Android 目录）。 */
export const CONTAINER_ROOT = '/root/workspace';

/**
 * 取 `target` 的 realpath（不存在时返回原绝对路径的解析值）。
 * @param {string} target
 * @returns {string}
 */
function realpathOrSelf(target) {
  try {
    return fsSync.realpathSync.native(target);
  } catch {
    return path.resolve(target);
  }
}

/**
 * 取 `target` 的 realpath；`target` 不存在时，取「最近存在祖先的 realpath + 剩余部分」。
 * 这样「不存在的越界目标」也能被正确判定。
 * @param {string} target
 * @returns {string}
 */
function realpathOfNearest(target) {
  const abs = path.resolve(target);
  let current = abs;
  /** @type {string[]} */
  const rest = [];
  for (let depth = 0; depth < 64; depth += 1) {
    try {
      const resolved = fsSync.realpathSync.native(current);
      return rest.length ? path.join(resolved, ...rest.reverse()) : resolved;
    } catch {
      const parent = path.dirname(current);
      if (parent === current) return abs;
      rest.push(path.basename(current));
      current = parent;
    }
  }
  return abs;
}

export class WorkspaceService {
  /**
   * @param {{dataRoot: string, workspaceRoot?: string|null, now?: () => number}} options
   */
  constructor(options) {
    this.dataRoot = path.resolve(options.dataRoot);
    this.root = path.resolve(options.workspaceRoot || path.join(this.dataRoot, 'workspace'));
    /** @type {Map<string, string>} */
    this.bindings = new Map();
    /** @type {Map<string, Promise<unknown>>} */
    this.locks = new Map();
  }

  /**
   * 工作区根（绝对路径）。
   * @returns {string}
   */
  resolveRoot() {
    return this.root;
  }

  /**
   * 绑定会话目录并返回绝对路径。
   * @param {string} sessionId
   * @param {string=} rel
   * @returns {Promise<string>}
   */
  async bind(sessionId, rel = '') {
    const clean = String(rel || '').replace(/^[/\\]+/, '');
    const abs = path.resolve(this.root, clean);
    if (!this.isInside(this.root, abs)) {
      throw fail('policy.write_out_of_bounds', `路径越界：${clean} 不在工作区内`);
    }
    await fsp.mkdir(abs, { recursive: true });
    this.bindings.set(String(sessionId), clean);
    return abs;
  }

  /**
   * 会话绑定目录（绝对路径）。
   * @param {string} sessionId
   * @returns {string}
   */
  boundDir(sessionId) {
    const rel = this.bindings.get(String(sessionId)) || '';
    return rel ? path.join(this.root, rel) : this.root;
  }

  /**
   * 绑定相对路径。
   * @param {string} sessionId
   * @returns {string}
   */
  boundRel(sessionId) {
    return this.bindings.get(String(sessionId)) || '';
  }

  /**
   * 归一化 + 转绝对路径。
   * @param {string} raw
   * @param {string=} boundRel
   * @returns {string}
   */
  toAbs(raw, boundRel = '') {
    const base = boundRel ? path.join(this.root, boundRel) : this.root;
    const text = String(raw == null ? '' : raw).trim();
    if (!text || text === '.' || text === './') return base;
    if (text === '~' || text.startsWith('~/') || text.startsWith('~\\')) {
      return path.resolve(this.root, text.slice(1).replace(/^[/\\]+/, ''));
    }
    if (text === CONTAINER_ROOT) return this.root;
    if (text.startsWith(`${CONTAINER_ROOT}/`)) {
      return path.resolve(this.root, text.slice(CONTAINER_ROOT.length + 1));
    }
    if (path.isAbsolute(text)) return path.resolve(text);
    return path.resolve(base, text);
  }

  /**
   * 绝对路径 → 容器路径。
   * @param {string} abs
   * @returns {string}
   */
  toContainer(abs) {
    const rel = path.relative(this.root, path.resolve(abs)).split(path.sep).join('/');
    if (!rel) return CONTAINER_ROOT;
    return `${CONTAINER_ROOT}/${rel}`;
  }

  /**
   * 越界判定（`realpath` 语义，符号链接逃逸同样被拒）。
   * @param {string} root
   * @param {string} target
   * @returns {boolean}
   */
  isInside(root, target) {
    const realRoot = realpathOrSelf(root);
    const realTarget = realpathOfNearest(target);
    const rel = path.relative(realRoot, realTarget);
    if (rel === '') return true;
    if (rel.startsWith('..')) return false;
    return !path.isAbsolute(rel);
  }

  /**
   * 会话级排他锁（单进程内的异步互斥）。
   * @param {string} sessionId
   * @returns {Promise<() => void>} 等待获得锁后返回释放函数
   */
  lock(sessionId) {
    const key = String(sessionId);
    const previous = this.locks.get(key) || Promise.resolve();
    /** @type {() => void} */
    let release = () => {};
    const gate = new Promise((resolve) => {
      release = () => resolve(undefined);
    });
    const tail = previous.then(() => gate);
    this.locks.set(key, tail);
    return previous.then(() => () => {
      release();
      if (this.locks.get(key) === tail) this.locks.delete(key);
    });
  }
}
