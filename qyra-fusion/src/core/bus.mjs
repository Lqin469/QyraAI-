/**
 * 事件总线：每会话单调 `seq` 分配、环形缓冲、订阅/退订、`Last-Event-ID` 回放、SSE 帧编码。
 *
 * 三条硬规则（架构 §3.4）：
 * 1. `seq` 每会话单调、无空洞、从 1 开始；先落 `events.jsonl` 再投递到订阅者。
 * 2. `Last-Event-ID: N` ⇒ 只重放 `seq > N`；缓冲不覆盖时回落到 JSONL 顺序扫描。
 * 3. `open` 帧不带 `id:`，因此不推进客户端游标。
 */

/**
 * @typedef {{
 *   seq: number, sessionId: string, type: 'item'|'end'|'cancel'|'error',
 *   itemType?: string, payload?: Record<string, unknown>,
 *   turnId?: string|null, at?: string
 * }} Frame
 */

/**
 * @typedef {{
 *   session: Record<string, unknown>|null, messages: unknown[],
 *   pending: unknown[], preview: unknown, artifacts: unknown[],
 *   mode: string|null
 * }} Snapshot
 */

/**
 * @typedef {{
 *   persist?: ((sessionId: string, frame: Frame) => Promise<void>|void)|null,
 *   loadFrames?: ((sessionId: string) => Frame[])|null,
 *   bufferSize?: number, now?: () => number,
 *   snapshotProvider?: ((sessionId: string) => Snapshot)|null
 * }} EventBusOptions
 */

const DEFAULT_SNAPSHOT = Object.freeze({
  session: null, messages: [], pending: [], preview: null, artifacts: [], mode: null,
});

export class EventBus {
  /**
   * @param {EventBusOptions=} options
   */
  constructor(options = {}) {
    this.persist = typeof options.persist === 'function' ? options.persist : null;
    this.loadFrames = typeof options.loadFrames === 'function' ? options.loadFrames : null;
    this.bufferSize = Math.max(16, Number(options.bufferSize) || 2000);
    this.now = typeof options.now === 'function' ? options.now : Date.now;
    this.snapshotProvider = typeof options.snapshotProvider === 'function'
      ? options.snapshotProvider
      : null;
    /**
     * @type {Map<string, {frames: Frame[], seq: number, subs: Set<(f: Frame) => void>,
     *   chain: Promise<unknown>, closed: boolean}>}
     */
    this.sessions = new Map();
  }

  /**
   * @param {string} sessionId
   * @returns {{frames: Frame[], seq: number, subs: Set<(f: Frame) => void>,
   *   chain: Promise<unknown>, closed: boolean}}
   */
  _state(sessionId) {
    let state = this.sessions.get(sessionId);
    if (!state) {
      state = {
        frames: [], seq: 0, subs: new Set(), chain: Promise.resolve(), closed: false,
      };
      this.sessions.set(sessionId, state);
    }
    return state;
  }

  /**
   * 启动时用 `events.jsonl` 重建内存态（含 `seq` 游标与环形缓冲）。
   * @param {string} sessionId
   * @param {Frame[]} frames
   * @returns {number} 恢复后的 `lastSeq`
   */
  hydrate(sessionId, frames) {
    const state = this._state(sessionId);
    const sorted = [...frames].sort((a, b) => a.seq - b.seq);
    state.frames = sorted.slice(-this.bufferSize);
    state.seq = sorted.length ? sorted[sorted.length - 1].seq : 0;
    return state.seq;
  }

  /**
   * 当前 `lastSeq`。
   * @param {string} sessionId
   * @returns {number}
   */
  lastSeq(sessionId) {
    return this._state(sessionId).seq;
  }

  /**
   * 追加一帧：分配 `seq` → （可选）用工厂按 `seq` 生成 payload → 落盘（await）→ 入缓冲 → 广播。
   *
   * `payloadFactory` 存在的意义：有些 payload 必须**知道自己那一帧的 `seq`**
   * （如 `artifact.created.seq`、`tool.call.pendingId`），而 `seq` 只能在链内分配；
   * 先分配再生成、最后落盘广播，才不会有"事后回填 → 已发出去的帧里还是旧值"。
   * @param {string} sessionId
   * @param {Omit<Frame, 'seq'|'sessionId'|'payload'> & {seq?: number,
   *   payload?: Record<string, unknown>|null}} frame
   * @param {((seq: number) => Record<string, unknown>)|null=} payloadFactory
   * @returns {Promise<Frame>}
   */
  append(sessionId, frame, payloadFactory = null) {
    const state = this._state(sessionId);
    const run = state.chain.then(async () => {
      const seq = state.seq + 1;
      const payload = typeof payloadFactory === 'function'
        ? payloadFactory(seq)
        : frame.payload;
      /** @type {Frame} */
      const out = {
        ...frame,
        payload,
        seq,
        sessionId,
        at: frame.at || new Date(this.now()).toISOString(),
      };
      state.seq = seq;
      if (this.persist) await this.persist(sessionId, out);
      state.frames.push(out);
      if (state.frames.length > this.bufferSize) {
        state.frames.splice(0, state.frames.length - this.bufferSize);
      }
      for (const subscriber of [...state.subs]) {
        try {
          subscriber(out);
        } catch {
          /* 单个订阅者异常不影响其它订阅者 */
        }
      }
      return out;
    });
    state.chain = run.then(() => undefined, () => undefined);
    return run;
  }

  /**
   * 订阅：先同步回放 `seq > fromSeq`，再挂实时回调（避免 replay 与 live 之间出现空洞）。
   * @param {string} sessionId
   * @param {number|null} fromSeq
   * @param {(frame: Frame) => void} callback
   * @returns {() => void} unsubscribe
   */
  subscribe(sessionId, fromSeq, callback) {
    const state = this._state(sessionId);
    const from = Number.isFinite(Number(fromSeq)) ? Number(fromSeq) : 0;
    for (const frame of this.replay(sessionId, from)) {
      callback(frame);
    }
    state.subs.add(callback);
    return () => {
      state.subs.delete(callback);
    };
  }

  /**
   * 快照（由装配层注入的 provider 提供，缺省返回空骨架）。
   * @param {string} sessionId
   * @returns {Snapshot}
   */
  snapshot(sessionId) {
    if (this.snapshotProvider) return this.snapshotProvider(sessionId);
    return { ...DEFAULT_SNAPSHOT, session: null };
  }

  /**
   * 只返回 `seq > fromSeq` 的帧。缓冲覆盖不足时回落到 JSONL。
   * @param {string} sessionId
   * @param {number=} fromSeq
   * @returns {Frame[]}
   */
  replay(sessionId, fromSeq = 0) {
    const state = this._state(sessionId);
    const from = Number(fromSeq) || 0;
    const buffered = state.frames.filter((frame) => frame.seq > from);
    const covered = state.frames.length > 0 && state.frames[0].seq <= from + 1;
    if (covered || !this.loadFrames) return buffered;
    return this.loadFrames(sessionId).filter((frame) => frame.seq > from);
  }

  /**
   * SSE 帧编码。`open` 帧**不带** `id:`（D4）。
   * @param {Frame|{type: 'open', sessionId: string, resumeFrom?: number|null, snapshot?: Snapshot}} frame
   * @returns {string}
   */
  encode(frame) {
    if (!frame || typeof frame !== 'object') return '';
    if (frame.type === 'open') {
      const data = {
        sessionId: frame.sessionId,
        resumeFrom: Number.isFinite(Number(frame.resumeFrom)) ? Number(frame.resumeFrom) : null,
        snapshot: frame.snapshot || this.snapshot(frame.sessionId),
      };
      return `event: open\nretry: 2000\ndata: ${JSON.stringify(data)}\n\n`;
    }
    const data = {
      seq: frame.seq,
      sessionId: frame.sessionId,
      type: frame.itemType || frame.type,
      payload: frame.payload || {},
    };
    if (frame.turnId) data.turnId = frame.turnId;
    if (frame.at) data.at = frame.at;
    return `id: ${frame.seq}\nevent: ${frame.type}\ndata: ${JSON.stringify(data)}\n\n`;
  }

  /**
   * 会话关闭：通知订阅者并清空内存态。
   * @param {string} sessionId
   * @returns {void}
   */
  closeSession(sessionId) {
    const state = this.sessions.get(sessionId);
    if (!state) return;
    state.closed = true;
    for (const subscriber of [...state.subs]) {
      try {
        subscriber({
          seq: state.seq,
          sessionId,
          type: 'error',
          payload: { code: 'transport.stream_closed', message: '事件流已断开', retryable: true },
        });
      } catch {
        /* 忽略 */
      }
    }
    state.subs.clear();
    this.sessions.delete(sessionId);
  }
}
