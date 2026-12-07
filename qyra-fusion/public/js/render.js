/**
 * 渲染纯函数：决策 → 卡片文案、错误码 → 中文、类型标签 → 徽标、降级禁用态。
 *
 * 这里不做 DOM 操作，`app.js` 只负责把返回值贴到节点上；本文件因此可被
 * `test/console.test.mjs` 直接单测。
 */

/** 34 个错误码的中文文案（与 `src/core/errors.mjs` 同源口径）。 */
export const ERROR_TEXT = Object.freeze({
  'transport.bad_request': '请求格式不合法',
  'transport.payload_too_large': '请求体超过上限（8MB）',
  'transport.upstream_unreachable': '无法连接主机',
  'transport.timeout': '主机响应超时',
  'transport.stream_closed': '事件流已断开',
  'transport.token_required': '非本机监听必须配置访问令牌',
  'transport.port_unavailable': '端口被占用且无可用备用端口',
  'route-not-found': '未知路由',
  'biz.unknown_method': '未知方法',
  'biz.invalid_args': '参数不合法',
  'biz.not_found': '目标不存在',
  'biz.unknown_tool': '工具未注册',
  'biz.duplicate_tool': '同名工具已注册',
  'biz.invalid_tool_descriptor': '工具描述符不完整',
  'biz.invalid_project_name': '项目名不合法',
  'biz.artifact_too_large': '产物超过单文件上限（256MB）',
  'biz.invalid_mode': '模式不合法',
  'biz.unknown_host': '主机未注册',
  'biz.host_id_immutable': '主机标识不可修改',
  'biz.degraded_write_forbidden': '主机降级中，禁止写入',
  'biz.engine_unavailable': '引擎不可用',
  'biz.invalid_plugin': '插件声明不合法',
  'biz.unknown_view': '视图未声明',
  'biz.internal': '内核内部错误',
  'perm.approval_not_found': '审批请求不存在或已处理',
  'perm.storage_denied': '宿主未授予存储权限',
  'perm.host_not_authorized': '主机凭据无效',
  'perm.device_control_unavailable': '宿主未提供设备控制能力',
  'policy.approval_required': '该工具需要你的许可',
  'policy.approval_timeout': '审批超时（120s）',
  'policy.denied_by_user': '你拒绝了本次调用',
  'policy.denied_by_plan': 'PLAN 模式下禁止写入/执行/设备控制',
  'policy.denied_by_mode': 'DENY 模式下仅允许只读',
  'policy.write_out_of_bounds': '路径越界：不在工作区内',
  'policy.invalid_phase_transition': '预览阶段不可迁移',
});

/** 审批模式中文说明。 */
export const MODE_LABEL = Object.freeze({
  DENY: 'DENY', PLAN: 'PLAN', ASK: 'ASK', AUTO: 'AUTO',
});

/** 模式提示语（输入框下方）。 */
export const MODE_HINT = Object.freeze({
  DENY: 'DENY：只读放行，写入/执行/设备控制一律拒绝',
  PLAN: 'PLAN：写入类工具一律拦截（不出弹层）',
  ASK: 'ASK：写入与设备控制逐次询问',
  AUTO: 'AUTO：写入自动放行，设备控制仍强制询问',
});

/** 预览阶段中文。 */
export const PHASE_LABEL = Object.freeze({
  IDLE: '空闲',
  GENERATING_UI: '生成界面',
  AWAITING_CONFIRM: '等待确认',
  DEVELOPING_BACKEND: '开发后端',
});

/** 预览交互模式中文。 */
export const PREVIEW_MODE_LABEL = Object.freeze({
  INTERACT: '交互',
  PICK: '点选',
  DRAW: '绘制',
});

/** 危险能力（需要额外警示条）。 */
export const DANGEROUS_CAPABILITIES = Object.freeze(['CONTROL_DEVICE', 'EXECUTE_COMMANDS']);

/**
 * 错误码 → 中文文案（未知码原样返回）。
 * @param {string} code
 * @returns {string}
 */
export function errorText(code) {
  if (!code) return '';
  return ERROR_TEXT[code] || String(code);
}

/**
 * 工具卡决策 → {label, tone, note}。
 * @param {Record<string, any>} record
 * @returns {{label: string, tone: 'ok'|'warn'|'danger'|'muted', note: string}}
 */
export function decisionInfo(record) {
  const item = record || {};
  const status = item.status || 'running';
  const code = item.errorCode || item.decisionCode || '';
  if (status === 'denied') {
    if (code === 'policy.denied_by_user') {
      return { label: '已拒绝', tone: 'danger', note: '你拒绝了本次调用' };
    }
    if (code === 'policy.denied_by_plan') {
      return { label: 'PLAN 拦截', tone: 'danger', note: 'PLAN 模式下禁止写入/执行/设备控制' };
    }
    if (code === 'policy.denied_by_mode') {
      return { label: 'DENY 拦截', tone: 'danger', note: 'DENY 模式下仅允许只读' };
    }
    return { label: '已阻止', tone: 'danger', note: errorText(code) };
  }
  if (status === 'failed') {
    return { label: '失败', tone: 'danger', note: errorText(code) || item.summary || '执行失败' };
  }
  if (status === 'ok') {
    return { label: '完成', tone: 'ok', note: item.summary || '' };
  }
  if (item.decision === 'ASK') {
    return { label: '等待许可', tone: 'warn', note: '该工具需要你的许可' };
  }
  if (item.decision === 'DENY') {
    return { label: '已拦截', tone: 'danger', note: errorText(code) };
  }
  return { label: '进行中', tone: 'muted', note: item.summary || '' };
}

/**
 * 决策 → 徽标类名。
 * @param {'ok'|'warn'|'danger'|'muted'} tone
 * @returns {string}
 */
export function badgeClass(tone) {
  switch (tone) {
    case 'ok': return 'badge badge-ok';
    case 'warn': return 'badge badge-warn';
    case 'danger': return 'badge badge-danger';
    default: return 'badge badge-muted';
  }
}

/**
 * 类型标签 → 徽标文本（8 类；未知回落"文件"）。
 * @param {string} label
 * @returns {string}
 */
export function typeLabelBadge(label) {
  const known = ['APK', 'AAB', 'JAR', 'ZIP', 'TXT', 'PDF', '图片'];
  if (known.includes(label)) return label;
  return '文件';
}

/**
 * 工具入参预览 → 可读行（避免把整段转义 JSON 糊在卡片上）。
 * 长文本只留「前 48 字符 + 总长」，换行压成空格。
 * @param {Record<string, any>|null|undefined} argsPreview
 * @returns {Array<{key: string, value: string, long: boolean}>}
 */
export function argRows(argsPreview) {
  const entries = Object.entries(argsPreview || {});
  return entries.map(([key, raw]) => {
    const text = typeof raw === 'string' ? raw : JSON.stringify(raw);
    const flat = text.replace(/\s+/g, ' ').trim();
    const long = flat.length > 48;
    return { key, value: long ? `${flat.slice(0, 48)}…（共 ${flat.length} 字符）` : flat, long };
  });
}

/**
 * 字节数 → 人类可读。
 * @param {number} bytes
 * @returns {string}
 */
export function formatBytes(bytes) {
  const value = Number(bytes) || 0;
  if (value < 1024) return `${value} B`;
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`;
  if (value < 1024 * 1024 * 1024) return `${(value / (1024 * 1024)).toFixed(1)} MB`;
  return `${(value / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}

/**
 * ISO 时间 → `HH:MM:SS`。
 * @param {string|number|null} iso
 * @returns {string}
 */
export function formatTime(iso) {
  if (!iso) return '';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '';
  const pad = (n) => String(n).padStart(2, '0');
  return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

/**
 * 主机状态 → {label, tone, blocked}。
 * @param {Record<string, any>|null} host
 * @returns {{state: string, label: string, tone: string, blocked: boolean}}
 */
export function hostStatus(host) {
  const state = (host && host.state) || 'ready';
  switch (state) {
    case 'degraded':
      return { state, label: '降级', tone: 'badge badge-warn', blocked: true };
    case 'disconnected':
      return { state, label: '离线', tone: 'badge badge-danger', blocked: true };
    case 'connecting':
      return { state, label: '连接中', tone: 'badge badge-muted', blocked: true };
    default:
      return { state: 'ready', label: '就绪', tone: 'badge badge-ok', blocked: false };
  }
}

/**
 * 写类操作是否应禁用（主机非 ready）。
 * @param {Record<string, any>|null} host
 * @returns {boolean}
 */
export function isWriteBlocked(host) {
  return hostStatus(host).blocked;
}

/**
 * 审批弹层元信息行。
 * @param {Record<string, any>} pending
 * @returns {Array<{key: string, value: string}>}
 */
export function approvalMetaRows(pending) {
  const item = pending || {};
  /** @type {Array<{key: string, value: string}>} */
  const rows = [
    { key: '工具', value: String(item.toolName || '') },
    { key: '能力', value: (item.capabilities || []).join(', ') || '—' },
    { key: '模式', value: String(item.mode || '') },
  ];
  const preview = item.argsPreview || {};
  for (const [key, value] of Object.entries(preview)) {
    rows.push({ key, value: typeof value === 'string' ? value : JSON.stringify(value) });
  }
  if (Array.isArray(item.rememberablePatterns) && item.rememberablePatterns.length > 0) {
    rows.push({ key: '可记住', value: item.rememberablePatterns.join('  ') });
  }
  return rows;
}

/**
 * 审批弹层是否需要危险警示条。
 * @param {Record<string, any>} pending
 * @returns {boolean}
 */
export function isDangerousApproval(pending) {
  const caps = (pending && pending.capabilities) || [];
  return caps.some((cap) => DANGEROUS_CAPABILITIES.includes(cap));
}

/**
 * 面板空态文案。
 * @param {'stream'|'artifacts'|'preview'|'sessions'} panel
 * @returns {string}
 */
export function emptyStateText(panel) {
  switch (panel) {
    case 'stream': return '还没有对话。发一条消息开始，例如「把首页按钮改成主色」。';
    case 'artifacts': return '暂无产物。写入文件后这里会出现产物卡。';
    case 'preview': return '尚未打开预览。';
    default: return '暂无会话。点击「新建」开始。';
  }
}

/**
 * 状态点色调（会话列表）。
 * @param {'idle'|'running'|'error'|'deleted'} status
 * @returns {'ok'|'warn'|'danger'|'muted'}
 */
export function sessionTone(status) {
  if (status === 'running') return 'warn';
  if (status === 'error') return 'danger';
  if (status === 'idle') return 'ok';
  return 'muted';
}

/**
 * 预览 iframe 地址（`?v=<seq>` 强制刷新）。
 * @param {string} sessionId
 * @param {Record<string, any>|null} preview
 * @returns {string|null}
 */
export function previewSrc(sessionId, preview) {
  if (!sessionId || !preview || !preview.entry) return null;
  const version = Number(preview.lastRefreshSeq) || 0;
  return `/preview/${encodeURIComponent(sessionId)}/${preview.entry.split('/').map(encodeURIComponent).join('/')}?v=${version}`;
}
