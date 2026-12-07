/**
 * SSE 端点：`Last-Event-ID` 解析、心跳、连接生命周期。
 *
 * 首帧恒为 `open`（**不带** `id:`），携带 `resumeFrom` 与快照；
 * 随后只推 `seq > resumeFrom` 的帧（严格不重发）。
 */

import { fail, ROUTE_NOT_FOUND, toHttpStatus, toRpcError } from '../core/errors.mjs';

/** 心跳间隔（毫秒），与 `capabilities.features.events.heartbeatMs` 一致。 */
export const DEFAULT_HEARTBEAT_MS = 15000;

/**
 * @param {import('node:http').ServerResponse} res
 * @param {number} status
 * @param {unknown} body
 * @returns {void}
 */
function sendJson(res, status, body) {
  const text = JSON.stringify(body);
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': Buffer.byteLength(text),
    'cache-control': 'no-store',
    'x-content-type-options': 'nosniff',
  });
  res.end(text);
}

/**
 * 挂载 SSE 连接（请求已到达、响应尚未写出）。
 * @param {import('node:http').IncomingMessage} req
 * @param {import('node:http').ServerResponse} res
 * @param {Record<string, any>} ctx
 * @returns {void}
 */
export function mountSse(req, res, ctx) {
  let url;
  try {
    url = new URL(req.url || '/', 'http://127.0.0.1');
  } catch {
    sendJson(res, 400, { error: toRpcError(fail('transport.bad_request', '事件流地址不合法')) });
    return;
  }
  const sessionId = url.searchParams.get('sessionId');
  if (!sessionId) {
    sendJson(res, 400, { error: toRpcError(fail('transport.bad_request', '缺少 sessionId')) });
    return;
  }
  if (!ctx.sessions.has(sessionId)) {
    sendJson(res, 404, { error: toRpcError(fail('biz.not_found', `会话不存在：${sessionId}`)) });
    return;
  }
  const header = req.headers['last-event-id'];
  const queryCursor = url.searchParams.get('lastEventId');
  const raw = header !== undefined ? header : queryCursor;
  let resumeFrom = 0;
  if (raw !== undefined && raw !== null && String(raw).trim() !== '') {
    const parsed = Number.parseInt(String(raw), 10);
    if (Number.isFinite(parsed) && parsed >= 0) resumeFrom = parsed;
  }

  res.writeHead(200, {
    'content-type': 'text/event-stream; charset=utf-8',
    'cache-control': 'no-store, no-cache, must-revalidate',
    connection: 'keep-alive',
    'x-accel-buffering': 'no',
    'x-content-type-options': 'nosniff',
  });
  if (typeof res.flushHeaders === 'function') res.flushHeaders();

  // 首帧：open（无 id:，不推进客户端 Last-Event-ID）
  res.write(ctx.bus.encode({
    type: 'open',
    sessionId,
    resumeFrom,
    snapshot: ctx.bus.snapshot(sessionId),
  }));

  let closed = false;
  const unsubscribe = ctx.bus.subscribe(sessionId, resumeFrom, (frame) => {
    if (closed) return;
    res.write(ctx.bus.encode(frame));
  });

  const heartbeatMs = Math.max(1000, Number(ctx.config.heartbeatMs) || DEFAULT_HEARTBEAT_MS);
  const heartbeat = setInterval(() => {
    if (closed) return;
    // 注释行不占 seq
    res.write(': ping\n\n');
  }, heartbeatMs);
  if (typeof heartbeat.unref === 'function') heartbeat.unref();

  const cleanup = () => {
    if (closed) return;
    closed = true;
    clearInterval(heartbeat);
    unsubscribe();
    try {
      res.end();
    } catch {
      /* 连接已断 */
    }
  };
  req.on('close', cleanup);
  req.on('error', cleanup);
  res.on('close', cleanup);
  res.on('error', cleanup);
}

/** 透传：SSE 层不额外定义错误码。 */
export { toHttpStatus, ROUTE_NOT_FOUND };
