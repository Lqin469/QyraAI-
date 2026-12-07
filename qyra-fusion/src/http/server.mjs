/**
 * `node:http` 建服、路由表、静态资源、产物 raw、预览绑定目录、CSP、优雅关闭。
 *
 * 传输层：只有畸形请求 400、未知路由 404（`route-not-found`）、载荷过大 413；
 * 其余业务失败一律 200 + `result.ok:false`。
 */

import http from 'node:http';
import fsp from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  AppError, ROUTE_NOT_FOUND, fail, toHttpStatus, toRpcError,
} from '../core/errors.mjs';
import { buildCapabilities, buildHealth, invoke } from '../kernel/rpc.mjs';
import { mountSse } from './sse.mjs';

/** 项目根（`src/http/server.mjs` → 上三级）。 */
export const PROJECT_ROOT = path.resolve(fileURLToPath(import.meta.url), '..', '..', '..');

/** 控制台静态资源根。 */
export const PUBLIC_ROOT = path.join(PROJECT_ROOT, 'public');

/** 控制台 CSP：只允许同源。 */
export const CSP_CONSOLE = "default-src 'self'; connect-src 'self'; img-src 'self' data: blob:; "
  + "style-src 'self' 'unsafe-inline'; script-src 'self'; object-src 'none'; base-uri 'none'; form-action 'none'";

/** 预览 CSP：允许 inline script/style，**禁一切远程**（Q4）。 */
export const CSP_PREVIEW = "default-src 'self' data: blob:; script-src 'self' 'unsafe-inline'; "
  + "style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'none'; "
  + "frame-src 'none'; object-src 'none'; base-uri 'none'; form-action 'none'";

/** 插件视图 CSP：同预览但**不允许** inline script（插件带自己的 js 文件）。 */
export const CSP_PLUGIN = "default-src 'self' data: blob:; script-src 'self'; "
  + "style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'none'; "
  + "frame-src 'none'; object-src 'none'; base-uri 'none'; form-action 'none'";

/** 扩展名 → MIME（静态资源与预览共用）。 */
const MIME = Object.freeze({
  html: 'text/html; charset=utf-8',
  htm: 'text/html; charset=utf-8',
  css: 'text/css; charset=utf-8',
  js: 'text/javascript; charset=utf-8',
  mjs: 'text/javascript; charset=utf-8',
  json: 'application/json; charset=utf-8',
  svg: 'image/svg+xml',
  png: 'image/png',
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  webp: 'image/webp',
  gif: 'image/gif',
  ico: 'image/x-icon',
  txt: 'text/plain; charset=utf-8',
  md: 'text/markdown; charset=utf-8',
  pdf: 'application/pdf',
  woff2: 'font/woff2',
});

/**
 * 路由表（供 `docs/contract.md` 与自检对照）。
 * @type {ReadonlyArray<{method: string, path: string, description: string}>}
 */
export const routeTable = Object.freeze([
  { method: 'GET', path: '/v1/health', description: '健康与上游可达性' },
  { method: 'GET', path: '/v1/capabilities', description: '能力探测（四段 + envelope）' },
  { method: 'POST', path: '/v1/rpc', description: '全部业务方法' },
  { method: 'GET', path: '/v1/events', description: 'SSE 事件流（Last-Event-ID）' },
  { method: 'GET', path: '/v1/artifacts/:id/raw', description: '产物取件' },
  { method: 'GET', path: '/preview/:sessionId/*', description: '预览（会话绑定目录）' },
  { method: 'GET', path: '/v1/plugins', description: '插件声明快照' },
  { method: 'GET', path: '/v1/plugins/:pluginId/:viewId/*', description: '插件视图资源' },
  { method: 'GET', path: '/*', description: 'Web 控制台静态资源（public/）' },
]);

/**
 * @param {import('node:http').ServerResponse} res
 * @param {number} status
 * @param {unknown} body
 * @param {Record<string, string>=} headers
 * @returns {void}
 */
function sendJson(res, status, body, headers = {}) {
  const text = JSON.stringify(body);
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': Buffer.byteLength(text),
    'cache-control': 'no-store',
    'x-content-type-options': 'nosniff',
    ...headers,
  });
  res.end(text);
}

/**
 * @param {import('node:http').ServerResponse} res
 * @param {unknown} error
 * @returns {void}
 */
function sendError(res, error) {
  let status = toHttpStatus(error);
  // 资源路由（GET 文件/视图）按 HTTP 语义返回；RPC 业务错误走 200 信封，不经过这里。
  if (error instanceof AppError) {
    if (error.code === 'biz.not_found' || error.code === 'biz.unknown_view') status = 404;
    else if (error.code === 'policy.write_out_of_bounds') status = 400;
    else if (error.code === 'biz.invalid_args') status = 400;
  }
  const payload = toRpcError(error);
  sendJson(res, status, { error: payload });
}

/**
 * 读取请求体（上限 8MB）。
 * @param {import('node:http').IncomingMessage} req
 * @param {number} limit
 * @returns {Promise<string>}
 */
async function readBody(req, limit) {
  const declared = Number(req.headers['content-length']);
  if (Number.isFinite(declared) && declared > limit) {
    throw fail('transport.payload_too_large', `请求体超过上限（${limit} 字节）`);
  }
  /** @type {Buffer[]} */
  const chunks = [];
  let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > limit) {
      throw fail('transport.payload_too_large', `请求体超过上限（${limit} 字节）`);
    }
    chunks.push(Buffer.from(chunk));
  }
  return Buffer.concat(chunks).toString('utf8');
}

/**
 * @param {string} fileName
 * @returns {string}
 */
function mimeOf(fileName) {
  const ext = path.extname(fileName).replace(/^\./, '').toLowerCase();
  return MIME[ext] || 'application/octet-stream';
}

/**
 * 安全地把 URL 段解码。
 * @param {string} value
 * @returns {string}
 */
function decodeSegment(value) {
  try {
    return decodeURIComponent(value);
  } catch {
    return value;
  }
}

/**
 * 从根目录下安全取文件（拒绝 `..` 与越界）。
 * @param {string} root
 * @param {string} rel
 * @returns {Promise<{file: string, stat: import('node:fs').Stats}|null>}
 */
async function safeFile(root, rel) {
  const clean = String(rel || '').replace(/^[/\\]+/, '');
  const abs = path.resolve(root, clean);
  const relative = path.relative(path.resolve(root), abs);
  if (relative.startsWith('..') || path.isAbsolute(relative)) return null;
  const stat = await fsp.stat(abs).catch(() => null);
  if (!stat) return null;
  if (stat.isDirectory()) {
    const index = path.join(abs, 'index.html');
    const indexStat = await fsp.stat(index).catch(() => null);
    if (!indexStat) return null;
    return { file: index, stat: indexStat };
  }
  if (!stat.isFile()) return null;
  return { file: abs, stat };
}

/**
 * @param {import('node:http').ServerResponse} res
 * @param {{file: string, stat: import('node:fs').Stats}} target
 * @param {Record<string, string>} headers
 * @returns {Promise<void>}
 */
async function sendFile(res, target, headers) {
  const buffer = await fsp.readFile(target.file);
  res.writeHead(200, {
    'content-type': mimeOf(target.file),
    'content-length': buffer.length,
    'cache-control': 'no-store',
    'x-content-type-options': 'nosniff',
    ...headers,
  });
  res.end(buffer);
}

/**
 * 建服。
 * @param {Record<string, any>} ctx
 * @returns {import('node:http').Server}
 */
export function createServer(ctx) {
  const server = http.createServer((req, res) => {
    handle(req, res, ctx).catch((error) => {
      if (res.headersSent) {
        try {
          res.end();
        } catch {
          /* 忽略 */
        }
        return;
      }
      try {
        sendError(res, error);
      } catch {
        try {
          res.statusCode = 500;
          res.end();
        } catch {
          /* 忽略 */
        }
      }
    });
  });
  server.on('clientError', (error, socket) => {
    if (socket && socket.writable) {
      socket.end('HTTP/1.1 400 Bad Request\r\n\r\n');
    }
    void error;
  });
  return server;
}

/**
 * 单请求处理（导出便于测试直接调用）。
 * @param {import('node:http').IncomingMessage} req
 * @param {import('node:http').ServerResponse} res
 * @param {Record<string, any>} ctx
 * @returns {Promise<void>}
 */
export async function handle(req, res, ctx) {
  const method = req.method || 'GET';
  let url;
  try {
    url = new URL(req.url || '/', `http://${req.headers.host || '127.0.0.1'}`);
  } catch {
    throw fail('transport.bad_request', '请求地址不合法');
  }
  const pathname = url.pathname;
  const token = ctx.config.token;
  if (token) {
    const header = req.headers.authorization || '';
    if (header !== `Bearer ${token}`) {
      sendJson(res, 401, { error: toRpcError(fail('perm.host_not_authorized', '访问令牌无效')) });
      return;
    }
  }

  if (method === 'GET' && pathname === '/v1/health') {
    sendJson(res, 200, { ok: true, value: buildHealth(ctx) });
    return;
  }
  if (method === 'GET' && pathname === '/v1/capabilities') {
    sendJson(res, 200, { ok: true, value: buildCapabilities(ctx) });
    return;
  }
  if (method === 'GET' && pathname === '/v1/plugins') {
    sendJson(res, 200, { ok: true, value: ctx.plugins.list() });
    return;
  }
  if (method === 'GET' && pathname === '/v1/events') {
    mountSse(req, res, ctx);
    return;
  }
  if (method === 'POST' && pathname === '/v1/rpc') {
    const text = await readBody(req, ctx.config.maxRpcBytes);
    /** @type {unknown} */
    let body = null;
    try {
      body = JSON.parse(text || '{}');
    } catch {
      throw fail('transport.bad_request', '请求体不是合法 JSON');
    }
    const response = await invoke(ctx, body);
    sendJson(res, 200, response);
    return;
  }
  const artifactMatch = /^\/v1\/artifacts\/([^/]+)\/raw$/.exec(pathname);
  if (method === 'GET' && artifactMatch) {
    const artifact = ctx.artifacts.get(decodeSegment(artifactMatch[1]));
    const filePath = path.resolve(artifact.path);
    const relative = path.relative(path.resolve(ctx.artifacts.root), filePath);
    if (relative.startsWith('..') || path.isAbsolute(relative)) {
      throw fail('policy.write_out_of_bounds', '产物路径越界');
    }
    const buffer = await fsp.readFile(filePath).catch(() => null);
    if (!buffer) throw fail('biz.not_found', `产物文件已丢失：${artifact.fileName}`);
    const inline = ['TXT', '图片', 'PDF'].includes(artifact.typeLabel)
      || String(artifact.mime).startsWith('image/')
      || String(artifact.mime).startsWith('text/');
    const disposition = url.searchParams.get('download') === '1' || !inline ? 'attachment' : 'inline';
    res.writeHead(200, {
      'content-type': artifact.mime || 'application/octet-stream',
      'content-length': buffer.length,
      'content-disposition': `${disposition}; filename="${encodeURIComponent(artifact.fileName)}"`,
      'cache-control': 'no-store',
      'x-content-type-options': 'nosniff',
    });
    res.end(buffer);
    return;
  }
  const pluginMatch = /^\/v1\/plugins\/([^/]+)\/([^/]+)\/?(.*)$/.exec(pathname);
  if (method === 'GET' && pluginMatch && pathname.startsWith('/v1/plugins/')) {
    const pluginId = decodeSegment(pluginMatch[1]);
    const viewId = decodeSegment(pluginMatch[2]);
    const rel = decodeSegment(pluginMatch[3] || '');
    const file = await ctx.plugins.resolveAsset(pluginId, viewId, rel);
    const buffer = await fsp.readFile(file).catch(() => null);
    if (!buffer) throw fail('biz.not_found', `视图资源不可读：${rel || viewId}`);
    res.writeHead(200, {
      'content-type': mimeOf(file),
      'content-length': buffer.length,
      'cache-control': 'no-store',
      'content-security-policy': CSP_PLUGIN,
      'x-content-type-options': 'nosniff',
    });
    res.end(buffer);
    return;
  }
  const previewMatch = /^\/preview\/([^/]+)\/?(.*)$/.exec(pathname);
  if (method === 'GET' && previewMatch) {
    const sessionId = decodeSegment(previewMatch[1]);
    const session = ctx.sessions.get(sessionId);
    // 只读会话绑定目录（`safeFile` 再次做 `..` 与越界判定）
    const boundDir = ctx.workspace.boundDir(sessionId);
    const rel = previewMatch[2] || (session.preview && session.preview.entry) || 'index.html';
    const target = await safeFile(boundDir, rel);
    if (!target) throw fail('biz.not_found', `预览文件不存在：${rel}`);
    await sendFile(res, target, { 'content-security-policy': CSP_PREVIEW });
    return;
  }
  if (method === 'GET' || method === 'HEAD') {
    const rel = pathname === '/' ? 'index.html' : decodeSegment(pathname.replace(/^\//, ''));
    const target = await safeFile(PUBLIC_ROOT, rel);
    if (target) {
      await sendFile(res, target, { 'content-security-policy': CSP_CONSOLE });
      return;
    }
  }
  sendJson(res, 404, { error: toRpcError(fail(ROUTE_NOT_FOUND, `未知路由：${method} ${pathname}`)) });
}
