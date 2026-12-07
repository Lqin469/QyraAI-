/**
 * SSE 客户端（浏览器 + 测试共用）：帧解析、`Last-Event-ID` 游标、以 `seq` 为键的
 * ADD-only 投影、`open` 快照覆盖、断线状态。
 *
 * 三条保证（架构 §5.2）：
 * 1. 服务端 `replay` 严格 `seq > fromSeq`；
 * 2. `open` 帧没有 `id:`，因此**不推进**客户端游标；
 * 3. 客户端投影对同一 `seq` 幂等（重发也不重复）。
 */

/**
 * @typedef {{id: number|null, event: string|null, data: any, retry: number|null}} SseFrame
 */

/**
 * 解析 SSE 文本块。返回已完整的帧与残留缓冲。
 * @param {string} buffer
 * @param {string} chunk
 * @returns {{frames: SseFrame[], buffer: string}}
 */
export function parseSseFrames(buffer, chunk) {
  const text = `${buffer}${chunk}`.replace(/\r\n/g, '\n');
  const frames = [];
  let rest = text;
  for (;;) {
    const index = rest.indexOf('\n\n');
    if (index === -1) break;
    const block = rest.slice(0, index);
    rest = rest.slice(index + 2);
    const frame = parseBlock(block);
    if (frame) frames.push(frame);
  }
  return { frames, buffer: rest };
}

/**
 * @param {string} block
 * @returns {SseFrame|null}
 */
function parseBlock(block) {
  if (!block || !block.trim()) return null;
  let id = null;
  let event = null;
  let retry = null;
  const dataLines = [];
  for (const rawLine of block.split('\n')) {
    const line = rawLine.trimEnd();
    if (!line || line.startsWith(':')) continue;
    const space = line.indexOf(':');
    const field = space === -1 ? line : line.slice(0, space);
    let value = space === -1 ? '' : line.slice(space + 1);
    if (value.startsWith(' ')) value = value.slice(1);
    if (field === 'id') {
      const parsed = Number.parseInt(value, 10);
      if (Number.isFinite(parsed)) id = parsed;
    } else if (field === 'event') {
      event = value || null;
    } else if (field === 'retry') {
      const parsed = Number.parseInt(value, 10);
      if (Number.isFinite(parsed)) retry = parsed;
    } else if (field === 'data') {
      dataLines.push(value);
    }
  }
  if (event === null && dataLines.length === 0) return null;
  let data = null;
  if (dataLines.length > 0) {
    const raw = dataLines.join('\n');
    try {
      data = JSON.parse(raw);
    } catch {
      data = raw;
    }
  }
  return {
    id, event, data, retry,
  };
}

/**
 * 初始投影。
 * @param {string|null=} sessionId
 * @returns {Record<string, any>}
 */
export function createProjection(sessionId = null) {
  return {
    sessionId,
    lastSeq: 0,
    mode: 'ASK',
    session: null,
    messages: {},
    messageOrder: [],
    calls: {},
    callOrder: [],
    pending: {},
    artifacts: {},
    artifactOrder: [],
    preview: null,
    hostState: null,
    turn: { id: null, status: 'idle' },
    errors: [],
    sawData: false,
  };
}

/**
 * @param {Record<string, any>} state
 * @param {string} key
 * @param {string} id
 * @param {Record<string, any>} value
 * @returns {{map: Record<string, any>, order: string[]}}
 */
function upsert(state, key, id, value) {
  const map = { ...(state[key] || {}), [id]: value };
  const orderKey = key === 'messages' ? 'messageOrder' : (key === 'calls' ? 'callOrder' : 'artifactOrder');
  const order = state[orderKey] ? state[orderKey].slice() : [];
  if (!order.includes(id)) order.push(id);
  return { map, order, orderKey };
}

/**
 * 应用一帧（纯函数：不修改入参）。
 * @param {Record<string, any>} state
 * @param {SseFrame} frame
 * @returns {Record<string, any>}
 */
export function applyFrame(state, frame) {
  if (!frame || !frame.event) return state;
  if (frame.event === 'open') {
    const snapshot = (frame.data && frame.data.snapshot) || {};
    const messages = {};
    const messageOrder = [];
    for (const message of snapshot.messages || []) {
      messages[message.messageId] = message;
      messageOrder.push(message.messageId);
    }
    const pending = {};
    for (const item of snapshot.pending || []) pending[item.id] = item;
    const artifacts = {};
    const artifactOrder = [];
    for (const artifact of snapshot.artifacts || []) {
      artifacts[artifact.id] = artifact;
      artifactOrder.push(artifact.id);
    }
    const resumeFrom = Number(frame.data && frame.data.resumeFrom);
    return {
      ...state,
      sessionId: (frame.data && frame.data.sessionId) || state.sessionId,
      session: snapshot.session || state.session,
      mode: snapshot.mode || (snapshot.session && snapshot.session.mode) || state.mode,
      messages,
      messageOrder,
      pending,
      artifacts,
      artifactOrder,
      preview: snapshot.preview || state.preview,
      // open 帧不推进游标：只在服务端告知更大的 resumeFrom 时同步（回填游标，不改语义）
      lastSeq: Number.isFinite(resumeFrom) ? Math.max(state.lastSeq, resumeFrom) : state.lastSeq,
    };
  }
  const data = frame.data || {};
  const seq = Number(data.seq);
  if (!Number.isFinite(seq)) return state;
  if (seq <= state.lastSeq) return state; // 幂等去重（重发不重复）
  /** @type {Record<string, any>} */
  const next = {
    ...state, lastSeq: seq, sawData: true,
  };
  const type = data.type || frame.event;
  const payload = data.payload || {};
  switch (type) {
    case 'message.created': {
      const id = String(payload.messageId || '');
      if (!id) break;
      const { map, order, orderKey } = upsert(next, 'messages', id, {
        messageId: id,
        role: payload.role || 'assistant',
        text: String(payload.text || ''),
        revision: 1,
        turnId: data.turnId || null,
        createdAt: payload.at || data.at,
        completedAt: null,
      });
      next.messages = map;
      next[orderKey] = order;
      if (payload.role === 'assistant') next.turn = { id: data.turnId || null, status: 'running' };
      break;
    }
    case 'message.delta': {
      const id = String(payload.messageId || '');
      const previous = next.messages[id];
      next.messages = {
        ...next.messages,
        [id]: {
          ...(previous || {
            messageId: id, role: 'assistant', text: '', createdAt: data.at,
          }),
          text: String((previous && previous.text) || '') + String(payload.chunk || ''),
          revision: Number(payload.revision) || ((previous && previous.revision) || 1),
        },
      };
      if (!next.messageOrder.includes(id)) next.messageOrder = [...next.messageOrder, id];
      break;
    }
    case 'message.completed': {
      const id = String(payload.messageId || '');
      const previous = next.messages[id];
      if (previous) {
        next.messages = {
          ...next.messages,
          [id]: {
            ...previous,
            completedAt: data.at || payload.at || previous.completedAt || new Date().toISOString(),
            revision: Number(payload.revision) || previous.revision,
          },
        };
      }
      break;
    }
    case 'tool.call': {
      const id = String(payload.callId || '');
      if (!id) break;
      const { map, order, orderKey } = upsert(next, 'calls', id, { ...payload, status: 'running' });
      next.calls = map;
      next[orderKey] = order;
      break;
    }
    case 'tool.result': {
      const id = String(payload.callId || '');
      if (!id) break;
      const previous = next.calls[id] || { callId: id };
      next.calls = {
        ...next.calls,
        [id]: {
          ...previous,
          status: payload.status || 'ok',
          summary: payload.summary || previous.summary,
          errorCode: payload.errorCode || null,
          durationMs: payload.durationMs || 0,
        },
      };
      if (!next.callOrder.includes(id)) next.callOrder = [...next.callOrder, id];
      break;
    }
    case 'approval.requested': {
      const id = String(payload.id || '');
      if (!id) break;
      next.pending = { ...next.pending, [id]: payload };
      break;
    }
    case 'approval.resolved': {
      const id = String(payload.pendingId || '');
      if (!id) break;
      const pending = { ...next.pending };
      delete pending[id];
      next.pending = pending;
      break;
    }
    case 'artifact.created': {
      const id = String(payload.id || '');
      if (!id) break;
      const { map, order, orderKey } = upsert(next, 'artifacts', id, payload);
      next.artifacts = map;
      next[orderKey] = order;
      break;
    }
    case 'preview.phase': {
      next.preview = { ...(next.preview || {}), phase: payload.to, updatedAt: data.at };
      break;
    }
    case 'preview.mode': {
      next.preview = { ...(next.preview || {}), mode: payload.to, updatedAt: data.at };
      break;
    }
    case 'preview.refresh': {
      next.preview = {
        ...(next.preview || {}),
        entry: payload.entry || payload.path || (next.preview && next.preview.entry),
        lastRefreshSeq: seq,
        updatedAt: data.at,
        merged: payload.merged || 1,
      };
      break;
    }
    case 'host.state': {
      next.hostState = { hostId: payload.hostId, state: payload.to, from: payload.from };
      break;
    }
    case 'plugin.view': {
      next.pluginView = payload;
      break;
    }
    case 'end': {
      next.turn = { id: data.turnId || next.turn.id, status: 'idle', reason: payload.reason };
      break;
    }
    case 'cancel': {
      next.turn = { id: data.turnId || next.turn.id, status: 'idle', reason: payload.reason || 'cancelled' };
      break;
    }
    case 'error': {
      next.errors = [...next.errors, payload].slice(-20);
      break;
    }
    default:
      break;
  }
  return next;
}

/**
 * 当前待审批项（按创建顺序第一条）。
 * @param {Record<string, any>} state
 * @returns {Record<string, any>|null}
 */
export function firstPending(state) {
  const ids = Object.keys((state && state.pending) || {});
  if (ids.length === 0) return null;
  return state.pending[ids[ids.length - 1]] || null;
}

/**
 * 有序消息列表。
 * @param {Record<string, any>} state
 * @returns {Array<Record<string, any>>}
 */
export function messageList(state) {
  if (!state) return [];
  return (state.messageOrder || []).map((id) => state.messages[id]).filter(Boolean);
}

/**
 * 有序工具卡列表。
 * @param {Record<string, any>} state
 * @returns {Array<Record<string, any>>}
 */
export function callList(state) {
  if (!state) return [];
  return (state.callOrder || []).map((id) => state.calls[id]).filter(Boolean);
}

/**
 * 有序产物列表（新→旧）。
 * @param {Record<string, any>} state
 * @returns {Array<Record<string, any>>}
 */
export function artifactList(state) {
  if (!state) return [];
  return (state.artifactOrder || []).map((id) => state.artifacts[id]).filter(Boolean).slice().reverse();
}

/**
 * 连接状态 → 中文文案。
 * @param {'idle'|'connecting'|'open'|'closed'} status
 * @returns {string}
 */
export function connectionText(status) {
  switch (status) {
    case 'open': return '已连接';
    case 'connecting': return '连接中';
    case 'closed': return '已断开';
    default: return '未连接';
  }
}

/**
 * SSE 客户端：用 `fetch` + `ReadableStream` 读流，而不是 `EventSource`。
 *
 * 为什么不用 `EventSource`：浏览器实现把"命名帧派发 / 重连 / 游标"都封装成黑箱，
 * 复现问题时既看不到帧也接管不了重连；`fetch` 流则把字节流交给我们自己的
 * `parseSseFrames`（与单测同一份实现），重连与 `Last-Event-ID` 也由内核契约显式控制。
 * 断线退避重连，续传游标只用 `seq`（`open` 帧不推进游标，因此天然幂等）。
 */
export class SseClient {
  /**
   * @param {{url: string, onFrame?: Function, onStatus?: Function,
   *   fetchImpl?: Function, lastEventId?: number|null, retryMs?: number}} options
   */
  constructor(options) {
    this.url = options.url;
    this.onFrame = options.onFrame || (() => {});
    this.onStatus = options.onStatus || (() => {});
    this.fetchImpl = options.fetchImpl || ((input, init) => fetch(input, init));
    this.lastEventId = Number.isFinite(Number(options.lastEventId)) ? Number(options.lastEventId) : 0;
    this.retryMs = Number.isFinite(Number(options.retryMs)) ? Math.max(50, Number(options.retryMs)) : 1000;
    this.controller = null;
    this.generation = 0;
    this.buffer = '';
    this.attempted = false;
  }

  /**
   * 建立连接（含自动重连；`close()` 可中止）。
   * @returns {void}
   */
  connect() {
    this.close();
    this.generation += 1;
    const generation = this.generation;
    this.attempted = false;
    this.onStatus('connecting');
    this._loop(generation);
  }

  /**
   * 读流主循环：正常结束/异常都走同一退避重连路径。
   * @param {number} generation
   * @returns {Promise<void>}
   */
  async _loop(generation) {
    while (generation === this.generation) {
      try {
        // eslint-disable-next-line no-await-in-loop
        await this._pump(generation);
      } catch (error) {
        if (generation !== this.generation) return;
        this.onStatus('closed');
        void error;
      }
      if (generation !== this.generation) return;
      // 退避重连（游标仍在，续传不重复）
      // eslint-disable-next-line no-await-in-loop
      await sleep(this.retryMs);
      if (generation !== this.generation) return;
      this.onStatus('connecting');
    }
  }

  /**
   * 单次连接：读到 `done` 或抛错即返回。
   * @param {number} generation
   * @returns {Promise<void>}
   */
  async _pump(generation) {
    const controller = new AbortController();
    this.controller = controller;
    const cursor = this.lastEventId > 0
      ? `${this.url}${this.url.includes('?') ? '&' : '?'}lastEventId=${this.lastEventId}`
      : this.url;
    const response = await this.fetchImpl(cursor, {
      method: 'GET',
      headers: {
        accept: 'text/event-stream',
        'cache-control': 'no-cache',
        'last-event-id': String(this.lastEventId),
      },
      signal: controller.signal,
      cache: 'no-store',
    });
    if (!response.ok || !response.body) {
      throw new Error(`事件流不可用：HTTP ${response.status}`);
    }
    if (generation !== this.generation) {
      controller.abort();
      return;
    }
    this.attempted = true;
    this.onStatus('open');
    this.buffer = '';
    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    for (;;) {
      // eslint-disable-next-line no-await-in-loop
      const { value, done } = await reader.read();
      if (done) break;
      const parsed = parseSseFrames(this.buffer, decoder.decode(value, { stream: true }));
      this.buffer = parsed.buffer;
      for (const frame of parsed.frames) this._dispatch(frame);
      if (generation !== this.generation) {
        reader.cancel().catch(() => {});
        return;
      }
    }
  }

  /**
   * 派发一帧：先推进游标（`open` 帧没有 id，不推进），再交给上层。
   * @param {SseFrame} frame
   * @returns {void}
   */
  _dispatch(frame) {
    if (frame.id !== null && frame.id > this.lastEventId) this.lastEventId = frame.id;
    if (frame.event === 'open') {
      const resumeFrom = Number(frame.data && frame.data.resumeFrom);
      if (Number.isFinite(resumeFrom) && resumeFrom > this.lastEventId) this.lastEventId = resumeFrom;
    }
    this.onFrame(frame);
  }

  /**
   * 中止连接（不会自动重连）。
   * @returns {void}
   */
  close() {
    this.generation += 1;
    if (this.controller) {
      try {
        this.controller.abort();
      } catch {
        /* 忽略 */
      }
    }
    this.controller = null;
    this.buffer = '';
  }
}

/**
 * @param {number} ms
 * @returns {Promise<void>}
 */
function sleep(ms) {
  return new Promise((resolve) => { setTimeout(resolve, ms); });
}
