/**
 * 模式决策表（纯函数）+ 审批引擎（pending 表、前缀记忆、超时）。
 *
 * 判定顺序恒为 **DENY → PLAN → ASK → AUTO**，且 `AUTO` 模式下含
 * `CONTROL_DEVICE` 的能力**一律降级 ASK**（D15：不因工具自述 `AUTO_APPROVE` 而放行）。
 *
 * `decide()` 必须是纯函数：同输入 → 同输出，不读时钟、不读文件、不写状态。
 */

import path from 'node:path';
import crypto from 'node:crypto';
import { fail } from '../core/errors.mjs';
import { readJson, writeJsonAtomic } from '../store/atomic.mjs';

/** 只读能力集合（READ 类的判定依据）。 */
export const READ_CAPABILITIES = Object.freeze([
  'READ_WORKSPACE',
  'NETWORK_READ',
  'READ_AGENT_CONFIG',
  'READ_DEVICE_SCREEN',
  'USER_INTERACTION',
]);

/** 模式从弱到强（广告顺序，也用于合法性校验）。 */
export const MODE_ORDER = Object.freeze(['DENY', 'PLAN', 'ASK', 'AUTO']);

/** 写入类能力（含任一项且不含 `CONTROL_DEVICE` ⇒ WRITE）。 */
export const WRITE_CAPABILITIES = Object.freeze([
  'WRITE_WORKSPACE',
  'EXECUTE_COMMANDS',
  'NETWORK_WRITE',
  'MODIFY_AGENT_CONFIG',
  'MODIFY_CONTAINER_ENV',
  'MODIFY_SESSION_STATE',
  'MODIFY_TODO_STATE',
  'EXTERNAL_TOOL',
]);

/** 合法 `permissionPolicy` 取值。 */
export const PERMISSION_POLICIES = Object.freeze(['AUTO_APPROVE', 'ASK']);

/**
 * 工具分类：READ / WRITE / DEVICE。
 * @param {string[]} capabilities
 * @returns {'READ'|'WRITE'|'DEVICE'}
 */
export function classify(capabilities) {
  const caps = Array.isArray(capabilities) ? capabilities : [];
  if (caps.includes('CONTROL_DEVICE')) return 'DEVICE';
  const allRead = caps.length > 0 && caps.every((cap) => READ_CAPABILITIES.includes(cap));
  return allRead ? 'READ' : 'WRITE';
}

/**
 * 判定一个工具调用是否放行（纯函数）。
 *
 * @param {'DENY'|'PLAN'|'ASK'|'AUTO'} mode
 * @param {'AUTO_APPROVE'|'ASK'} permissionPolicy
 * @param {string[]} capabilities
 * @returns {{decision: 'ALLOW'|'DENY'|'ASK', code: string|null, cls: 'READ'|'WRITE'|'DEVICE'}}
 */
export function decide(mode, permissionPolicy, capabilities) {
  if (!MODE_ORDER.includes(mode)) {
    throw fail('biz.invalid_mode', `模式不合法（应为 DENY/PLAN/ASK/AUTO）：${String(mode)}`);
  }
  const cls = classify(capabilities);
  switch (mode) {
    case 'DENY':
      return cls === 'READ'
        ? { decision: 'ALLOW', code: null, cls }
        : { decision: 'DENY', code: 'policy.denied_by_mode', cls };
    case 'PLAN':
      return cls === 'READ'
        ? { decision: 'ALLOW', code: null, cls }
        : { decision: 'DENY', code: 'policy.denied_by_plan', cls };
    case 'ASK':
      if (cls === 'READ') return { decision: 'ALLOW', code: null, cls };
      // ASK 模式全量询问：不吃工具自述的 AUTO_APPROVE（WRITE 与 DEVICE 同结论）
      return { decision: 'ASK', code: 'policy.approval_required', cls };
    case 'AUTO':
    default:
      if (cls === 'READ') return { decision: 'ALLOW', code: null, cls };
      if (cls === 'DEVICE') {
        // D15：AUTO 下设备控制强制降级为 ASK
        return { decision: 'ASK', code: 'policy.approval_required', cls };
      }
      return permissionPolicy === 'AUTO_APPROVE'
        ? { decision: 'ALLOW', code: null, cls }
        : { decision: 'ASK', code: 'policy.approval_required', cls };
  }
}

/**
 * 工具对象便捷判定（纯函数，等价于 `decide(tool.mode, ...)`）。
 * @param {'DENY'|'PLAN'|'ASK'|'AUTO'} mode
 * @param {{permissionPolicy: string, capabilities: string[]}} tool
 * @returns {{decision: 'ALLOW'|'DENY'|'ASK', code: string|null, cls: 'READ'|'WRITE'|'DEVICE'}}
 */
export function evaluate(mode, tool) {
  return decide(mode, tool.permissionPolicy, tool.capabilities);
}

/**
 * 生成可记忆前缀（`allow_prefix` 的作用域）。
 * 例：`fs.write` + `{path:'demo/index.html'}` → `fs.write:demo/*`。
 * @param {string} toolName
 * @param {Record<string, unknown>} args
 * @returns {string}
 */
export function buildPatterns(toolName, args) {
  const source = args && typeof args === 'object' ? args : {};
  const candidate = source.path || source.file || source.dir || source.target || source.destination;
  if (typeof candidate !== 'string' || !candidate) return [`${toolName}:*`];
  const clean = candidate.replace(/^[/\\]+/, '').replace(/^\.\//, '');
  const segments = clean.split(/[/\\]+/).filter(Boolean);
  if (segments.length <= 1) return [`${toolName}:${segments[0] || '*'}`, `${toolName}:*`];
  return [`${toolName}:${segments.slice(0, -1).join('/')}/*`];
}

/** 已处理状态（等待、已决、过期）。 */
let PENDING_COUNTER = 0;

/**
 * 审批引擎。`pending` 只存在内存（重启即过期），`args` 原文不进盘/不进事件。
 */
export class ApprovalEngine {
  /**
   * @param {{bus?: import('../core/bus.mjs').EventBus|null,
   *   audit?: {record: (entry: Record<string, unknown>) => Promise<void>}|null,
   *   dataRoot?: string|null, now?: () => number, timeoutMs?: number}} options
   */
  constructor(options = {}) {
    this.bus = options.bus || null;
    this.audit = options.audit || null;
    this.dataRoot = options.dataRoot ? path.resolve(options.dataRoot) : null;
    this.now = typeof options.now === 'function' ? options.now : Date.now;
    this.timeoutMs = Number(options.timeoutMs) || 120000;
    /** @type {Map<string, Record<string, any>>} */
    this.pending = new Map();
    /** @type {Map<string, Set<string>>} */
    this.prefixes = new Map();
    this.timer = null;
  }

  /**
   * 登记一个待审批调用。`args` 只留内存。
   * @param {{sessionId: string, callId: string, toolName: string,
   *   capabilities?: string[], mode?: string, args?: Record<string, unknown>,
   *   turnId?: string|null, title?: string, summary?: string,
   *   argsPreview?: Record<string, unknown>, patterns?: string[]}} input
   * @returns {Promise<Record<string, any>>} 可安全外发的 PendingApproval
   */
  async request(input) {
    PENDING_COUNTER += 1;
    const createdAt = new Date(this.now()).toISOString();
    const expiresAt = new Date(this.now() + this.timeoutMs).toISOString();
    const id = `p_${PENDING_COUNTER}`;
    const pending = {
      id,
      sessionId: input.sessionId,
      callId: input.callId,
      toolName: input.toolName,
      capabilities: Array.isArray(input.capabilities) ? input.capabilities : [],
      mode: input.mode || 'ASK',
      title: input.title || '需要你的许可',
      summary: input.summary || `${input.toolName} 需要你的许可`,
      argsPreview: input.argsPreview || {},
      rememberablePatterns: Array.isArray(input.patterns) ? input.patterns : [`${input.toolName}:*`],
      rememberDisabledReason: null,
      createdAt,
      expiresAt,
      status: 'pending',
      turnId: input.turnId || null,
      args: input.args && typeof input.args === 'object' ? { ...input.args } : {},
    };
    this.pending.set(id, pending);
    return publicPending(pending);
  }

  /**
   * @param {string} pendingId
   * @returns {Record<string, any>|null}
   */
  get(pendingId) {
    return this.pending.get(String(pendingId)) || null;
  }

  /**
   * @param {string} sessionId
   * @returns {Array<Record<string, any>>}
   */
  list(sessionId) {
    return [...this.pending.values()]
      .filter((item) => item.status === 'pending' && item.sessionId === sessionId)
      .map((item) => publicPending(item));
  }

  /**
   * 处理用户决策：`allow_once` / `allow_prefix` / `deny`。
   * @param {string} sessionId
   * @param {string} pendingId
   * @param {'allow_once'|'allow_prefix'|'deny'} decision
   * @returns {Promise<Record<string, any>>} 内部 pending（含 `args`，仅内核使用）
   */
  async respond(sessionId, pendingId, decision) {
    if (!['allow_once', 'allow_prefix', 'deny'].includes(decision)) {
      throw fail('biz.invalid_args', `审批决策不合法：${String(decision)}`);
    }
    const pending = this.pending.get(String(pendingId));
    if (!pending || pending.sessionId !== String(sessionId) || pending.status !== 'pending') {
      throw fail('perm.approval_not_found', `审批请求不存在或已处理：${String(pendingId)}`);
    }
    if (this.now() > Date.parse(pending.expiresAt)) {
      pending.status = 'expired';
      this.pending.delete(String(pendingId));
      throw fail('policy.approval_timeout', undefined, { pendingId: String(pendingId) });
    }
    pending.status = 'resolved';
    pending.decision = decision;
    pending.resolvedAt = new Date(this.now()).toISOString();
    pending.by = 'user';
    this.pending.delete(String(pendingId));
    if (decision === 'allow_prefix' && pending.rememberablePatterns.length) {
      await this.remember(pending.sessionId, pending.rememberablePatterns[0]);
    }
    return pending;
  }

  /**
   * 过期扫描（无副作用地返回已过期的 pending）。
   * @param {number=} now
   * @returns {Promise<Array<Record<string, any>>>}
   */
  async expire(now = this.now()) {
    /** @type {Array<Record<string, any>>} */
    const expired = [];
    for (const [id, pending] of [...this.pending.entries()]) {
      if (pending.status !== 'pending') continue;
      if (now <= Date.parse(pending.expiresAt)) continue;
      pending.status = 'expired';
      pending.decision = 'timeout';
      this.pending.delete(id);
      expired.push(publicPending(pending));
      if (this.bus) {
        // eslint-disable-next-line no-await-in-loop
        await this.bus.append(pending.sessionId, {
          type: 'item',
          itemType: 'approval.resolved',
          payload: { pendingId: pending.id, decision: 'timeout', by: 'timeout' },
          turnId: pending.turnId || undefined,
        }).catch(() => {});
      }
      if (this.audit) {
        // eslint-disable-next-line no-await-in-loop
        await this.audit.record({
          kind: 'approval',
          sessionId: pending.sessionId,
          toolName: pending.toolName,
          decision: 'timeout',
          code: 'policy.approval_timeout',
          pendingId: pending.id,
        }).catch(() => {});
      }
    }
    return expired;
  }

  /**
   * 定时过期扫描（装配层调用；`unref` 保证不阻塞进程退出）。
   * @param {number=} intervalMs
   * @returns {() => void}
   */
  startAutoExpiry(intervalMs = 5000) {
    if (this.timer) clearInterval(this.timer);
    this.timer = setInterval(() => {
      this.expire().catch(() => {});
    }, Math.max(200, intervalMs));
    if (typeof this.timer.unref === 'function') this.timer.unref();
    return () => {
      if (this.timer) clearInterval(this.timer);
      this.timer = null;
    };
  }

  /**
   * 记住前缀。
   * @param {string} sessionId
   * @param {string} prefix
   * @returns {Promise<void>}
   */
  async remember(sessionId, prefix) {
    const bucket = this._bucket(sessionId);
    bucket.add(String(prefix));
    await this._persist(sessionId);
  }

  /**
   * 撤销前缀。
   * @param {string} sessionId
   * @param {string} prefix
   * @returns {Promise<boolean>}
   */
  async revoke(sessionId, prefix) {
    const bucket = this._bucket(sessionId);
    const removed = bucket.delete(String(prefix));
    if (removed) await this._persist(sessionId);
    return removed;
  }

  /**
   * 撤销任意会话下的前缀（`approval.revokePrefix` 无 sessionId）。
   * @param {string} prefix
   * @returns {Promise<boolean>}
   */
  async revokeAny(prefix) {
    let removed = false;
    for (const sessionId of [...this.prefixes.keys()]) {
      // eslint-disable-next-line no-await-in-loop
      if (await this.revoke(sessionId, prefix)) removed = true;
    }
    return removed;
  }

  /**
   * @param {string} sessionId
   * @param {string} pattern
   * @returns {boolean}
   */
  isRemembered(sessionId, pattern) {
    const bucket = this.prefixes.get(String(sessionId));
    if (!bucket) return false;
    if (bucket.has(String(pattern))) return true;
    for (const prefix of bucket) {
      if (prefix.endsWith('*') && String(pattern).startsWith(prefix.slice(0, -1))) return true;
    }
    return false;
  }

  /**
   * @returns {string[]} 去重后的全部前缀
   */
  listPrefixes() {
    /** @type {Set<string>} */
    const out = new Set();
    for (const bucket of this.prefixes.values()) {
      for (const prefix of bucket) out.add(prefix);
    }
    return [...out];
  }

  /**
   * @param {string} sessionId
   * @returns {Set<string>}
   */
  _bucket(sessionId) {
    let bucket = this.prefixes.get(String(sessionId));
    if (!bucket) {
      bucket = new Set();
      this.prefixes.set(String(sessionId), bucket);
    }
    return bucket;
  }

  /**
   * @param {string} sessionId
   * @returns {Promise<void>}
   */
  async _persist(sessionId) {
    if (!this.dataRoot) return;
    const file = path.join(this.dataRoot, 'sessions', String(sessionId), 'approvals.json');
    const bucket = this._bucket(sessionId);
    await writeJsonAtomic(file, { prefixes: [...bucket] });
  }

  /**
   * 启动时载入前缀记忆。
   * @param {string} sessionId
   * @returns {Promise<void>}
   */
  async loadPrefixes(sessionId) {
    if (!this.dataRoot) return;
    const file = path.join(this.dataRoot, 'sessions', String(sessionId), 'approvals.json');
    const raw = await readJson(file, { prefixes: [] });
    const bucket = this._bucket(sessionId);
    for (const prefix of Array.isArray(raw?.prefixes) ? raw.prefixes : []) {
      bucket.add(String(prefix));
    }
  }
}

/**
 * 外发视图：`args` 原文被移除。
 * @param {Record<string, any>} pending
 * @returns {Record<string, any>}
 */
export function publicPending(pending) {
  const {
    id, sessionId, callId, toolName, capabilities, mode, title, summary,
    argsPreview, rememberablePatterns, rememberDisabledReason, createdAt, expiresAt, status,
  } = pending;
  return {
    id,
    sessionId,
    callId,
    toolName,
    capabilities,
    mode,
    title,
    summary,
    argsPreview,
    rememberablePatterns,
    rememberDisabledReason,
    createdAt,
    expiresAt,
    status,
  };
}

/** 混淆无关的常量引用，避免打包器把模块当成空实现。 */
export const APPROVAL_DECISIONS = Object.freeze(['allow_once', 'allow_prefix', 'deny']);

/** 供审计使用的指纹（不泄漏内容）。 */
export function fingerprint(args) {
  return crypto.createHash('sha256').update(JSON.stringify(args || {})).digest('hex').slice(0, 12);
}
