/**
 * `POST /v1/rpc` 分发：请求包校验、`rpcId` 原样回传、方法表、未知方法 `biz.unknown_method`。
 *
 * 传输层规则（§3.2）：
 * - 业务失败（含未知方法）→ HTTP 200 + `result.ok:false`；
 * - 请求包畸形 → 抛 `transport.bad_request`（由 server 映射 400）。
 *
 * 工具调用次序铁律（§5.1 关键次序）：
 * 策略判定 → 审计 → 挂起/放行 → 路径闸门 → 执行 → 产物事件 → 预览事件 → end。
 * 策略判定**永不**在路径闸门之后。
 */

import {
  AppError, fail, toRpcError, describe,
} from '../core/errors.mjs';
import {
  MODE_ORDER, buildPatterns, classify, decide, publicPending,
} from './policy.mjs';
import { guardArgs, guardCommand } from './pathGate.mjs';
import { CAPABILITIES } from './tools.mjs';
import { LEGAL_EDGES, PHASES, PREVIEW_MODES } from './preview.mjs';
import { HOST_STATES, TRANSITIONS, publicHost } from './hosts.mjs';
import { CONTRIBUTION_KINDS } from './plugins.mjs';
import { AUDIT_KINDS } from './audit.mjs';
import { PROJECT_NAME_RULES } from './artifacts.mjs';

/** 契约版本（`envelope.contract`）。 */
export const CONTRACT_VERSION = 'qyra-contract/1';

/** 内核版本（`envelope.kernel`）。 */
export const KERNEL_VERSION = 'qyra-fusion/0.1.0';

/** 13 种 item 类型（闭集）。 */
export const ITEM_TYPES = Object.freeze([
  'message.created', 'message.delta', 'message.completed',
  'tool.call', 'tool.result', 'approval.requested', 'approval.resolved',
  'artifact.created', 'preview.phase', 'preview.mode', 'preview.refresh',
  'host.state', 'plugin.view',
]);

/** 5 种帧。 */
export const FRAME_TYPES = Object.freeze(['open', 'item', 'end', 'cancel', 'error']);

/**
 * @param {number} now
 * @returns {string}
 */
function iso(now) {
  return new Date(now).toISOString();
}

/**
 * @param {Record<string, unknown>} args
 * @param {string} key
 * @param {{required?: boolean, label?: string}=} options
 * @returns {string|null}
 */
function argString(args, key, options = {}) {
  const required = options.required !== false;
  const value = args[key];
  if (value === undefined || value === null || value === '') {
    if (required) throw fail('biz.invalid_args', `缺少参数：${options.label || key}`);
    return null;
  }
  if (typeof value !== 'string') {
    throw fail('biz.invalid_args', `参数 ${key} 必须是字符串`);
  }
  return value;
}

/**
 * @param {Record<string, unknown>} args
 * @param {string} key
 * @returns {Record<string, unknown>}
 */
function argObject(args, key) {
  const value = args[key];
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    throw fail('biz.invalid_args', `参数 ${key} 必须是对象`);
  }
  return /** @type {Record<string, unknown>} */ (value);
}

/**
 * @param {string} mode
 * @returns {string}
 */
function assertMode(mode) {
  if (!MODE_ORDER.includes(String(mode))) {
    throw fail('biz.invalid_mode', `模式不合法（应为 DENY/PLAN/ASK/AUTO）：${String(mode)}`);
  }
  return String(mode);
}

/**
 * 参数预览（脱敏）：最多 6 个键，字符串截断 200 字符。原文不进事件/审计。
 * @param {Record<string, unknown>} args
 * @returns {Record<string, unknown>}
 */
function previewArgs(args) {
  /** @type {Record<string, unknown>} */
  const out = {};
  let count = 0;
  if (!args || typeof args !== 'object') return out;
  for (const [key, value] of Object.entries(args)) {
    if (count >= 6) break;
    if (key === 'content' || key === 'text' || key === 'contentBase64') {
      const text = String(value == null ? '' : value);
      out[key] = text.length > 200 ? `${text.slice(0, 200)}…` : text;
      out.bytes = Buffer.byteLength(text);
      count += 1;
      continue;
    }
    if (typeof value === 'string' && value.length > 200) {
      out[key] = `${value.slice(0, 200)}…`;
    } else if (Array.isArray(value)) {
      out[key] = value.slice(0, 6).map((item) => (typeof item === 'string' ? item.slice(0, 60) : item));
    } else if (value && typeof value === 'object') {
      out[key] = '[object]';
    } else {
      out[key] = value;
    }
    count += 1;
  }
  return out;
}

/**
 * 构造 `ToolCallRecord`。
 * @param {Record<string, any>} params
 * @returns {Record<string, any>}
 */
function makeCallRecord(params) {
  return {
    callId: params.callId,
    sessionId: params.sessionId,
    turnId: params.turnId || null,
    toolName: params.toolName,
    capabilities: params.capabilities,
    permissionPolicy: params.permissionPolicy,
    mode: params.mode,
    decision: params.decision,
    decisionCode: params.decisionCode,
    pendingId: params.pendingId || null,
    argsPreview: params.argsPreview || {},
    argsRedacted: true,
    startedAt: params.startedAt,
    endedAt: params.endedAt || null,
    durationMs: params.durationMs || 0,
    status: params.status || 'pending',
    errorCode: params.errorCode || null,
    sideEffects: params.sideEffects || { pathsTouched: [], bytesWritten: 0 },
  };
}

/**
 * 执行工具（闸门 → handler → `tool.result` 事件 → 审计）。
 * @param {Record<string, any>} ctx
 * @param {{session: Record<string, any>, tool: Record<string, any>,
 *   args: Record<string, unknown>, record: Record<string, any>,
 *   emit: (itemType: string, payload: Record<string, unknown>) => Promise<unknown>}} params
 * @returns {Promise<{ok: boolean, value?: unknown, errorCode?: string|null,
 *   summary?: string, pathsTouched?: string[], bytesWritten?: number}>}
 */
async function executeTool(ctx, params) {
  const {
    session, tool, args, record, emit,
  } = params;
  const release = await ctx.workspace.lock(session.id);
  const startedAt = ctx.now();
  try {
    const boundRel = (session.workspace && session.workspace.boundRel) || '';
    /** @type {Array<{abs: string, container: string}>} */
    let touched = [];
    /** @type {Record<string, any>} */
    let result;
    // 闸门与 handler 必须同层捕获：闸门拒绝（如 policy.write_out_of_bounds）也是
    // 一次"失败终态"，必须有 tool.result，否则工具卡永远停在"等待许可/运行中"（D1）。
    try {
      const gate = guardArgs(args, tool.capabilities, ctx.workspace, boundRel);
      touched = gate.paths;
      let command = null;
      if (tool.capabilities.includes('EXECUTE_COMMANDS')) {
        command = guardCommand(args, ctx.workspace, boundRel);
      }
      const toolCtx = {
        session,
        boundDir: ctx.workspace.boundDir(session.id),
        boundRel,
        abs: gate.abs,
        container: gate.container,
        command,
        artifacts: ctx.artifacts,
        preview: ctx.preview,
        hosts: ctx.hosts,
        todos: ctx.todos,
        turnId: record.turnId || null,
      };
      result = await tool.handler(args, toolCtx);
      if (Array.isArray(result.pathsTouched)) touched = result.pathsTouched;
    } catch (error) {
      const meta = error instanceof AppError ? describe(error.code) : describe('biz.internal');
      result = {
        ok: false,
        errorCode: error instanceof AppError ? error.code : 'biz.internal',
        summary: error instanceof Error ? error.message : meta.message,
        pathsTouched: touched.map((item) => item.container.replace(/^\/root\/workspace\/?/, '')),
        bytesWritten: 0,
      };
    }
    const durationMs = Math.max(0, ctx.now() - startedAt);
    record.status = result.ok ? 'ok' : 'failed';
    record.endedAt = iso(ctx.now());
    record.durationMs = durationMs;
    record.errorCode = result.ok ? null : (result.errorCode || null);
    record.sideEffects = {
      pathsTouched: Array.isArray(result.pathsTouched) ? result.pathsTouched : [],
      bytesWritten: Number(result.bytesWritten) || 0,
    };
    await emit('tool.result', {
      callId: record.callId,
      status: record.status,
      summary: result.summary || '',
      errorCode: record.errorCode,
      durationMs,
    });
    await ctx.audit.record({
      kind: 'invoke',
      sessionId: session.id,
      toolName: tool.name,
      mode: record.mode,
      decision: record.decision,
      code: record.errorCode,
      pendingId: record.pendingId || null,
      durationMs,
      paths: record.sideEffects.pathsTouched,
      meta: {
        callId: record.callId,
        bytesWritten: record.sideEffects.bytesWritten,
      },
    }).catch(() => {});
    return result;
  } finally {
    release();
  }
}

/**
 * 工具调用主链路（判定 → 审计 → 挂起/放行 → 闸门 → 执行）。
 * @param {Record<string, any>} ctx
 * @param {{sessionId: string, toolName: string, args?: Record<string, unknown>,
 *   turnId?: string|null, emit?: Function|null}} params
 * @returns {Promise<Record<string, any>>}
 */
async function runToolCall(ctx, params) {
  const session = ctx.sessions.get(params.sessionId);
  const tool = ctx.tools.get(params.toolName);
  const args = params.args && typeof params.args === 'object' ? params.args : {};
  const turnId = params.turnId || null;
  ctx.counters.call += 1;
  const callId = `c_${ctx.counters.call}`;
  const emit = params.emit || (async (itemType, payload) => ctx.bus.append(session.id, {
    type: 'item', itemType, payload, turnId: turnId || undefined,
  }));

  // ① 降级写禁：写类/设备类工具在非 ready 主机上一律拒绝
  const cls = classify(tool.capabilities);
  if (cls !== 'READ') ctx.hosts.assertWritable(session.hostId);

  // ② 策略判定（纯函数，最先跑）
  const verdict = decide(session.mode, tool.permissionPolicy, tool.capabilities);
  const patterns = buildPatterns(tool.name, args);
  const remembered = verdict.decision === 'ASK' && ctx.approvals.isRemembered(session.id, patterns[0]);
  const effective = remembered
    ? { decision: 'ALLOW', code: null, cls: verdict.cls, remembered: true }
    : verdict;

  const record = makeCallRecord({
    callId,
    sessionId: session.id,
    turnId,
    toolName: tool.name,
    capabilities: tool.capabilities,
    permissionPolicy: tool.permissionPolicy,
    mode: session.mode,
    decision: effective.decision,
    decisionCode: effective.code,
    argsPreview: previewArgs(args),
    startedAt: iso(ctx.now()),
  });

  // ③ 审计（每次判定一条）
  await ctx.audit.record({
    kind: 'decision',
    sessionId: session.id,
    toolName: tool.name,
    mode: session.mode,
    decision: effective.decision,
    code: effective.code,
    pendingId: null,
    durationMs: 0,
    paths: [],
    meta: { callId, remembered },
  }).catch(() => {});

  // ④ 分支内发工具卡：ASK 必须先建 pending，卡片才能带上真实的 `pendingId`
  // （D2b：原来先 emit 再回填 pendingId，已经广播出去的帧里永远是 null）。

  if (effective.decision === 'DENY') {
    await emit('tool.call', record);
    await emit('tool.result', {
      callId,
      status: 'denied',
      summary: `${tool.name} 被 ${session.mode} 模式拦截`,
      errorCode: effective.code,
      durationMs: 0,
    });
    throw fail(effective.code, undefined, { callId });
  }

  if (effective.decision === 'ASK') {
    // ⑤ 挂起：不执行、不碰文件（AC3 零副作用）
    const pending = await ctx.approvals.request({
      sessionId: session.id,
      callId,
      toolName: tool.name,
      capabilities: tool.capabilities,
      mode: session.mode,
      args,
      turnId,
      summary: `${tool.name} 请求执行（${cls === 'DEVICE' ? '设备控制·危险' : '写入'}）`,
      argsPreview: record.argsPreview,
      patterns,
    });
    record.pendingId = pending.id;
    await emit('tool.call', record);
    await emit('approval.requested', pending);
    return {
      status: 'approval_required',
      decision: 'ASK',
      callId,
      pendingId: pending.id,
      decisionCode: effective.code,
    };
  }

  // ⑥ 放行：工具卡 → 路径闸门 → 执行
  await emit('tool.call', record);
  const result = await executeTool(ctx, {
    session, tool, args, record, emit,
  });
  if (!result.ok) {
    return {
      status: 'error', decision: 'ALLOW', callId, code: result.errorCode, result,
    };
  }
  return {
    status: 'ok', decision: 'ALLOW', callId, result, decisionCode: null,
  };
}

/**
 * 起一个回合（`prompt.send` 复用）。
 * @param {Record<string, any>} ctx
 * @param {string} sessionId
 * @param {string} text
 * @returns {Promise<{turnId: string, acceptedSeq: number}>}
 */
async function startTurnFor(ctx, sessionId, text) {
  const session = ctx.sessions.get(sessionId);
  ctx.counters.message += 1;
  const messageId = `m_${ctx.counters.message}`;
  const frame = await ctx.bus.append(sessionId, {
    type: 'item',
    itemType: 'message.created',
    payload: {
      messageId, role: 'user', text, at: iso(ctx.now()),
    },
  });
  const title = session.title && session.title !== '新会话'
    ? session.title
    : (text.length > 40 ? text.slice(0, 40) : text);
  await ctx.sessions.patch(sessionId, { status: 'running', title });

  /** @type {{id: string|null}} */
  const turnRef = { id: null };
  const emit = async (itemType, payload) => {
    // 让 startTurn 先返回 turnId，再落帧（微任务延迟）
    await Promise.resolve();
    return ctx.bus.append(sessionId, {
      type: 'item', itemType, payload, turnId: turnRef.id || undefined,
    });
  };
  const end = async (reason) => {
    // 先定阶段再收尾：AWAITING_CONFIRM 必须早于 end 帧（与 Kotlin 版顺序一致）
    if (reason === 'done') {
      try {
        if (ctx.preview.get(sessionId).phase === 'GENERATING_UI') {
          await ctx.preview.setPhase(sessionId, 'AWAITING_CONFIRM', 'turn-done');
        }
      } catch {
        // 阶段冲突不阻塞回合收尾
      }
    }
    await ctx.bus.append(sessionId, {
      type: 'end', payload: { reason }, turnId: turnRef.id || undefined,
    });
    await ctx.sessions.patch(sessionId, {
      status: reason === 'done' ? 'idle' : (reason === 'denied' ? 'idle' : 'error'),
      engine: { kind: ctx.engine.kind, turnId: turnRef.id, ready: true },
    });
  };
  const errorSink = async (payload) => {
    await ctx.bus.append(sessionId, {
      type: 'error', payload, turnId: turnRef.id || undefined,
    });
  };
  const runTool = async (request) => {
    try {
      return await runToolCall(ctx, {
        sessionId,
        toolName: request.toolName,
        args: request.args,
        turnId: turnRef.id,
        emit,
      });
    } catch (error) {
      const payload = toRpcError(error);
      return {
        status: 'denied', ok: false, code: payload.code, error: payload,
      };
    }
  };
  // 回合开始即进入 GENERATING_UI（仅从 IDLE 推进，避免覆盖用户已确认的阶段）
  try {
    if (ctx.preview.get(sessionId).phase === 'IDLE') {
      await ctx.preview.setPhase(sessionId, 'GENERATING_UI', 'turn');
    }
  } catch {
    // 阶段冲突不影响回合
  }
  const turnId = ctx.engine.startTurn({
    session: ctx.sessions.get(sessionId),
    text,
    mode: session.mode,
    emit,
    runTool,
    end,
    error: errorSink,
  });
  turnRef.id = turnId;
  await ctx.sessions.patch(sessionId, {
    engine: { kind: ctx.engine.kind, turnId, ready: true },
  });
  return { turnId, acceptedSeq: frame.seq };
}

/**
 * 方法表。每个 handler 接收 `(ctx, args)`，返回 `result.value`。
 * @type {Record<string, {args: string[], handler: (ctx: Record<string, any>, args: Record<string, any>) => Promise<any>}>}
 */
export const METHODS = {
  'session.create': {
    args: ['title?', 'hostId?', 'boundRel?', 'mode?'],
    handler: async (ctx, args) => {
      const hostId = argString(args, 'hostId', { required: false }) || 'h_local';
      ctx.hosts.get(hostId);
      const mode = args.mode === undefined ? 'ASK' : assertMode(String(args.mode));
      const boundRel = argString(args, 'boundRel', { required: false }) || '';
      const session = await ctx.sessions.create({
        title: argString(args, 'title', { required: false }) || undefined,
        hostId,
        mode,
        boundRel,
        workspaceRoot: ctx.workspace.resolveRoot(),
      });
      await ctx.workspace.bind(session.id, boundRel);
      await ctx.sessions.patch(session.id, {
        workspace: { root: ctx.workspace.resolveRoot(), boundRel },
      });
      return { session: ctx.sessions.get(session.id), mode: session.mode };
    },
  },
  'session.list': {
    args: ['hostId?', 'status?'],
    handler: async (ctx, args) => ({
      sessions: ctx.sessions.list({
        hostId: argString(args, 'hostId', { required: false }) || undefined,
        status: argString(args, 'status', { required: false }) || undefined,
      }),
    }),
  },
  'session.get': {
    args: ['sessionId', 'tail?'],
    handler: async (ctx, args) => {
      const snapshot = buildSnapshot(ctx, argString(args, 'sessionId'), Number(args.tail) || 200);
      return snapshot;
    },
  },
  'session.delete': {
    args: ['sessionId'],
    handler: async (ctx, args) => {
      const sessionId = argString(args, 'sessionId');
      ctx.preview.unwatch(sessionId);
      await ctx.sessions.remove(sessionId);
      ctx.bus.closeSession(sessionId);
      return { deleted: true };
    },
  },
  'session.export': {
    args: ['sessionId'],
    handler: async (ctx, args) => {
      const sessionId = argString(args, 'sessionId');
      const session = ctx.sessions.get(sessionId);
      const events = await ctx.sessions.readEvents(sessionId);
      const artifacts = ctx.artifacts.list({ sessionId });
      return { bundle: { session, events, artifacts } };
    },
  },
  'prompt.send': {
    args: ['sessionId', 'text', 'mode?'],
    handler: async (ctx, args) => {
      const sessionId = argString(args, 'sessionId');
      const text = argString(args, 'text');
      const session = ctx.sessions.get(sessionId);
      if (args.mode !== undefined) {
        const mode = assertMode(String(args.mode));
        if (mode !== session.mode) {
          const from = session.mode;
          await ctx.sessions.patch(sessionId, { mode });
          await ctx.audit.record({
            kind: 'mode', sessionId, decision: null, code: null, meta: { from, to: mode, via: 'prompt.send' },
          }).catch(() => {});
        }
      }
      ctx.hosts.assertWritable(session.hostId);
      return startTurnFor(ctx, sessionId, text);
    },
  },
  'mode.set': {
    args: ['sessionId', 'mode'],
    handler: async (ctx, args) => {
      const sessionId = argString(args, 'sessionId');
      const mode = assertMode(argString(args, 'mode') || '');
      const session = ctx.sessions.get(sessionId);
      const from = session.mode;
      await ctx.sessions.patch(sessionId, { mode });
      if (from !== mode) {
        await ctx.audit.record({
          kind: 'mode', sessionId, decision: null, code: null, meta: { from, to: mode },
        }).catch(() => {});
      }
      return { mode };
    },
  },
  'tool.list': {
    args: ['sessionId?'],
    handler: async (ctx) => ({ tools: ctx.tools.list() }),
  },
  'tool.invoke': {
    args: ['sessionId', 'toolName', 'args', 'turnId?'],
    handler: async (ctx, args) => {
      const sessionId = argString(args, 'sessionId');
      const toolName = argString(args, 'toolName');
      const toolArgs = args.args && typeof args.args === 'object' ? args.args : {};
      return runToolCall(ctx, {
        sessionId, toolName, args: toolArgs, turnId: argString(args, 'turnId', { required: false }),
      });
    },
  },
  'approval.list': {
    args: ['sessionId'],
    handler: async (ctx, args) => ({ pending: ctx.approvals.list(argString(args, 'sessionId')) }),
  },
  'approval.respond': {
    args: ['sessionId', 'pendingId', 'decision'],
    handler: async (ctx, args) => {
      const sessionId = argString(args, 'sessionId');
      const pendingId = argString(args, 'pendingId');
      const decision = argString(args, 'decision') || '';
      const pending = await ctx.approvals.respond(sessionId, pendingId, decision);
      const session = ctx.sessions.get(sessionId);
      /** @type {boolean} */
      let resultEmitted = false;
      const emit = async (itemType, payload) => {
        const frame = await ctx.bus.append(sessionId, {
          type: 'item', itemType, payload, turnId: pending.turnId || undefined,
        });
        if (itemType === 'tool.result') resultEmitted = true;
        return frame;
      };
      await emit('approval.resolved', { pendingId, decision, by: 'user' });
      await ctx.audit.record({
        kind: 'approval',
        sessionId,
        toolName: pending.toolName,
        mode: pending.mode,
        decision,
        code: decision === 'deny' ? 'policy.denied_by_user' : null,
        pendingId,
        meta: { callId: pending.callId },
      }).catch(() => {});

      if (decision === 'deny') {
        await emit('tool.result', {
          callId: pending.callId,
          status: 'denied',
          summary: '你拒绝了本次调用',
          errorCode: 'policy.denied_by_user',
          durationMs: 0,
        });
        ctx.engine.resolveToolCall(sessionId, pending.callId, {
          ok: false,
          error: { code: 'policy.denied_by_user', message: '你拒绝了本次调用' },
          pendingId,
        });
        return {
          pendingId, decision, resumed: true, executed: null,
        };
      }

      const tool = ctx.tools.get(pending.toolName);
      const record = makeCallRecord({
        callId: pending.callId,
        sessionId,
        turnId: pending.turnId,
        toolName: pending.toolName,
        capabilities: pending.capabilities,
        permissionPolicy: tool.permissionPolicy,
        mode: pending.mode,
        decision: 'ALLOW',
        decisionCode: null,
        pendingId,
        argsPreview: pending.argsPreview,
        startedAt: iso(ctx.now()),
      });
      let executed = null;
      try {
        const result = await executeTool(ctx, {
          session, tool, args: pending.args, record, emit,
        });
        executed = {
          status: result.ok ? 'ok' : 'failed',
          value: result.value || null,
          errorCode: result.errorCode || null,
        };
        ctx.engine.resolveToolCall(sessionId, pending.callId, {
          ok: result.ok,
          value: result.value || null,
          error: result.ok ? null : { code: result.errorCode || 'biz.internal' },
          pendingId,
        });
        if (!result.ok) {
          // 已批准但执行失败（闸门拒绝/参数非法）：`tool.result` 已由 executeTool 发出，
          // 这里按契约用 HTTP 200 + result.ok:false + error.code 表达，并带上 executed。
          throw fail(result.errorCode || 'biz.internal', result.summary || '执行失败', {
            callId: pending.callId,
            pendingId,
            executed,
          });
        }
      } catch (error) {
        const payload = toRpcError(error);
        // 批准后执行失败（含闸门拒绝、执行期异常）必须补发失败终态，
        // 否则工具卡会永远停在"等待许可"。调用本身是"已受理、执行失败"，
        // 按契约用 HTTP 200 + result.ok:false + error.code 表达（§3 / QA 验收口径）。
        if (!resultEmitted) {
          const startedAtMs = Date.parse(record.startedAt);
          await emit('tool.result', {
            callId: pending.callId,
            status: 'failed',
            summary: payload.message || '执行失败',
            errorCode: payload.code,
            durationMs: Number.isFinite(startedAtMs) ? Math.max(0, ctx.now() - startedAtMs) : 0,
          }).catch(() => {});
        }
        executed = { status: 'failed', value: null, errorCode: payload.code };
        ctx.engine.resolveToolCall(sessionId, pending.callId, {
          ok: false, error: payload, pendingId,
        });
        throw fail(payload.code, payload.message, {
          callId: pending.callId,
          pendingId,
          executed,
        });
      }
      return {
        pendingId, decision, resumed: true, executed,
      };
    },
  },
  'approval.revokePrefix': {
    args: ['prefix'],
    handler: async (ctx, args) => {
      const prefix = argString(args, 'prefix');
      const revoked = await ctx.approvals.revokeAny(prefix);
      if (!revoked) throw fail('perm.approval_not_found', `前缀记忆不存在：${prefix}`);
      return { revoked: true };
    },
  },
  'approval.listPrefixes': {
    args: [],
    handler: async (ctx) => ({ prefixes: ctx.approvals.listPrefixes() }),
  },
  'preview.get': {
    args: ['sessionId'],
    handler: async (ctx, args) => ({ preview: ctx.preview.get(argString(args, 'sessionId')) }),
  },
  'preview.open': {
    args: ['sessionId', 'path'],
    handler: async (ctx, args) => ({
      preview: await ctx.preview.open(argString(args, 'sessionId'), argString(args, 'path')),
    }),
  },
  'preview.setPhase': {
    args: ['sessionId', 'phase'],
    handler: async (ctx, args) => ({
      preview: await ctx.preview.setPhase(
        argString(args, 'sessionId'),
        argString(args, 'phase'),
        argString(args, 'reason', { required: false }) || 'manual',
      ),
    }),
  },
  'preview.setMode': {
    args: ['sessionId', 'mode'],
    handler: async (ctx, args) => ({
      preview: await ctx.preview.setMode(argString(args, 'sessionId'), argString(args, 'mode')),
    }),
  },
  'artifact.list': {
    args: ['project?', 'sessionId?'],
    handler: async (ctx, args) => ({
      root: ctx.artifacts.root,
      artifacts: ctx.artifacts.list({
        project: argString(args, 'project', { required: false }) || undefined,
        sessionId: argString(args, 'sessionId', { required: false }) || undefined,
      }),
    }),
  },
  'artifact.save': {
    args: ['project', 'fileName', 'contentBase64?', 'text?', 'sessionId?'],
    handler: async (ctx, args) => {
      const sessionId = argString(args, 'sessionId', { required: false });
      if (sessionId) ctx.sessions.get(sessionId);
      // 空串 ≠ 缺参数：缺 key / null 才算缺参（biz.invalid_args），
      // 空串要透传给 validateProjectName → biz.invalid_project_name「项目名不能为空」（D3）。
      const project = Object.prototype.hasOwnProperty.call(args, 'project')
        && typeof args.project === 'string'
        ? args.project
        : argString(args, 'project');
      const artifact = await ctx.artifacts.save({
        project,
        fileName: argString(args, 'fileName'),
        text: typeof args.text === 'string' ? args.text : undefined,
        contentBase64: typeof args.contentBase64 === 'string' ? args.contentBase64 : undefined,
        sessionId,
        source: 'user',
      });
      return { artifact };
    },
  },
  'artifact.archive': {
    args: ['artifactId', 'targetProject'],
    handler: async (ctx, args) => ({
      artifact: await ctx.artifacts.archive(
        argString(args, 'artifactId'),
        argString(args, 'targetProject'),
      ),
    }),
  },
  'host.list': {
    args: [],
    handler: async (ctx) => ({ hosts: ctx.hosts.list() }),
  },
  'host.upsert': {
    args: ['label', 'baseUrl?', 'token?', 'kind?', 'id?', 'capabilities?'],
    handler: async (ctx, args) => ({
      host: await ctx.hosts.upsert({
        label: argString(args, 'label', { required: false }) || '',
        baseUrl: argString(args, 'baseUrl', { required: false }) || '',
        token: argString(args, 'token', { required: false }) || '',
        kind: argString(args, 'kind', { required: false }) || undefined,
        id: argString(args, 'id', { required: false }) || undefined,
        capabilities: args.capabilities && typeof args.capabilities === 'object'
          ? /** @type {Record<string, unknown>} */ (args.capabilities)
          : undefined,
      }),
    }),
  },
  'host.select': {
    args: ['hostId'],
    handler: async (ctx, args) => ctx.hosts.select(argString(args, 'hostId')),
  },
  'env.report': {
    args: ['sessionId?', 'facts'],
    handler: async (ctx, args) => {
      const sessionId = argString(args, 'sessionId', { required: false });
      if (sessionId) ctx.sessions.get(sessionId);
      const facts = argObject(args, 'facts');
      const injectedAt = iso(ctx.now());
      ctx.env.push({ sessionId, facts, injectedAt });
      if (ctx.env.length > 50) ctx.env.splice(0, ctx.env.length - 50);
      await ctx.audit.record({
        kind: 'env', sessionId, decision: null, code: null, meta: { keys: Object.keys(facts) },
      }).catch(() => {});
      return { accepted: true, injectedAt };
    },
  },
  'plugin.register': {
    args: ['pluginId', 'contributions?', 'views?'],
    handler: async (ctx, args) => ({
      plugin: await ctx.plugins.register({
        pluginId: argString(args, 'pluginId'),
        contributions: Array.isArray(args.contributions) ? args.contributions : [],
        views: Array.isArray(args.views) ? args.views : [],
      }),
    }),
  },
  'plugin.invoke': {
    args: ['pluginId', 'viewId', 'action', 'args?'],
    handler: async (ctx, args) => ({
      result: await ctx.plugins.invoke(
        argString(args, 'pluginId'),
        argString(args, 'viewId'),
        argString(args, 'action'),
        args.args && typeof args.args === 'object' ? args.args : {},
      ),
    }),
  },
  'audit.list': {
    args: ['sessionId?', 'kind?', 'limit?'],
    handler: async (ctx, args) => ({
      entries: await ctx.audit.list({
        sessionId: argString(args, 'sessionId', { required: false }) || undefined,
        kind: argString(args, 'kind', { required: false }) || undefined,
        limit: args.limit === undefined ? 200 : Number(args.limit),
      }),
    }),
  },
};

/**
 * 组装快照（`session.get` 与 SSE `open` 帧共用）。
 * @param {Record<string, any>} ctx
 * @param {string} sessionId
 * @param {number=} tail
 * @returns {{session: Record<string, any>, messages: unknown[], pending: unknown[],
 *   preview: Record<string, any>, artifacts: unknown[], mode: string}}
 */
export function buildSnapshot(ctx, sessionId, tail = 200) {
  const session = ctx.sessions.get(sessionId);
  return {
    session,
    messages: ctx.messages.list(sessionId, tail),
    pending: ctx.approvals.list(sessionId),
    preview: session.preview,
    artifacts: ctx.artifacts.list({ sessionId }),
    mode: session.mode,
  };
}

/**
 * `GET /v1/capabilities` 的 value（四段 + envelope）。
 * @param {Record<string, any>} ctx
 * @returns {Record<string, any>}
 */
export function buildCapabilities(ctx) {
  const pluginList = ctx.plugins.list();
  const hosts = ctx.hosts.list().map((host) => ({
    id: host.id,
    label: host.label,
    kind: host.kind,
    state: host.state,
    baseUrl: host.baseUrl,
    authority: host.authority,
    capabilities: host.capabilities,
  }));
  return {
    envelope: {
      contract: CONTRACT_VERSION,
      kernel: KERNEL_VERSION,
      generatedAt: iso(ctx.now()),
    },
    tools: ctx.tools.list(),
    views: pluginList.views.map((view) => ({
      viewId: view.viewId,
      pluginId: view.pluginId,
      title: view.title,
      entry: view.entry,
      capabilities: view.capabilities,
      requiresApproval: Boolean(view.requiresApproval),
    })),
    hosts,
    features: {
      modes: [...MODE_ORDER],
      capabilities: [...CAPABILITIES],
      itemTypes: [...ITEM_TYPES],
      events: {
        transport: 'sse',
        frames: [...FRAME_TYPES],
        resume: 'Last-Event-ID',
        heartbeatMs: ctx.config.heartbeatMs,
      },
      preview: {
        phases: [...PHASES],
        modes: [...PREVIEW_MODES],
        edges: [...LEGAL_EDGES.entries()].map(([from, to]) => ({ from, to: [...to] })),
        refresh: {
          strategy: 'double-confirm',
          pollMs: ctx.config.pollMs,
          debounceMs: ctx.config.debounceMs,
        },
      },
      approval: {
        patterns: true,
        timeoutMs: ctx.config.approvalTimeoutMs,
        rememberable: true,
        decisions: ['allow_once', 'allow_prefix', 'deny'],
      },
      hosts: { states: [...HOST_STATES], transitions: TRANSITIONS },
      plugins: { contributionKinds: [...CONTRIBUTION_KINDS] },
      audit: { kinds: [...AUDIT_KINDS] },
      limits: {
        maxRpcBytes: ctx.config.maxRpcBytes,
        maxArtifactBytes: ctx.config.maxArtifactBytes,
        eventBuffer: ctx.config.eventBuffer,
        maxProjectNameLength: PROJECT_NAME_RULES.maxLength,
      },
      engine: { kind: ctx.engine.kind, ready: Boolean(ctx.engine.probe().ready) },
    },
  };
}

/**
 * `GET /v1/health` 的 value。
 * @param {Record<string, any>} ctx
 * @returns {Record<string, any>}
 */
export function buildHealth(ctx) {
  const hosts = ctx.hosts.list();
  const probe = ctx.engine.probe();
  return {
    kernel: KERNEL_VERSION,
    contract: CONTRACT_VERSION,
    uptimeMs: Math.max(0, ctx.now() - ctx.startedAt),
    engine: { kind: probe.kind, ready: Boolean(probe.ready) },
    hosts: {
      ready: hosts.filter((host) => host.state === 'ready').length,
      degraded: hosts.filter((host) => host.state === 'degraded').length,
      disconnected: hosts.filter((host) => host.state === 'disconnected').length,
    },
  };
}

/**
 * 分发一个请求包。
 * @param {Record<string, any>} ctx
 * @param {unknown} body 已解析的 JSON 体
 * @returns {Promise<Record<string, any>>} `server-response` 信封
 */
export async function invoke(ctx, body) {
  if (!body || typeof body !== 'object' || Array.isArray(body)) {
    throw fail('transport.bad_request', '请求体必须是 JSON 对象');
  }
  const envelope = /** @type {Record<string, any>} */ (body);
  const rpcId = envelope.rpcId === undefined ? null : envelope.rpcId;
  const method = envelope.method;
  if (typeof method !== 'string' || !method.trim()) {
    throw fail('transport.bad_request', '缺少 method');
  }
  const payload = envelope.payload && typeof envelope.payload === 'object' ? envelope.payload : {};
  const args = payload.args && typeof payload.args === 'object' && !Array.isArray(payload.args)
    ? /** @type {Record<string, any>} */ (payload.args)
    : {};
  const entry = METHODS[method];
  if (!entry) {
    return {
      type: 'server-response',
      rpcId,
      result: { ok: false, error: toRpcError(fail('biz.unknown_method', `未知方法：${method}`)) },
    };
  }
  try {
    const value = await entry.handler(ctx, args);
    return { type: 'server-response', rpcId, result: { ok: true, value } };
  } catch (error) {
    const payloadError = toRpcError(error);
    return { type: 'server-response', rpcId, result: { ok: false, error: payloadError } };
  }
}

/**
 * 创建绑定到 `ctx` 的分发器。
 * @param {Record<string, any>} ctx
 * @returns {{invoke: (body: unknown) => Promise<Record<string, any>>, listMethods: () => string[]}}
 */
export function createDispatcher(ctx) {
  return {
    invoke: (body) => invoke(ctx, body),
    listMethods: () => Object.keys(METHODS),
  };
}

/** 公开给控制台/测试的常量。 */
export const METHOD_NAMES = Object.freeze(Object.keys(METHODS));

/** 供 `publicPending` 复用（避免 plugins/tools 各自实现）。 */
export { publicPending, publicHost };
