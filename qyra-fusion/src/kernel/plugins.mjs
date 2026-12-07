/**
 * 插件桥：`contributions`/`views` 声明、`invoke` 分发、视图资源沙盒解析。
 *
 * 规则（§3.5）：
 * - 声明先于调用：未在 `views` 声明的 `viewId` 调 `plugin.invoke` → `biz.unknown_view`。
 * - 能力受限：插件 `capabilities` 必须 ⊆ 14 项能力词表；含写能力 ⇒ `requiresApproval=true`。
 * - 资源隔离：视图资源只从 `dataRoot/plugins/<pluginId>/<viewId>/` 读取，禁止 `..`。
 * - 无网络：视图 CSP 由 `http/server.mjs` 统一加，禁一切远程。
 */

import fsp from 'node:fs/promises';
import path from 'node:path';
import { fail } from '../core/errors.mjs';
import { CAPABILITIES } from './tools.mjs';

/** 视图可用的交互能力之外的写能力（决定 `requiresApproval`）。 */
const APPROVAL_CAPABILITIES = Object.freeze([
  'WRITE_WORKSPACE', 'EXECUTE_COMMANDS', 'NETWORK_WRITE', 'MODIFY_AGENT_CONFIG',
  'MODIFY_CONTAINER_ENV', 'MODIFY_SESSION_STATE', 'MODIFY_TODO_STATE', 'CONTROL_DEVICE',
  'EXTERNAL_TOOL',
]);

/** 贡献点类型闭集。 */
export const CONTRIBUTION_KINDS = Object.freeze(['view', 'panel', 'action', 'settings']);

/**
 * @param {string} pluginId
 * @returns {boolean}
 */
function validPluginId(pluginId) {
  return typeof pluginId === 'string'
    && /^[a-z][a-z0-9_-]{0,31}$/.test(pluginId)
    && !pluginId.includes('..');
}

export class PluginBridge {
  /**
   * @param {{repo: import('../store/repos.mjs').PluginRepo,
   *   bus?: import('../core/bus.mjs').EventBus|null,
   *   dataRoot: string,
   *   audit?: {record: (entry: Record<string, unknown>) => Promise<unknown>}|null}} options
   */
  constructor(options) {
    this.repo = options.repo;
    this.bus = options.bus || null;
    this.sessions = options.sessions || null;
    this.dataRoot = path.resolve(options.dataRoot);
    this.pluginRoot = path.join(this.dataRoot, 'plugins');
    this.audit = options.audit || null;
  }

  /**
   * 插件声明变更扇出到**真实会话**（`pluginId` 不是合法 `sessionId`，
   * 拿它当会话 id 写帧没人能订阅，见 D5）。每个会话各自拿本会话 `seq`。
   * @param {Record<string, unknown>} payload
   * @returns {Promise<void>}
   */
  async _fanout(payload) {
    if (!this.sessions || !this.bus) return;
    for (const lite of this.sessions.list()) {
      // eslint-disable-next-line no-await-in-loop
      await this.bus.append(lite.id, { type: 'item', itemType: 'plugin.view', payload })
        .catch(() => null);
    }
  }

  /**
   * 注册插件声明。重复注册视为覆盖（同一 pluginId 的声明整体替换）。
   * @param {{pluginId: string, contributions?: Array<Record<string, any>>,
   *   views?: Array<Record<string, any>>}} input
   * @returns {Promise<Record<string, any>>}
   */
  async register(input = {}) {
    const pluginId = String(input.pluginId || '');
    if (!validPluginId(pluginId)) {
      throw fail('biz.invalid_plugin', `插件 ID 不合法（应匹配 /^[a-z][a-z0-9_-]{0,31}$/）：${pluginId}`);
    }
    const contributions = Array.isArray(input.contributions) ? input.contributions : [];
    const views = Array.isArray(input.views) ? input.views : [];
    if (contributions.length === 0 && views.length === 0) {
      throw fail('biz.invalid_plugin', `插件 ${pluginId} 未声明任何 contributions/views`);
    }
    /** @type {Array<Record<string, any>>} */
    const normalizedContributions = [];
    for (const contribution of contributions) {
      const kind = String(contribution?.kind || 'view');
      if (!CONTRIBUTION_KINDS.includes(kind)) {
        throw fail('biz.invalid_plugin', `贡献点类型不合法：${kind}`);
      }
      const capabilities = this._checkCapabilities(contribution?.capabilities, pluginId);
      normalizedContributions.push({
        pluginId,
        contributionId: String(contribution?.contributionId || `${pluginId}.${kind}`),
        kind,
        title: String(contribution?.title || pluginId),
        capabilities,
        permissions: Array.isArray(contribution?.permissions) ? contribution.permissions.map(String) : [],
      });
    }
    /** @type {Array<Record<string, any>>} */
    const normalizedViews = [];
    for (const view of views) {
      const viewId = String(view?.viewId || '');
      if (!viewId.startsWith(`${pluginId}.`) || !/^[a-z0-9._-]+$/i.test(viewId)) {
        throw fail('biz.invalid_plugin', `视图 ID 必须以插件 ID 为前缀：${viewId}`);
      }
      const entry = String(view?.entry || 'index.html');
      if (entry.includes('..') || path.isAbsolute(entry)) {
        throw fail('biz.invalid_plugin', `视图入口必须是不含 .. 的相对路径：${entry}`);
      }
      const capabilities = this._checkCapabilities(view?.capabilities, pluginId);
      normalizedViews.push({
        viewId,
        pluginId,
        title: String(view?.title || viewId),
        entry,
        capabilities,
        requiresApproval: capabilities.some((cap) => APPROVAL_CAPABILITIES.includes(cap)),
      });
      // 资源目录按插件声明建（不存在时补空目录，便于壳侧写入）
      // eslint-disable-next-line no-await-in-loop
      await fsp.mkdir(path.join(this.pluginRoot, pluginId, viewId), { recursive: true });
    }
    /** @type {Record<string, any>} */
    const plugin = {
      pluginId,
      contributions: normalizedContributions,
      views: normalizedViews,
      registeredAt: new Date().toISOString(),
    };
    await this.repo.register(plugin);
    await this._fanout({ pluginId, views: normalizedViews.map((view) => view.viewId) });
    if (this.audit) {
      await this.audit.record({
        kind: 'plugin',
        pluginId,
        decision: null,
        code: null,
        meta: { contributions: normalizedContributions.length, views: normalizedViews.length },
      }).catch(() => {});
    }
    return {
      pluginId,
      contributions: normalizedContributions,
      views: normalizedViews,
    };
  }

  /**
   * @param {unknown} capabilities
   * @param {string} pluginId
   * @returns {string[]}
   */
  _checkCapabilities(capabilities, pluginId) {
    const list = Array.isArray(capabilities) ? capabilities.map(String) : [];
    for (const capability of list) {
      if (!CAPABILITIES.includes(capability)) {
        throw fail('biz.invalid_plugin', `插件 ${pluginId} 声明了未知能力：${capability}`);
      }
    }
    return list;
  }

  /**
   * 声明快照。
   * @returns {{contributions: Array<Record<string, any>>, views: Array<Record<string, any>>}}
   */
  list() {
    /** @type {Array<Record<string, any>>} */
    const contributions = [];
    /** @type {Array<Record<string, any>>} */
    const views = [];
    for (const plugin of this.repo.list()) {
      contributions.push(...(plugin.contributions || []));
      views.push(...(plugin.views || []));
    }
    return { contributions, views };
  }

  /**
   * @param {string} pluginId
   * @param {string} viewId
   * @param {string} action
   * @param {Record<string, unknown>=} args
   * @returns {Promise<Record<string, any>>}
   */
  async invoke(pluginId, viewId, action, args = {}) {
    const { plugin, view } = this.repo.find(String(viewId));
    if (plugin.pluginId !== String(pluginId)) {
      throw fail('biz.unknown_view', `视图 ${String(viewId)} 不属于插件 ${String(pluginId)}`);
    }
    if (action === 'render') {
      const file = path.join(this.pluginRoot, plugin.pluginId, view.viewId, view.entry);
      const html = await fsp.readFile(file, 'utf8').catch(() => null);
      return {
        viewId: view.viewId,
        html: html === null
          ? `<section class="qv-empty">视图资源未安装：${view.entry}</section>`
          : html,
        items: [],
        capabilities: view.capabilities,
        requiresApproval: view.requiresApproval,
        args,
      };
    }
    if (action === 'describe') {
      return {
        viewId: view.viewId,
        title: view.title,
        entry: view.entry,
        capabilities: view.capabilities,
        requiresApproval: view.requiresApproval,
      };
    }
    throw fail('biz.invalid_plugin', `不支持的插件动作：${String(action)}`);
  }

  /**
   * 视图资源沙盒解析（越界直接 `biz.unknown_view`，不暴露真实根）。
   * @param {string} pluginId
   * @param {string} viewId
   * @param {string=} rel
   * @returns {Promise<string>} 可读文件的绝对路径
   */
  async resolveAsset(pluginId, viewId, rel = '') {
    const base = path.join(this.pluginRoot, String(pluginId), String(viewId));
    const clean = String(rel || '').replace(/^[/\\]+/, '');
    if (clean.includes('..')) {
      throw fail('biz.unknown_view', '视图资源路径非法');
    }
    const abs = path.resolve(base, clean);
    const relative = path.relative(base, abs);
    if (relative.startsWith('..') || path.isAbsolute(relative)) {
      throw fail('biz.unknown_view', '视图资源路径越界');
    }
    const stat = await fsp.stat(abs).catch(() => null);
    if (!stat) throw fail('biz.not_found', `视图资源不存在：${clean || viewId}`);
    if (stat.isDirectory()) {
      const index = path.join(abs, 'index.html');
      const indexStat = await fsp.stat(index).catch(() => null);
      if (!indexStat) throw fail('biz.not_found', '视图目录缺少 index.html');
      return index;
    }
    return abs;
  }
}
