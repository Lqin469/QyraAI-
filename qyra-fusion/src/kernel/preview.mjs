/**
 * 预览状态机（`phase` 合法边表）、`mode` 事件、双次确认轮询、合并刷新。
 *
 * 不变量：
 * - 非法迁移**先校验后赋值**，失败时 `phase` 保持原值。
 * - 自迁移 `X→X` 幂等成功且**不发** `preview.phase` 事件。
 * - 一次 debounce 窗口最多 1 个 `preview.refresh`。
 */

import fsp from 'node:fs/promises';
import fsSync from 'node:fs';
import path from 'node:path';
import { fail } from '../core/errors.mjs';

/** 四个阶段。 */
export const PHASES = Object.freeze(['IDLE', 'GENERATING_UI', 'AWAITING_CONFIRM', 'DEVELOPING_BACKEND']);

/** 三种交互模式（事件归属，不是视图开关）。 */
export const PREVIEW_MODES = Object.freeze(['INTERACT', 'PICK', 'DRAW']);

/**
 * 合法迁移边表（7 条）。
 * @type {ReadonlyMap<string, readonly string[]>}
 */
export const LEGAL_EDGES = new Map([
  ['IDLE', ['GENERATING_UI']],
  ['GENERATING_UI', ['AWAITING_CONFIRM', 'IDLE']],
  ['AWAITING_CONFIRM', ['DEVELOPING_BACKEND', 'GENERATING_UI', 'IDLE']],
  ['DEVELOPING_BACKEND', ['IDLE']],
]);

/**
 * 非法迁移清单（5 条，AC6 断言用）。
 */
export const ILLEGAL_TRANSITIONS = Object.freeze([
  ['IDLE', 'AWAITING_CONFIRM'],
  ['IDLE', 'DEVELOPING_BACKEND'],
  ['GENERATING_UI', 'DEVELOPING_BACKEND'],
  ['DEVELOPING_BACKEND', 'GENERATING_UI'],
  ['DEVELOPING_BACKEND', 'AWAITING_CONFIRM'],
]);

/**
 * 双次确认文件监听：连续两次读到同一 `(mtime,size)` 才判定"写稳定"，
 * 再经 debounce 窗口合并成一次刷新。
 */
export class FileWatcher {
  /**
   * @param {{getStat: () => ({mtimeMs: number, sizeBytes: number}|null),
   *   onRefresh: (decision: {path: string, merged: number}) => void,
   *   entry?: string|null, now?: () => number, pollMs?: number,
   *   debounceMs?: number, baseline?: {mtimeMs: number, sizeBytes: number}|null}} options
   */
  constructor(options) {
    this.getStat = options.getStat;
    this.onRefresh = options.onRefresh || (() => {});
    this.entry = options.entry || null;
    this.now = typeof options.now === 'function' ? options.now : Date.now;
    this.pollMs = Math.max(1, Number(options.pollMs) || 250);
    this.debounceMs = Math.max(0, Number(options.debounceMs) || 150);
    const baseline = options.baseline || this.getStat();
    this.baselineKey = baseline ? `${baseline.mtimeMs}:${baseline.sizeBytes}` : '';
    this.lastKey = this.baselineKey;
    this.stable = false;
    /** @type {{at: number, merged: number}|null} */
    this.pending = null;
    /** @type {ReturnType<typeof setInterval>|null} */
    this.timer = null;
  }

  /**
   * 单次采样。返回本 tick 是否产出了刷新。
   * @returns {{changed: boolean, merged: number, path: string|null}}
   */
  tick() {
    const stat = this.getStat();
    if (!stat) return { changed: false, merged: 0, path: this.entry };
    const key = `${stat.mtimeMs}:${stat.sizeBytes}`;
    if (key !== this.lastKey) {
      // 观测到新版本：重置稳定判定；窗口内已有 pending 则合并计数
      this.lastKey = key;
      this.stable = false;
      if (this.pending) this.pending.merged += 1;
      return { changed: false, merged: this.pending ? this.pending.merged : 0, path: this.entry };
    }
    if (!this.stable && key !== this.baselineKey) {
      // 两次连续读到同一版本 ⇒ 写稳定
      this.stable = true;
      if (!this.pending) {
        this.pending = { at: this.now() + this.debounceMs, merged: 1 };
      }
    }
    if (this.pending && this.now() >= this.pending.at) {
      const { merged } = this.pending;
      this.pending = null;
      this.baselineKey = key;
      this.stable = false;
      this.onRefresh({ path: this.entry, merged });
      return { changed: true, merged, path: this.entry };
    }
    return { changed: false, merged: 0, path: this.entry };
  }

  /**
   * 启动轮询。
   * @returns {void}
   */
  start() {
    if (this.timer) return;
    this.timer = setInterval(() => {
      try {
        this.tick();
      } catch {
        /* 文件瞬时不可读：下个 tick 再试 */
      }
    }, this.pollMs);
    if (typeof this.timer.unref === 'function') this.timer.unref();
  }

  /**
   * 停止轮询。
   * @returns {void}
   */
  stop() {
    if (this.timer) clearInterval(this.timer);
    this.timer = null;
    this.pending = null;
  }
}

export class PreviewController {
  /**
   * @param {{bus: import('../core/bus.mjs').EventBus,
   *   sessions: import('../store/repos.mjs').SessionRepo,
   *   workspace: import('./workspace.mjs').WorkspaceService,
   *   audit?: {record: (entry: Record<string, unknown>) => Promise<unknown>}|null,
   *   now?: () => number, pollMs?: number, debounceMs?: number,
   *   unwatch?: boolean}} options
   */
  constructor(options) {
    this.bus = options.bus;
    this.sessions = options.sessions;
    this.workspace = options.workspace;
    this.audit = options.audit || null;
    this.now = typeof options.now === 'function' ? options.now : Date.now;
    this.pollMs = Math.max(1, Number(options.pollMs) || 250);
    this.debounceMs = Math.max(0, Number.isFinite(options.debounceMs) ? options.debounceMs : 150);
    this.unwatchDisabled = Boolean(options.unwatch);
    /** @type {Map<string, FileWatcher>} */
    this.watchers = new Map();
    this.legalEdges = LEGAL_EDGES;
  }

  /**
   * @param {string} sessionId
   * @returns {Record<string, any>}
   */
  get(sessionId) {
    return this.sessions.get(sessionId).preview;
  }

  /**
   * 阶段迁移。非法迁移抛 `policy.invalid_phase_transition` 且不改值。
   * @param {string} sessionId
   * @param {string} to
   * @param {string=} reason
   * @returns {Promise<Record<string, any>>}
   */
  async setPhase(sessionId, to, reason = 'manual') {
    const session = this.sessions.get(sessionId);
    const state = session.preview || {};
    const from = state.phase || 'IDLE';
    if (!PHASES.includes(String(to))) {
      throw fail('biz.invalid_args', `预览阶段不合法：${String(to)}`);
    }
    if (to === from) {
      // 自迁移：幂等成功，不发事件
      return state;
    }
    const allowed = this.legalEdges.get(from) || [];
    if (!allowed.includes(String(to))) {
      throw fail(
        'policy.invalid_phase_transition',
        `预览阶段不可从 ${from} 迁移到 ${String(to)}`,
        { from, to: String(to) },
      );
    }
    const updatedAt = new Date(this.now()).toISOString();
    await this.sessions.patch(sessionId, { preview: { phase: String(to), updatedAt } });
    await this.bus.append(sessionId, {
      type: 'item',
      itemType: 'preview.phase',
      payload: { from, to: String(to), reason },
    });
    if (this.audit) {
      await this.audit.record({
        kind: 'phase', sessionId, decision: null, code: null, meta: { from, to: String(to), reason },
      }).catch(() => {});
    }
    return this.get(sessionId);
  }

  /**
   * 交互模式切换（事件归属变更）。
   * @param {string} sessionId
   * @param {string} mode
   * @returns {Promise<Record<string, any>>}
   */
  async setMode(sessionId, mode) {
    if (!PREVIEW_MODES.includes(String(mode))) {
      throw fail('biz.invalid_mode', `预览模式不合法（应为 INTERACT/PICK/DRAW）：${String(mode)}`);
    }
    const state = this.get(sessionId);
    const from = state.mode || 'INTERACT';
    if (from === String(mode)) return state;
    const updatedAt = new Date(this.now()).toISOString();
    await this.sessions.patch(sessionId, { preview: { mode: String(mode), updatedAt } });
    await this.bus.append(sessionId, {
      type: 'item',
      itemType: 'preview.mode',
      payload: { from, to: String(mode) },
    });
    if (this.audit) {
      await this.audit.record({
        kind: 'mode', sessionId, decision: null, code: null, meta: { from, to: String(mode) },
      }).catch(() => {});
    }
    return this.get(sessionId);
  }

  /**
   * 打开预览入口（相对会话绑定目录）。
   * @param {string} sessionId
   * @param {string} relPath
   * @returns {Promise<Record<string, any>>}
   */
  async open(sessionId, relPath) {
    const session = this.sessions.get(sessionId);
    const boundRel = (session.workspace && session.workspace.boundRel) || '';
    const clean = String(relPath || '').replace(/^[/\\]+/, '');
    const abs = this.workspace.toAbs(clean, boundRel);
    if (!this.workspace.isInside(this.workspace.resolveRoot(), abs)) {
      throw fail('policy.write_out_of_bounds', `路径越界：${clean} 不在工作区内`, { path: clean });
    }
    const stat = await fsp.stat(abs).catch(() => null);
    if (!stat) throw fail('biz.not_found', `预览入口不存在：${clean}`);
    const segments = clean.split('/').filter(Boolean);
    const updatedAt = new Date(this.now()).toISOString();
    await this.sessions.patch(sessionId, {
      preview: {
        entry: clean,
        project: segments.length > 1 ? segments[0] : (segments[0] ? path.basename(segments[0], path.extname(segments[0])) : null),
        baseline: { mtimeMs: Math.round(stat.mtimeMs), sizeBytes: stat.size },
        updatedAt,
      },
    });
    await this.watch(sessionId);
    return this.get(sessionId);
  }

  /**
   * 开始监听当前入口文件。
   * @param {string} sessionId
   * @returns {Promise<void>}
   */
  async watch(sessionId) {
    if (this.unwatchDisabled) return;
    const state = this.get(sessionId);
    if (!state || !state.entry) return;
    this.unwatch(sessionId);
    const session = this.sessions.get(sessionId);
    const boundRel = (session.workspace && session.workspace.boundRel) || '';
    const abs = this.workspace.toAbs(state.entry, boundRel);
    const watcher = new FileWatcher({
      entry: state.entry,
      baseline: state.baseline || null,
      now: this.now,
      pollMs: this.pollMs,
      debounceMs: this.debounceMs,
      getStat: () => {
        const stat = statSyncSafe(abs);
        return stat ? { mtimeMs: Math.round(stat.mtimeMs), sizeBytes: stat.size } : null;
      },
      onRefresh: (decision) => {
        this.refresh(sessionId, { reason: 'watcher', merged: decision.merged }).catch(() => {});
      },
    });
    watcher.start();
    this.watchers.set(sessionId, watcher);
  }

  /**
   * 停止监听。
   * @param {string} sessionId
   * @returns {void}
   */
  unwatch(sessionId) {
    const watcher = this.watchers.get(String(sessionId));
    if (watcher) watcher.stop();
    this.watchers.delete(String(sessionId));
  }

  /**
   * 主动推一次刷新（合并窗口外）。
   * @param {string} sessionId
   * @param {{reason?: 'watcher'|'manual', merged?: number}=} options
   * @returns {Promise<Record<string, any>>} 事件帧
   */
  async refresh(sessionId, options = {}) {
    const state = this.get(sessionId);
    const reason = options.reason || 'manual';
    const merged = Math.max(1, Number(options.merged) || 1);
    const frame = await this.bus.append(sessionId, {
      type: 'item',
      itemType: 'preview.refresh',
      payload: {
        path: state.entry, entry: state.entry, reason, merged,
      },
    });
    await this.sessions.patch(sessionId, {
      preview: { lastRefreshSeq: frame.seq, updatedAt: new Date(this.now()).toISOString() },
    });
    if (this.audit) {
      await this.audit.record({
        kind: 'phase',
        sessionId,
        decision: null,
        code: null,
        meta: { refresh: state.entry, reason, merged, seq: frame.seq },
      }).catch(() => {});
    }
    return frame;
  }

  /**
   * 关闭全部监听（优雅退出）。
   * @returns {void}
   */
  closeAll() {
    for (const sessionId of [...this.watchers.keys()]) this.unwatch(sessionId);
  }
}

/**
 * @param {string} target
 * @returns {import('node:fs').Stats|null}
 */
function statSyncSafe(target) {
  try {
    // 同步 stat：轮询 250ms、只监听单个入口文件，开销 O(1)。
    return fsSync.statSync(target);
  } catch {
    return null;
  }
}
