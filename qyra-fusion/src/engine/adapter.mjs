/**
 * 引擎适配器接口定义、注册表、按名装配。
 *
 * 本期只交付 `MockEngine`（确定性脚本）；真实 DSH 对接只留接口位（PRD 6.1-8）。
 * 契约方向铁律：引擎经适配器**回调**返回工具调用请求，由内核决定执行与审批；
 * 引擎**无权**直接碰文件，也**不得**回写会话真值。
 */

import { fail } from '../core/errors.mjs';

/**
 * @typedef {{
 *   session: Record<string, any>, text: string, mode: string,
 *   emit: (itemType: string, payload: Record<string, unknown>) => Promise<unknown>,
 *   runTool: (request: {toolName: string, args: Record<string, unknown>,
 *     turnId?: string|null}) => Promise<Record<string, any>>,
 *   end: (reason: 'done'|'denied'|'error') => Promise<unknown>,
 *   script?: string
 * }} TurnInput
 */

/**
 * @typedef {{ok: boolean, kind: string, ready: boolean, detail?: string}} ProbeResult
 */

/** 引擎适配器基类（接口占位，所有方法必须由子类覆盖）。 */
export class EngineAdapter {
  /**
   * @param {{kind?: string}=} options
   */
  constructor(options = {}) {
    /** @type {string} */
    this.kind = options.kind || 'unknown';
  }

  /**
   * @param {Record<string, any>|null} host
   * @returns {ProbeResult}
   */
  probe(host) {
    void host;
    return {
      ok: false, kind: this.kind, ready: false, detail: '适配器未实现 probe',
    };
  }

  /**
   * 受理一个回合，**立即返回** turnId（D13：受理即返回，结果走 SSE）。
   * @param {TurnInput} input
   * @returns {string}
   */
  startTurn(input) {
    void input;
    throw fail('biz.engine_unavailable', `引擎 ${this.kind} 未实现 startTurn`);
  }

  /**
   * @param {string} sessionId
   * @param {string} turnId
   * @returns {void}
   */
  cancelTurn(sessionId, turnId) {
    void sessionId;
    void turnId;
  }

  /**
   * @param {string} sessionId
   * @param {string} callId
   * @param {Record<string, unknown>} result
   * @returns {void}
   */
  resolveToolCall(sessionId, callId, result) {
    void sessionId;
    void callId;
    void result;
  }

  /**
   * 恢复回合计数（进程重启后 `turnId` / 引擎侧消息 id 不得与已持久化的重复）。
   * @param {number} count 已存在的最大回合序号
   * @returns {void}
   */
  seedTurns(count) {
    void count;
  }
}

/** @type {Map<string, (options: Record<string, unknown>) => EngineAdapter>} */
const REGISTRY = new Map();

/**
 * 注册引擎工厂。
 * @param {string} kind
 * @param {(options: Record<string, unknown>) => EngineAdapter} factory
 * @returns {(options: Record<string, unknown>) => EngineAdapter}
 */
export function registerEngine(kind, factory) {
  if (typeof factory !== 'function') {
    throw fail('biz.invalid_args', `引擎工厂必须是函数：${String(kind)}`);
  }
  REGISTRY.set(String(kind), factory);
  return factory;
}

/**
 * 按名装配引擎。
 * @param {string=} kind
 * @param {Record<string, unknown>=} options
 * @returns {EngineAdapter}
 */
export function createEngine(kind = 'mock', options = {}) {
  const factory = REGISTRY.get(String(kind));
  if (!factory) {
    throw fail('biz.engine_unavailable', `引擎未注册：${String(kind)}（本期仅支持 mock）`);
  }
  return factory(options);
}

/**
 * 已注册引擎名列表。
 * @returns {string[]}
 */
export function listEngines() {
  return [...REGISTRY.keys()];
}
