/**
 * 控制台装配与事件分派。
 *
 * 分工：本文件只做 DOM 操作与 RPC 调用；所有"文案/状态映射"来自 `render.js`，
 * 所有"帧解析/投影"来自 `sse-client.js`（两者都是纯函数、可单测）。
 */

import {
  SseClient, applyFrame, artifactList, callList, connectionText, createProjection,
  firstPending, messageList,
} from './js/sse-client.js';
import {
  MODE_HINT, PHASE_LABEL, PREVIEW_MODE_LABEL, approvalMetaRows, argRows, badgeClass,
  decisionInfo, emptyStateText, errorText, formatBytes, formatTime, hostStatus,
  isDangerousApproval, isWriteBlocked, sessionTone, typeLabelBadge,
} from './js/render.js';

const MODES = ['DENY', 'PLAN', 'ASK', 'AUTO'];
const PREVIEW_MODES = ['INTERACT', 'PICK', 'DRAW'];

/** @type {{caps: any, sessions: any[], sessionId: string|null, projection: any,
 *   host: any, hostList: any[], conn: string, client: any, rpcSeq: number}} */
const state = {
  caps: null,
  sessions: [],
  sessionId: null,
  projection: createProjection(),
  host: null,
  hostList: [],
  conn: 'idle',
  client: null,
  rpcSeq: 0,
  stickBottom: true,
};

/**
 * @param {string} tag
 * @param {Record<string, any>=} props
 * @param {Array<Node|string>|string=} children
 * @returns {HTMLElement}
 */
function h(tag, props = {}, children = []) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (key === 'class') node.className = value;
    else if (key === 'text') node.textContent = String(value);
    else if (key === 'html') node.innerHTML = value; // 仅用于固定结构（无用户内容）
    else if (key.startsWith('on') && typeof value === 'function') node.addEventListener(key.slice(2), value);
    else if (value !== undefined && value !== null) node.setAttribute(key, String(value));
  }
  const list = Array.isArray(children) ? children : [children];
  for (const child of list) {
    if (child === null || child === undefined || child === '') continue;
    node.append(typeof child === 'string' ? document.createTextNode(child) : child);
  }
  return node;
}

const $ = (id) => document.getElementById(id);

/**
 * 调用 RPC，返回 `{ok, value, error}`（不抛异常，便于界面提示）。
 * @param {string} method
 * @param {Record<string, unknown>} args
 * @returns {Promise<{ok: boolean, value?: any, error?: any}>}
 */
async function rpc(method, args = {}) {
  state.rpcSeq += 1;
  const rpcId = `r-${state.rpcSeq}`;
  try {
    const response = await fetch('/v1/rpc', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({
        type: 'client-request', rpcId, method, payload: { args },
      }),
    });
    const body = await response.json();
    if (!response.ok) {
      return { ok: false, error: body.error || { code: 'biz.internal', message: '请求失败' } };
    }
    return body.result || { ok: false, error: { code: 'biz.internal', message: '空响应' } };
  } catch (error) {
    return {
      ok: false,
      error: { code: 'transport.upstream_unreachable', message: error instanceof Error ? error.message : '网络错误' },
    };
  }
}

/**
 * @param {string} message
 * @param {'warn'|'danger'} tone
 * @returns {void}
 */
function showBanner(message, tone = 'warn') {
  const banner = $('banner');
  banner.textContent = '';
  banner.append(h('span', { id: 'banner-text', text: message }));
  banner.append(h('button', {
    class: 'btn btn-ghost btn-sm',
    type: 'button',
    text: '知道了',
    onclick: () => { banner.hidden = true; },
  }));
  banner.dataset.tone = tone;
  banner.hidden = false;
}

/**
 * 顶栏：模式胶囊 / 主机下拉 / 连接状态。
 * @returns {void}
 */
function renderTopbar() {
  const modeWrap = $('mode-switch');
  modeWrap.textContent = '';
  const current = (state.projection.session && state.projection.session.mode) || 'ASK';
  for (const mode of MODES) {
    modeWrap.append(h('button', {
      type: 'button',
      text: mode,
      'aria-pressed': mode === current ? 'true' : 'false',
      title: MODE_HINT[mode],
      onclick: () => setMode(mode),
    }));
  }
  $('mode-hint').textContent = MODE_HINT[current] || '';

  const select = $('host-select');
  select.textContent = '';
  for (const host of state.hostList) {
    const status = hostStatus(host);
    select.append(h('option', {
      value: host.id,
      text: `${host.label} · ${status.label}`,
    }));
  }
  if (state.host) select.value = state.host.id;

  const conn = $('conn-state');
  conn.dataset.state = state.conn === 'open' ? 'open' : (state.conn === 'connecting' ? 'connecting' : (state.conn === 'closed' ? 'closed' : 'idle'));
  $('conn-text').textContent = connectionText(state.conn);

  const blocked = isWriteBlocked(state.host);
  $('send').disabled = blocked || !state.sessionId;
  $('prompt-input').disabled = blocked || !state.sessionId;
  const pModeWrap = $('preview-mode');
  pModeWrap.textContent = '';
  const previewMode = (state.projection.preview && state.projection.preview.mode) || 'INTERACT';
  for (const mode of PREVIEW_MODES) {
    pModeWrap.append(h('button', {
      type: 'button',
      text: PREVIEW_MODE_LABEL[mode],
      title: `预览交互模式：${PREVIEW_MODE_LABEL[mode]}`,
      'aria-pressed': mode === previewMode ? 'true' : 'false',
      onclick: () => setPreviewMode(mode),
    }));
  }
  const phase = (state.projection.preview && state.projection.preview.phase) || 'IDLE';
  const badge = $('phase-badge');
  badge.textContent = `${phase} · ${PHASE_LABEL[phase] || ''}`.trim();
  if (blocked) {
    badge.className = 'badge badge-warn';
  } else {
    badge.className = 'badge badge-muted';
  }
}

/**
 * 左栏会话列表（按主机分组）。
 * @returns {void}
 */
function renderSessions() {
  const list = $('session-list');
  list.textContent = '';
  if (state.sessions.length === 0) {
    list.append(h('li', { class: 'session-group', text: emptyStateText('sessions') }));
    $('session-foot').textContent = '';
    return;
  }
  const groups = new Map();
  for (const session of state.sessions) {
    const key = session.hostId || 'h_local';
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(session);
  }
  for (const [hostId, sessions] of groups) {
    const host = state.hostList.find((item) => item.id === hostId);
    list.append(h('li', { class: 'session-group', text: `${host ? host.label : hostId}` }));
    for (const session of sessions) {
      const tone = sessionTone(session.status);
      const item = h('li', {
        class: 'session-item',
        'aria-current': session.id === state.sessionId ? 'true' : 'false',
        onclick: () => selectSession(session.id),
      }, [
        h('i', { class: `dot tone-${tone}`, 'aria-hidden': 'true' }),
        h('span', { class: 'session-name', text: session.title || session.id }),
        h('span', { class: 'session-meta', text: `#${session.lastSeq || 0}` }),
      ]);
      list.append(item);
    }
  }
  $('session-foot').textContent = `${state.sessions.length} 个会话 · ${state.sessionId || '未选择'}`;
}

/**
 * 中栏对话流（消息 + 工具卡）。
 * @returns {void}
 */
function renderStream() {
  const stream = $('stream');
  // 是否"贴底"：初次渲染 / 用户本来就在底部时自动跟随；用户主动上滚则保持位置。
  const pinned = state.stickBottom !== false;
  stream.textContent = '';
  const messages = messageList(state.projection);
  const calls = callList(state.projection);
  if (messages.length === 0 && calls.length === 0) {
    stream.append(h('div', { class: 'empty-inline', text: emptyStateText('stream') }));
    return;
  }
  for (const message of messages) {
    const streaming = message.role === 'assistant' && !message.completedAt;
    const node = h('div', {
      class: `msg${streaming ? ' msg-streaming' : ''}`,
      'data-role': message.role || 'assistant',
    }, [
      h('span', { class: 'msg-role', text: `${(message.role || 'assistant').toUpperCase()} · ${formatTime(message.createdAt)}` }),
      h('div', { class: 'msg-body', text: message.text || '' }),
    ]);
    stream.append(node);
  }
  for (const call of calls) {
    const info = decisionInfo(call);
    const card = h('div', { class: 'card tool-card' }, [
      h('div', { class: 'card-head' }, [
        h('span', { class: 'chip-type', text: '工具' }),
        h('span', { class: 'card-title', text: call.toolName || '' }),
        h('span', { class: badgeClass(info.tone), text: info.label }),
        h('span', { class: 'spacer' }),
        h('span', { class: 'mono', text: call.durationMs ? `${call.durationMs}ms` : '' }),
      ]),
      (call.capabilities || []).length
        ? h('div', { class: 'card-head' }, (call.capabilities || []).map((cap) => h('span', { class: 'badge badge-muted', text: cap })))
        : null,
      (call.argsPreview && Object.keys(call.argsPreview).length)
        ? h('div', { class: 'card-args' }, argRows(call.argsPreview).map((row) => h('div', { class: 'card-arg' }, [
          h('span', { class: 'k', text: row.key }),
          h('span', { class: `v mono${row.long ? ' v-long' : ''}`, text: row.value }),
        ])))
        : null,
      h('div', { class: 'card-foot' }, [
        h('span', { text: info.note || '' }),
        h('span', { class: 'spacer' }),
        h('span', { class: 'mono', text: call.errorCode ? call.errorCode : (call.decision || '') }),
      ]),
    ]);
    stream.append(card);
  }
  for (const error of (state.projection.errors || []).slice(-3)) {
    stream.append(h('div', { class: 'card' }, [
      h('div', { class: 'card-head' }, [
        h('span', { class: 'badge badge-danger', text: '回合级错误' }),
        h('span', { class: 'card-title', text: error.code || '' }),
      ]),
      h('div', { class: 'card-path', text: errorText(error.code) }),
    ]));
  }
  if (pinned) {
    stream.scrollTop = stream.scrollHeight;
    state.stickBottom = true;
  }
}

/**
 * 右栏产物列表。
 * @returns {void}
 */
function renderArtifacts() {
  const listEl = $('artifact-list');
  listEl.textContent = '';
  const root = state.caps ? state.caps.features.limits : null;
  void root;
  const artifacts = artifactList(state.projection);
  $('artifact-root').textContent = artifacts.length ? `/${artifacts[0].project}` : '';
  if (artifacts.length === 0) {
    listEl.append(h('li', { class: 'artifact-item', text: emptyStateText('artifacts') }));
    return;
  }
  for (const artifact of artifacts) {
    const href = `${artifact.uri}?download=0`;
    listEl.append(h('li', { class: 'artifact-item' }, [
      h('span', { class: 'chip-type', text: typeLabelBadge(artifact.typeLabel) }),
      h('span', { class: 'artifact-name', text: `${artifact.project}/${artifact.fileName}` }),
      h('span', { class: 'artifact-size', text: formatBytes(artifact.sizeBytes) }),
      h('a', {
        class: 'linklike', href, target: '_blank', rel: 'noreferrer', text: '打开',
      }),
    ]));
  }
}

/**
 * 右栏预览 iframe（只改 `src`，不改 DOM 结构）。
 * @returns {void}
 */
function renderPreview() {
  const frame = $('preview-frame');
  const empty = $('preview-empty');
  const preview = state.projection.preview;
  if (!state.sessionId || !preview || !preview.entry) {
    frame.hidden = true;
    empty.hidden = false;
    empty.textContent = emptyStateText('preview');
    return;
  }
  const version = Number(preview.lastRefreshSeq) || 0;
  const src = `/preview/${encodeURIComponent(state.sessionId)}/${preview.entry
    .split('/').map((segment) => encodeURIComponent(segment)).join('/')}?v=${version}`;
  if (frame.getAttribute('src') !== src) frame.setAttribute('src', src);
  frame.hidden = false;
  empty.hidden = true;
}

/**
 * 审批弹层。
 * @returns {void}
 */
function renderApproval() {
  const modal = $('approval-modal');
  const pending = firstPending(state.projection);
  if (!pending) {
    if (modal.open) modal.close();
    return;
  }
  $('approval-tool').textContent = pending.toolName || '';
  $('approval-summary').textContent = pending.summary || '';
  const badge = $('approval-badge');
  if (isDangerousApproval(pending)) {
    badge.textContent = '危险能力 · 需要你的许可';
    badge.className = 'badge badge-danger';
  } else {
    badge.textContent = '需要你的许可';
    badge.className = 'badge badge-warn';
  }
  const meta = $('approval-meta');
  meta.textContent = '';
  for (const row of approvalMetaRows(pending)) {
    meta.append(h('dt', { text: row.key }));
    meta.append(h('dd', { text: row.value }));
  }
  if (!modal.open) modal.showModal();
}

/**
 * @returns {void}
 */
function renderAll() {
  renderTopbar();
  renderSessions();
  renderStream();
  renderArtifacts();
  renderPreview();
  renderApproval();
}

/**
 * @param {string} mode
 * @returns {Promise<void>}
 */
async function setMode(mode) {
  const result = await rpc('mode.set', { sessionId: state.sessionId, mode });
  if (!result.ok) {
    showBanner(errorText(result.error.code), 'danger');
    return;
  }
  state.projection = { ...state.projection, session: { ...(state.projection.session || {}), mode } };
  renderTopbar();
}

/**
 * @param {string} mode
 * @returns {Promise<void>}
 */
async function setPreviewMode(mode) {
  const result = await rpc('preview.setMode', { sessionId: state.sessionId, mode });
  if (!result.ok) {
    showBanner(errorText(result.error.code), 'danger');
    return;
  }
  state.projection = { ...state.projection, preview: result.value.preview };
  renderTopbar();
  renderPreview();
}

/**
 * 选择会话：拉快照 → 建 SSE。
 * @param {string} sessionId
 * @returns {Promise<void>}
 */
async function selectSession(sessionId) {
  if (state.client) state.client.close();
  state.sessionId = sessionId;
  state.projection = createProjection(sessionId);
  state.conn = 'idle';
  state.stickBottom = true;
  const result = await rpc('session.get', { sessionId, tail: 200 });
  if (result.ok) {
    state.projection = applyFrame(state.projection, {
      id: null,
      event: 'open',
      data: {
        sessionId, resumeFrom: 0, snapshot: {
          session: result.value.session,
          messages: result.value.messages,
          pending: result.value.pending,
          preview: result.value.preview,
          artifacts: result.value.artifacts,
          mode: result.value.mode,
        },
      },
    });
    state.projection.lastSeq = result.value.session.lastSeq || 0;
  } else {
    showBanner(errorText(result.error.code), 'danger');
  }
  $('chat-title').textContent = (state.projection.session && state.projection.session.title) || sessionId;
  $('chat-meta').textContent = `${sessionId} · ${state.projection.session ? state.projection.session.mode : ''}`;
  // 顶栏主机跟随当前会话：主机降级时这里会立刻变成"降级 + 横幅 + 写入口禁用"。
  await loadCapabilities();
  const sessionHostId = state.projection.session && state.projection.session.hostId;
  const sessionHost = state.hostList.find((item) => item.id === sessionHostId);
  if (sessionHost) state.host = sessionHost;
  syncHostState();
  state.client = new SseClient({
    url: `/v1/events?sessionId=${encodeURIComponent(sessionId)}`,
    lastEventId: state.projection.lastSeq,
    onStatus: (status) => {
      state.conn = status;
      renderTopbar();
    },
    onFrame: (frame) => {
      state.projection = applyFrame(state.projection, frame);
      if (frame.event === 'item' && frame.data && frame.data.type === 'end') {
        // 回合结束：把状态刷成 idle
        refreshSessions();
      }
      try {
        renderAll();
      } catch (error) {
        // 渲染异常不应静默：控制台必须把问题暴露出来，否则界面会"卡住却显示已连接"。
        showBanner(`渲染失败：${error instanceof Error ? error.message : String(error)}`, 'danger');
      }
    },
  });
  state.client.connect();
  renderAll();
}

/**
 * @returns {Promise<void>}
 */
async function refreshSessions() {
  const result = await rpc('session.list', {});
  if (result.ok) {
    state.sessions = result.value.sessions;
    renderSessions();
  }
}

/**
 * @returns {Promise<void>}
 */
async function loadCapabilities() {
  const response = await fetch('/v1/capabilities');
  const body = await response.json();
  if (!body.ok) {
    showBanner('能力清单加载失败', 'danger');
    return;
  }
  state.caps = body.value;
  state.hostList = body.value.hosts;
  state.host = state.hostList.find((host) => host.id === 'h_local') || state.hostList[0] || null;
  syncHostState();
}

/**
 * 主机状态 → 横幅 + 写入口禁用（顶栏 / 输入框 / 会话切换共用同一份判定）。
 * @returns {void}
 */
function syncHostState() {
  if (state.host && isWriteBlocked(state.host)) {
    const info = hostStatus(state.host);
    showBanner(`主机「${state.host.label}」${info.label}：写入类操作已禁用，点「重连」可重试`, 'warn');
  } else {
    const banner = $('banner');
    if (banner.dataset.tone === 'warn') banner.hidden = true;
  }
  renderTopbar();
}

/**
 * @param {string} hostId
 * @returns {Promise<void>}
 */
async function selectHost(hostId) {
  const result = await rpc('host.select', { hostId });
  if (!result.ok) {
    showBanner(errorText(result.error.code), 'danger');
    return;
  }
  state.host = result.value.host;
  const index = state.hostList.findIndex((host) => host.id === state.host.id);
  if (index >= 0) state.hostList[index] = state.host;
  syncHostState();
}

/**
 * 审批决策。
 * @param {'allow_once'|'allow_prefix'|'deny'} decision
 * @returns {Promise<void>}
 */
async function respondApproval(decision) {
  const pending = firstPending(state.projection);
  if (!pending) return;
  const result = await rpc('approval.respond', {
    sessionId: state.sessionId, pendingId: pending.id, decision,
  });
  if (!result.ok) showBanner(errorText(result.error.code), 'danger');
  const modal = $('approval-modal');
  if (modal.open) modal.close();
}

/**
 * @returns {Promise<void>}
 */
async function sendPrompt() {
  const input = $('prompt-input');
  const text = input.value.trim();
  if (!text || !state.sessionId) return;
  input.value = '';
  const result = await rpc('prompt.send', { sessionId: state.sessionId, text });
  if (!result.ok) {
    showBanner(errorText(result.error.code), 'danger');
    return;
  }
  refreshSessions();
}

/**
 * @returns {Promise<void>}
 */
async function createSession() {
  const result = await rpc('session.create', { title: '新会话' });
  if (!result.ok) {
    showBanner(errorText(result.error.code), 'danger');
    return;
  }
  await refreshSessions();
  await selectSession(result.value.session.id);
}

/**
 * @returns {void}
 */
function wireEvents() {
  $('stream').addEventListener('scroll', () => {
    const stream = $('stream');
    // 距底部 < 40px 视为"贴底"，新消息继续自动跟随；否则尊重用户当前位置。
    state.stickBottom = stream.scrollHeight - stream.scrollTop - stream.clientHeight < 40;
  });
  $('composer').addEventListener('submit', (event) => {
    event.preventDefault();
    sendPrompt();
  });
  $('prompt-input').addEventListener('keydown', (event) => {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault();
      sendPrompt();
    }
  });
  $('new-session').addEventListener('click', () => createSession());
  $('host-select').addEventListener('change', (event) => selectHost(event.target.value));
  $('reconnect').addEventListener('click', () => {
    if (state.sessionId) selectSession(state.sessionId);
  });
  $('approval-once').addEventListener('click', () => respondApproval('allow_once'));
  $('approval-prefix').addEventListener('click', () => respondApproval('allow_prefix'));
  $('approval-deny').addEventListener('click', () => respondApproval('deny'));
}

/**
 * 启动。
 * @returns {Promise<void>}
 */
async function boot() {
  wireEvents();
  await loadCapabilities();
  await refreshSessions();
  if (state.sessions.length > 0) {
    await selectSession(state.sessions[0].id);
  } else {
    renderAll();
  }
}

// 任何未捕获的脚本异常都上横幅（否则界面会静默冻结，最难排查）。
window.addEventListener('error', (event) => {
  showBanner(`脚本错误：${event.message || '未知错误'}`, 'danger');
});
window.addEventListener('unhandledrejection', (event) => {
  const reason = event.reason;
  showBanner(`未处理的异常：${reason instanceof Error ? reason.message : String(reason)}`, 'danger');
});

boot().catch((error) => {
  showBanner(`控制台启动失败：${error instanceof Error ? error.message : String(error)}`, 'danger');
});
