/**
 * 主机记录、authority 派生 ID、连接状态机、`degraded` 写禁、探测。
 *
 * 口径（D10）：`id = "h_" + sha256(authority).hex.slice(0,12)`；`local` 固定 `h_local`。
 * `baseUrl` 变更会改变派生 ID，因此对同一 ID 换地址必须报 `biz.host_id_immutable`。
 * `token` 只落 `hosts.json`，永不出现在 capabilities / SSE / 审计中。
 */

import crypto from 'node:crypto';
import { fail } from '../core/errors.mjs';

/** 连接状态机。 */
export const TRANSITIONS = Object.freeze({
  disconnected: ['connecting'],
  connecting: ['ready', 'degraded', 'disconnected'],
  ready: ['degraded', 'disconnected'],
  degraded: ['ready', 'connecting', 'disconnected'],
});

/** 全部状态。 */
export const HOST_STATES = Object.freeze(['disconnected', 'connecting', 'ready', 'degraded']);

/**
 * @param {string} baseUrl
 * @returns {string} `host:port`
 */
export function authorityOf(baseUrl) {
  try {
    const url = new URL(String(baseUrl));
    return `${url.hostname}:${url.port || (url.protocol === 'https:' ? '443' : '80')}`;
  } catch {
    return String(baseUrl || '').replace(/^https?:\/\//, '').replace(/\/.*$/, '');
  }
}

/**
 * 由 authority 派生稳定主机 ID。
 * @param {string} baseUrl
 * @param {string=} kind
 * @returns {string}
 */
export function deriveHostId(baseUrl, kind = 'remote') {
  if (kind === 'local') return 'h_local';
  const authority = authorityOf(baseUrl);
  if (!authority) throw fail('biz.invalid_args', '主机地址不合法');
  return `h_${crypto.createHash('sha256').update(authority).digest('hex').slice(0, 12)}`;
}

/**
 * 只在 `ready` 状态允许写入类操作。
 * @param {Record<string, any>} host
 * @returns {void}
 */
export function assertWritable(host) {
  if (!host) throw fail('biz.unknown_host', '主机未注册');
  if (host.state !== 'ready') {
    throw fail(
      'biz.degraded_write_forbidden',
      `主机 ${host.label || host.id} 当前状态 ${host.state}，禁止写入类操作`,
      { hostId: host.id, state: host.state },
    );
  }
}

export class HostService {
  /**
   * @param {{repo: import('../store/repos.mjs').HostRepo,
   *   bus: import('../core/bus.mjs').EventBus,
   *   sessions?: {list: () => Array<{id: string}>}|null,
   *   audit?: {record: (entry: Record<string, unknown>) => Promise<unknown>}|null,
   *   now?: () => number, probeTimeoutMs?: number,
   *   fetchImpl?: typeof fetch}} options
   */
  constructor(options) {
    this.repo = options.repo;
    this.bus = options.bus;
    this.sessions = options.sessions || null;
    this.audit = options.audit || null;
    this.now = typeof options.now === 'function' ? options.now : Date.now;
    this.probeTimeoutMs = Number(options.probeTimeoutMs) || 1500;
    this.fetchImpl = options.fetchImpl || globalThis.fetch;
  }

  /**
   * 全局状态帧只能扇出到**真实会话**：`/v1/events` 只接受真实 `sessionId`，
   * 用 `host.id` 当会话 id 写帧等于投递到无人可订阅的伪会话（D5 旧行为）。
   * 每个会话各自分配自己的 `seq`；没有会话就丢弃该通知。
   * @param {string} itemType
   * @param {Record<string, unknown>} payload
   * @returns {Promise<void>}
   */
  async _fanout(itemType, payload) {
    if (!this.sessions || !this.bus) return;
    for (const lite of this.sessions.list()) {
      // eslint-disable-next-line no-await-in-loop
      await this.bus.append(lite.id, { type: 'item', itemType, payload }).catch(() => null);
    }
  }

  /**
   * @param {string} baseUrl
   * @param {string=} kind
   * @returns {string}
   */
  deriveHostId(baseUrl, kind) {
    return deriveHostId(baseUrl, kind);
  }

  /**
   * 注册或更新主机。
   * @param {{label: string, baseUrl?: string, token?: string, kind?: string, id?: string,
   *   capabilities?: Record<string, unknown>, state?: string}} input
   * @returns {Promise<Record<string, any>>}
   */
  async upsert(input = {}) {
    const kind = input.kind || (input.baseUrl ? 'remote' : 'local');
    if (!['local', 'remote'].includes(kind)) {
      throw fail('biz.invalid_args', `主机类型不合法：${String(kind)}`);
    }
    const label = typeof input.label === 'string' && input.label.trim()
      ? input.label.trim().slice(0, 60)
      : (kind === 'local' ? '本机' : '远程主机');
    const baseUrl = typeof input.baseUrl === 'string' ? input.baseUrl.trim() : '';
    if (kind === 'remote' && !baseUrl) {
      throw fail('biz.invalid_args', '远程主机必须提供 baseUrl');
    }
    const id = kind === 'local' ? 'h_local' : deriveHostId(baseUrl, kind);
    if (input.id && String(input.id) !== id) {
      throw fail(
        'biz.host_id_immutable',
        `主机标识由地址派生，不可修改（期望 ${id}，收到 ${String(input.id)}）`,
        { expected: id, received: String(input.id) },
      );
    }
    const existing = this.repo.list().find((host) => host.id === id) || null;
    if (existing && id === 'h_local') {
      // 本机是内置主机：重复 upsert 必须幂等，绝不能按键改掉它的标签/类型
      // （否则一次"连远程"的误调用就能把顶栏的"本机"变成"远程·不可达"）。
      return publicHost(existing);
    }
    const token = typeof input.token === 'string' && input.token ? input.token : null;
    /** @type {Record<string, any>} */
    const host = {
      id,
      label,
      kind,
      baseUrl: baseUrl || (existing ? existing.baseUrl : null),
      authority: kind === 'local' ? '127.0.0.1' : authorityOf(baseUrl),
      tokenPresent: Boolean(token) || Boolean(existing && existing.tokenPresent),
      state: existing ? existing.state : (kind === 'local' ? 'ready' : 'disconnected'),
      lastProbeAt: existing ? existing.lastProbeAt : null,
      capabilities: {
        storageRoot: null,
        deviceControl: false,
        envFacts: false,
        ...(existing && existing.capabilities ? existing.capabilities : {}),
        ...(input.capabilities || {}),
      },
    };
    if (token) host.token = token;
    else if (existing && existing.token) host.token = existing.token;
    await this.repo.upsert(host);
    if (this.audit) {
      await this.audit.record({
        kind: 'host', hostId: id, decision: null, code: null, meta: { action: 'upsert', state: host.state },
      }).catch(() => {});
    }
    return publicHost(host);
  }

  /**
   * @param {string} hostId
   * @returns {Record<string, any>}
   */
  get(hostId) {
    return this.repo.get(hostId);
  }

  /**
   * @returns {Array<Record<string, any>>}
   */
  list() {
    return this.repo.list().map(publicHost);
  }

  /**
   * 选择主机并探测（失败降级而不抛，便于控制台显示橙色）。
   * @param {string} hostId
   * @returns {Promise<{host: Record<string, any>, state: string}>}
   */
  async select(hostId) {
    const host = this.repo.get(hostId);
    if (host.kind === 'local') {
      const updated = await this._transition(host.id, 'ready', 'local-always-ready');
      return { host: publicHost(updated), state: updated.state };
    }
    const probed = await this.probe(host.id);
    return { host: publicHost(probed), state: probed.state };
  }

  /**
   * 探测主机可达性。
   * @param {string} hostId
   * @returns {Promise<Record<string, any>>}
   */
  async probe(hostId) {
    const host = this.repo.get(hostId);
    if (host.kind === 'local' || !host.baseUrl) {
      return this._transition(host.id, 'ready', 'no-probe-needed');
    }
    // 状态机要求 disconnected → connecting → ready/degraded，不能跳级
    if (host.state === 'disconnected') {
      await this._transition(host.id, 'connecting', 'probe-start');
    }
    const ok = await this._ping(host.baseUrl, host.token || null);
    const next = ok ? 'ready' : 'degraded';
    return this._transition(host.id, next, ok ? 'probe-ok' : 'probe-failed');
  }

  /**
   * @param {string} baseUrl
   * @param {string|null} token
   * @returns {Promise<boolean>}
   */
  async _ping(baseUrl, token) {
    if (typeof this.fetchImpl !== 'function') return false;
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), this.probeTimeoutMs);
    if (typeof timer.unref === 'function') timer.unref();
    try {
      const response = await this.fetchImpl(`${String(baseUrl).replace(/\/$/, '')}/v1/health`, {
        method: 'GET',
        signal: controller.signal,
        headers: token ? { authorization: `Bearer ${token}` } : {},
      });
      return response.ok;
    } catch {
      return false;
    } finally {
      clearTimeout(timer);
    }
  }

  /**
   * 状态迁移（非法迁移抛 `biz.invalid_args`）。
   * @param {string} hostId
   * @param {string} to
   * @param {string=} detail
   * @returns {Promise<Record<string, any>>}
   */
  async transition(hostId, to, detail = 'manual') {
    return this._transition(hostId, to, detail);
  }

  /**
   * @param {string} hostId
   * @param {string} to
   * @param {string} detail
   * @returns {Promise<Record<string, any>>}
   */
  async _transition(hostId, to, detail) {
    const host = this.repo.get(hostId);
    if (!HOST_STATES.includes(to)) {
      throw fail('biz.invalid_args', `主机状态不合法：${String(to)}`);
    }
    const from = host.state || 'disconnected';
    if (from === to) {
      const touched = { ...host, lastProbeAt: new Date(this.now()).toISOString() };
      await this.repo.upsert(touched);
      return touched;
    }
    const allowed = TRANSITIONS[from] || [];
    if (!allowed.includes(to)) {
      throw fail('biz.invalid_args', `主机状态不可从 ${from} 迁移到 ${to}`);
    }
    const next = { ...host, state: to, lastProbeAt: new Date(this.now()).toISOString() };
    await this.repo.upsert(next);
    await this._fanout('host.state', {
      hostId: host.id, from, to, detail,
    });
    if (this.audit) {
      await this.audit.record({
        kind: 'host',
        hostId: host.id,
        decision: null,
        code: null,
        meta: { from, to, detail },
      }).catch(() => {});
    }
    return next;
  }

  /**
   * 写类操作的降级闸门。
   * @param {string} hostId
   * @returns {void}
   */
  assertWritable(hostId) {
    assertWritable(this.repo.get(hostId));
  }
}

/**
 * 外发视图（去掉 `token`）。
 * @param {Record<string, any>} host
 * @returns {Record<string, any>}
 */
export function publicHost(host) {
  const {
    id, label, kind, baseUrl, authority, tokenPresent, state, lastProbeAt, capabilities,
  } = host;
  return {
    id,
    label,
    kind,
    baseUrl: baseUrl || null,
    authority,
    tokenPresent: Boolean(tokenPresent),
    state,
    lastProbeAt: lastProbeAt || null,
    capabilities: capabilities || { storageRoot: null, deviceControl: false, envFacts: false },
  };
}
