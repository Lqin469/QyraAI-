/**
 * 审计日志：判定/审批/调用/产物/阶段/主机/插件/环境/模式 九类条目，按日 JSONL。
 *
 * 只追加、不原地改；`list()` 跨日读取并按时间升序返回。
 */

import fsp from 'node:fs/promises';
import path from 'node:path';
import { appendJsonl, ensureDir, readJsonl } from '../store/atomic.mjs';
import { fail } from '../core/errors.mjs';

/** `kind` 闭集。 */
export const AUDIT_KINDS = Object.freeze([
  'decision', 'invoke', 'approval', 'artifact', 'phase', 'mode', 'host', 'plugin', 'env',
]);

export class AuditLog {
  /**
   * @param {{dataRoot: string, now?: () => number}} options
   */
  constructor(options) {
    this.dataRoot = path.resolve(options.dataRoot);
    this.dir = path.join(this.dataRoot, 'audit');
    this.now = typeof options.now === 'function' ? options.now : Date.now;
  }

  /**
   * @param {number=} now
   * @returns {string} `YYYY-MM-DD`
   */
  dateKey(now = this.now()) {
    return new Date(now).toISOString().slice(0, 10);
  }

  /**
   * @param {number=} now
   * @returns {string} 当日审计文件绝对路径
   */
  fileFor(now = this.now()) {
    return path.join(this.dir, `${this.dateKey(now)}.jsonl`);
  }

  /**
   * 记录一条审计。`kind` 必须在闭集内。
   * @param {Record<string, any>} entry
   * @returns {Promise<Record<string, any>>}
   */
  async record(entry) {
    if (!entry || typeof entry !== 'object') {
      throw fail('biz.invalid_args', '审计条目必须是对象');
    }
    if (!AUDIT_KINDS.includes(entry.kind)) {
      throw fail('biz.invalid_args', `审计类型不合法：${String(entry.kind)}`);
    }
    const line = {
      ...entry,
      ts: entry.ts || new Date(this.now()).toISOString(),
    };
    await ensureDir(this.dir);
    await appendJsonl(this.fileFor(), line);
    return line;
  }

  /**
   * @param {{sessionId?: string, kind?: string, limit?: number}=} query
   * @returns {Promise<Array<Record<string, any>>>}
   */
  async list(query = {}) {
    let files = [];
    try {
      files = (await fsp.readdir(this.dir)).filter((name) => name.endsWith('.jsonl')).sort();
    } catch {
      return [];
    }
    /** @type {Array<Record<string, any>>} */
    const all = [];
    for (const name of files) {
      // eslint-disable-next-line no-await-in-loop
      const lines = await readJsonl(path.join(this.dir, name));
      for (const line of lines) {
        if (line && typeof line === 'object') all.push(line);
      }
    }
    let filtered = all;
    if (query.sessionId) filtered = filtered.filter((item) => item.sessionId === query.sessionId);
    if (query.kind) filtered = filtered.filter((item) => item.kind === query.kind);
    const limit = Number.isFinite(Number(query.limit)) ? Math.max(0, Number(query.limit)) : 200;
    return limit > 0 ? filtered.slice(-limit) : filtered;
  }

  /**
   * 归档点（本期只报告当前日文件名，不搬动历史）。
   * @param {number=} now
   * @returns {Promise<{active: string, days: number}>}
   */
  async rotate(now = this.now()) {
    let days = 0;
    try {
      days = (await fsp.readdir(this.dir)).filter((name) => name.endsWith('.jsonl')).length;
    } catch {
      days = 1;
    }
    return { active: this.fileFor(now), days };
  }
}
