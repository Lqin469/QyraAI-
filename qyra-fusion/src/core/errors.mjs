/**
 * 错误码表与信封工具。
 *
 * 四类错误码（transport / biz / perm / policy）共 34 个，中文文案与处置建议
 * 全部来自架构文档附录 A。路由层另有固定字面量 `route-not-found`（归
 * transport 语义但不占码位）。
 *
 * 设计要点：
 * - 业务失败一律 HTTP 200 + `result.ok:false`；只有畸形请求（400）、
 *   未知路由（404）、载荷过大（413）走传输层状态码。
 * - `extra` 中的字段会被并入 RPC error 对象（例如 `pendingId`），但
 *   `args`/`token` 永远不出现在信封里（脱敏在服务端完成）。
 */

/** @typedef {'transport'|'biz'|'perm'|'policy'} ErrorCategory */

/**
 * @type {Readonly<Record<string, {category: ErrorCategory, message: string,
 *   recovery: string, retryable: boolean}>>}
 */
export const CODES = Object.freeze({
  // —— transport（7）——
  'transport.bad_request': {
    category: 'transport', message: '请求格式不合法', recovery: '修请求', retryable: false,
  },
  'transport.payload_too_large': {
    category: 'transport', message: '请求体超过上限（8MB）', recovery: '减小载荷', retryable: false,
  },
  'transport.upstream_unreachable': {
    category: 'transport', message: '无法连接主机', recovery: '检查网络/主机', retryable: true,
  },
  'transport.timeout': {
    category: 'transport', message: '主机响应超时', recovery: '重试', retryable: true,
  },
  'transport.stream_closed': {
    category: 'transport', message: '事件流已断开', recovery: '自动重连', retryable: true,
  },
  'transport.token_required': {
    category: 'transport', message: '非本机监听必须配置访问令牌', recovery: '配置 --token', retryable: false,
  },
  'transport.port_unavailable': {
    category: 'transport', message: '端口被占用且无可用备用端口', recovery: '换端口', retryable: true,
  },

  // —— biz（16）——
  'biz.unknown_method': {
    category: 'biz', message: '未知方法', recovery: '查契约', retryable: false,
  },
  'biz.invalid_args': {
    category: 'biz', message: '参数不合法', recovery: '修参数', retryable: false,
  },
  'biz.not_found': {
    category: 'biz', message: '目标不存在', recovery: '刷新', retryable: false,
  },
  'biz.unknown_tool': {
    category: 'biz', message: '工具未注册', recovery: '刷新能力清单', retryable: false,
  },
  'biz.duplicate_tool': {
    category: 'biz', message: '同名工具已注册，后注册不生效', recovery: '改名', retryable: false,
  },
  'biz.invalid_tool_descriptor': {
    category: 'biz', message: '工具描述符不完整', recovery: '补齐字段', retryable: false,
  },
  'biz.invalid_project_name': {
    category: 'biz', message: '项目名不合法', recovery: '改名', retryable: false,
  },
  'biz.artifact_too_large': {
    category: 'biz', message: '产物超过单文件上限（256MB）', recovery: '分包', retryable: false,
  },
  'biz.invalid_mode': {
    category: 'biz', message: '模式不合法（应为 DENY/PLAN/ASK/AUTO）', recovery: '修参数', retryable: false,
  },
  'biz.unknown_host': {
    category: 'biz', message: '主机未注册', recovery: '先 host.upsert', retryable: false,
  },
  'biz.host_id_immutable': {
    category: 'biz', message: '主机标识由地址派生，不可修改', recovery: '用新地址', retryable: false,
  },
  'biz.degraded_write_forbidden': {
    category: 'biz', message: '主机降级中，禁止写入类操作', recovery: '恢复主机', retryable: true,
  },
  'biz.engine_unavailable': {
    category: 'biz', message: '引擎不可用', recovery: '稍后重试', retryable: true,
  },
  'biz.invalid_plugin': {
    category: 'biz', message: '插件声明不合法', recovery: '修声明', retryable: false,
  },
  'biz.unknown_view': {
    category: 'biz', message: '视图未声明', recovery: '先注册', retryable: false,
  },
  'biz.internal': {
    category: 'biz', message: '内核内部错误', recovery: '重试/报障', retryable: true,
  },

  // —— perm（4）——
  'perm.approval_not_found': {
    category: 'perm', message: '审批请求不存在或已处理', recovery: '刷新', retryable: false,
  },
  'perm.storage_denied': {
    category: 'perm', message: '宿主未授予存储权限', recovery: '授权', retryable: false,
  },
  'perm.host_not_authorized': {
    category: 'perm', message: '主机凭据无效', recovery: '重新配置', retryable: false,
  },
  'perm.device_control_unavailable': {
    category: 'perm', message: '宿主未提供设备控制能力', recovery: '宿主开启', retryable: false,
  },

  // —— policy（7）——
  'policy.approval_required': {
    category: 'policy', message: '该工具需要你的许可', recovery: '用户决策', retryable: false,
  },
  'policy.approval_timeout': {
    category: 'policy', message: '审批超时（120s）', recovery: '重发调用', retryable: true,
  },
  'policy.denied_by_user': {
    category: 'policy', message: '你拒绝了本次调用', recovery: '—', retryable: false,
  },
  'policy.denied_by_plan': {
    category: 'policy', message: 'PLAN 模式下禁止写入/执行/设备控制', recovery: '切到 ASK', retryable: false,
  },
  'policy.denied_by_mode': {
    category: 'policy', message: 'DENY 模式下仅允许只读', recovery: '切模式', retryable: false,
  },
  'policy.write_out_of_bounds': {
    category: 'policy', message: '路径越界：不在工作区内', recovery: '改路径', retryable: false,
  },
  'policy.invalid_phase_transition': {
    category: 'policy', message: '预览阶段不可迁移', recovery: '—', retryable: false,
  },
});

/** 路由层固定字面量（归 transport 语义，不占码位）。 */
export const ROUTE_NOT_FOUND = 'route-not-found';

/**
 * 内核统一异常。
 */
export class AppError extends Error {
  /**
   * @param {string} code 错误码（必须在 CODES 中，或为 route-not-found）
   * @param {string=} message 覆盖默认中文文案
   * @param {Record<string, unknown>=} extra 附加字段（并入 RPC error）
   */
  constructor(code, message, extra) {
    const fallback = CODES[code] ? CODES[code].message : code;
    super(message || fallback);
    this.name = 'AppError';
    /** @type {string} */
    this.code = code;
    /** @type {Record<string, unknown>} */
    this.extra = extra && typeof extra === 'object' ? extra : {};
    /** @type {ErrorCategory} */
    this.category = CODES[code] ? CODES[code].category : 'biz';
  }

  /** @returns {{code: string, message: string, retryable: boolean}} */
  toJSON() {
    const meta = CODES[this.code];
    return { code: this.code, message: this.message, retryable: Boolean(meta && meta.retryable) };
  }
}

/**
 * 构造 AppError 的便捷函数。
 * @param {string} code
 * @param {string=} message
 * @param {Record<string, unknown>=} extra
 * @returns {AppError}
 */
export function fail(code, message, extra) {
  return new AppError(code, message, extra);
}

/**
 * 查询单个错误码的完整描述（含中文处置建议）。
 * @param {string} code
 * @returns {{code: string, category: ErrorCategory, message: string, recovery: string, retryable: boolean}}
 */
export function describe(code) {
  const meta = CODES[code];
  if (!meta) {
    return {
      code, category: 'biz', message: code, recovery: '—', retryable: false,
    };
  }
  return { code, ...meta };
}

/**
 * 脱敏：`args` 原文只存在内核内存，`token` 永不出现在任何信封/事件里。
 * @param {Record<string, unknown>} extra
 * @returns {Record<string, unknown>}
 */
function sanitizeExtra(extra) {
  /** @type {Record<string, unknown>} */
  const out = {};
  if (!extra || typeof extra !== 'object') return out;
  for (const [key, value] of Object.entries(extra)) {
    if (key === 'args' || key === 'token' || key === 'authorization') continue;
    if (value === undefined) continue;
    out[key] = value;
  }
  return out;
}

/**
 * 把任意异常转换成 RPC `error` 对象。
 * @param {unknown} error
 * @returns {{code: string, message: string, [k: string]: unknown}}
 */
export function toRpcError(error) {
  if (error instanceof AppError) {
    return { code: error.code, message: error.message, ...sanitizeExtra(error.extra) };
  }
  const message = error instanceof Error && error.message ? error.message : '内核内部错误';
  return { code: 'biz.internal', message };
}

/**
 * 异常 → HTTP 状态码。业务失败恒为 200。
 * @param {unknown} error
 * @returns {number}
 */
export function toHttpStatus(error) {
  if (!(error instanceof AppError)) return 200;
  if (error.code === 'transport.bad_request') return 400;
  if (error.code === 'transport.payload_too_large') return 413;
  if (error.code === ROUTE_NOT_FOUND) return 404;
  return 200;
}

/** 全部错误码字面量（测试与契约文档对照用）。 */
export const ALL_CODES = Object.freeze(Object.keys(CODES));
