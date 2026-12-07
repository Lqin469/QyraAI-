/**
 * QA 对抗性测试辅助（非测试文件，不被 `node --test` 收集）。
 *
 * 原则：
 * - 每次 `bootQa` 使用独立临时数据根（`mkdtemp`），绝不触碰 `./.data` 与工程师占用的 4317 端口；
 * - 端口一律 `--port 0` 由内核分配，避免争用；
 * - 所有断言都在测试文件内，本模块只提供"起服务 / 发 RPC / 读 SSE / 快照"等无判断的原语。
 */

import fsp from 'node:fs/promises';
import fsSync from 'node:fs';
import net from 'node:net';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import { resolveConfig } from '../src/config.mjs';
import { startServer } from '../bin/qyra.mjs';

/** @param {number} ms */
export const sleep = (ms) => new Promise((resolve) => { setTimeout(resolve, ms); });

/**
 * 起一个隔离的 QA 实例。
 * @param {string} tag 数据根前缀（便于现场保留/排查）
 * @param {string[]} extraArgs 追加命令行参数
 * @param {{fakeClock?: {at: number}}} [options] 注入可控时钟（用于审批超时/预览窗口）
 * @returns {Promise<{app: any, base: string, dir: string, config: any}>}
 */
export async function bootQa(tag, extraArgs = [], options = {}) {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), `qyra-qa-${tag}-`));
  const config = resolveConfig([
    '--port', '0',
    '--data', dir,
    '--poll-ms', '20',
    '--debounce-ms', '40',
    ...extraArgs,
  ]);
  if (options.fakeClock) {
    const clock = options.fakeClock;
    config.now = () => clock.at;
  }
  const app = await startServer(config);
  return { app, base: app.url, dir, config };
}

/**
 * 关闭实例并清理数据根。
 * @param {{app: any, dir: string}} instance
 * @returns {Promise<void>}
 */
export async function shutdownQa(instance) {
  try {
    await instance.app.close();
  } catch {
    /* 已在测试中关闭 */
  }
  await fsp.rm(instance.dir, { recursive: true, force: true }).catch(() => {});
}

/**
 * 发一个 RPC，返回 `result`（不断言状态码，由调用方判定）。
 * @param {string} base
 * @param {string} method
 * @param {Record<string, unknown>} args
 * @param {string} rpcId
 * @returns {Promise<{status: number, result: any, body: any}>}
 */
export async function rpcRaw(base, method, args = {}, rpcId = `qa-${method}`) {
  const response = await fetch(`${base}/v1/rpc`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({
      type: 'client-request', rpcId, method, payload: { args },
    }),
  });
  const body = await response.json().catch(() => null);
  return { status: response.status, result: body && body.result, body };
}

/**
 * 发一个 RPC，要求 HTTP 200（业务失败也是 200）。
 * @param {string} base
 * @param {string} method
 * @param {Record<string, unknown>} args
 * @returns {Promise<any>} `result`
 */
export async function rpc(base, method, args = {}) {
  const { status, result, body } = await rpcRaw(base, method, args);
  if (status !== 200) {
    throw new Error(`RPC ${method} 期望 HTTP 200，实际 ${status}：${JSON.stringify(body)}`);
  }
  return result;
}

/**
 * 建会话（QA 默认 ASK 模式；可按需覆盖）。
 * @param {string} base
 * @param {{mode?: string, boundRel?: string, hostId?: string, title?: string}} [input]
 * @returns {Promise<string>} sessionId
 */
export async function newSession(base, input = {}) {
  const result = await rpc(base, 'session.create', {
    mode: input.mode || 'ASK',
    boundRel: input.boundRel || '',
    title: input.title || `qa-${Date.now()}`,
    ...(input.hostId ? { hostId: input.hostId } : {}),
  });
  if (!result.ok) throw new Error(`session.create 失败：${JSON.stringify(result.error)}`);
  return result.value.session.id;
}

/**
 * 打开 SSE 并持续收集帧。
 * @param {string} base
 * @param {string} sessionId
 * @param {number|null} lastEventId
 * @returns {{frames: any[], raw: string[], waitFor: Function, waitQuiet: Function,
 *   seqs: Function, close: Function}}
 */
export function collectSse(base, sessionId, lastEventId = null) {
  const controller = new AbortController();
  /** @type {any[]} */
  const frames = [];
  /** @type {string[]} */
  const raw = [];
  const headers = { accept: 'text/event-stream' };
  if (lastEventId !== null) headers['last-event-id'] = String(lastEventId);
  const reading = (async () => {
    const response = await fetch(
      `${base}/v1/events?sessionId=${encodeURIComponent(sessionId)}`,
      { headers, signal: controller.signal },
    );
    if (!response.body) return;
    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    for (;;) {
      let chunk;
      try {
        // eslint-disable-next-line no-await-in-loop
        chunk = await reader.read();
      } catch {
        break;
      }
      const { value, done } = chunk;
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      let index = buffer.indexOf('\n\n');
      while (index >= 0) {
        const block = buffer.slice(0, index);
        buffer = buffer.slice(index + 2);
        raw.push(block);
        const event = /^event: (.+)$/m.exec(block);
        if (!event) continue;
        const data = /^data: (.+)$/m.exec(block);
        const id = /^id: (\d+)$/m.exec(block);
        frames.push({
          event: event[1],
          id: id ? Number(id[1]) : null,
          data: data ? JSON.parse(data[1]) : null,
          block,
        });
        index = buffer.indexOf('\n\n');
      }
    }
  })();

  return {
    frames,
    raw,
    /**
     * 等到某个帧满足条件。
     * @param {(f: any) => boolean} predicate
     * @param {number} ms
     * @returns {Promise<any>}
     */
    waitFor(predicate, ms = 8000) {
      const deadline = Date.now() + ms;
      return new Promise((resolve, reject) => {
        const poll = () => {
          const hit = frames.find(predicate);
          if (hit) {
            resolve(hit);
            return;
          }
          if (Date.now() > deadline) {
            reject(new Error(`等待 SSE 帧超时（已收 ${frames.length} 帧：${
              frames.map((f) => `${f.event}/${f.data && f.data.type}`).join(',')}）`));
            return;
          }
          setTimeout(poll, 15);
        };
        poll();
      });
    },
    /** 等一个"静默窗口"，用于确认没有多余帧。 */
    async waitQuiet(ms = 400) {
      await sleep(ms);
    },
    /** 已收 item 帧的 seq 列表（按到达顺序）。 */
    seqs() {
      return frames.filter((f) => f.id !== null).map((f) => f.id);
    },
    close() {
      controller.abort();
      return reading.catch(() => {});
    },
  };
}

/**
 * 读会话的 `events.jsonl`（真值）。
 * @param {string} dataRoot
 * @param {string} sessionId
 * @returns {Promise<Array<Record<string, any>>>}
 */
export async function readEvents(dataRoot, sessionId) {
  const file = path.join(dataRoot, 'sessions', String(sessionId), 'events.jsonl');
  const text = await fsp.readFile(file, 'utf8').catch(() => '');
  return text.split('\n').filter((line) => line.trim()).map((line) => JSON.parse(line));
}

/**
 * 文件 sha256（不存在返回 null）。
 * @param {string} file
 * @returns {Promise<string|null>}
 */
export async function sha256Of(file) {
  const buffer = await fsp.readFile(file).catch(() => null);
  if (!buffer) return null;
  return crypto.createHash('sha256').update(buffer).digest('hex');
}

/**
 * 目录快照（递归、排序、含文件 sha256 与目录 mtime）。
 * 用于 AC3「零副作用」的前后比对。
 * @param {string} dir
 * @returns {Promise<{entries: Array<[string, string]>}>}
 */
export async function treeSnapshot(dir) {
  /** @type {Array<[string, string]>} */
  const entries = [];
  const walk = async (current, relBase) => {
    const list = await fsp.readdir(current, { withFileTypes: true }).catch(() => []);
    list.sort((a, b) => (a.name < b.name ? -1 : 1));
    for (const entry of list) {
      const full = path.join(current, entry.name);
      const rel = relBase ? `${relBase}/${entry.name}` : entry.name;
      if (entry.isDirectory()) {
        entries.push([`${rel}/`, 'dir']);
        // eslint-disable-next-line no-await-in-loop
        await walk(full, rel);
      } else if (entry.isSymbolicLink()) {
        entries.push([rel, 'symlink']);
      } else if (entry.isFile()) {
        // eslint-disable-next-line no-await-in-loop
        entries.push([rel, String(await sha256Of(full))]);
      }
    }
  };
  await walk(dir, '');
  return { entries };
}

/**
 * 原始 socket 发送一段 HTTP 请求并收集响应（用于 >8MB 与畸形报文等 fetch 不好表达的用例）。
 * @param {string} base 形如 `http://127.0.0.1:4321`
 * @param {{method?: string, pathname: string, headers?: Record<string, string>, body?: Buffer|string}} request
 * @param {number} timeoutMs
 * @returns {Promise<{status: number, headers: string, body: string}>}
 */
export function rawHttp(base, request, timeoutMs = 20000) {
  const url = new URL(base);
  const port = Number(url.port);
  const method = request.method || 'POST';
  const bodyBuffer = request.body === undefined
    ? null
    : (Buffer.isBuffer(request.body) ? request.body : Buffer.from(String(request.body)));
  const headers = {
    host: `${url.hostname}:${port}`,
    connection: 'close',
    ...(bodyBuffer ? { 'content-length': String(bodyBuffer.length) } : {}),
    ...(request.headers || {}),
  };
  const head = `${method} ${request.pathname} HTTP/1.1\r\n${
    Object.entries(headers).map(([k, v]) => `${k}: ${v}`).join('\r\n')}\r\n\r\n`;

  return new Promise((resolve, reject) => {
    const socket = net.connect({ port, host: url.hostname }, () => {
      socket.write(head);
      if (bodyBuffer) socket.write(bodyBuffer);
    });
    /** @type {Buffer[]} */
    const chunks = [];
    const timer = setTimeout(() => {
      socket.destroy();
      reject(new Error(`rawHttp 超时（${method} ${request.pathname}）`));
    }, timeoutMs);
    socket.on('data', (chunk) => chunks.push(Buffer.from(chunk)));
    socket.on('error', (error) => {
      clearTimeout(timer);
      reject(error);
    });
    socket.on('close', () => {
      clearTimeout(timer);
      const text = Buffer.concat(chunks).toString('utf8');
      const statusLine = /^HTTP\/1\.1 (\d{3})/.exec(text);
      const split = text.indexOf('\r\n\r\n');
      resolve({
        status: statusLine ? Number(statusLine[1]) : 0,
        headers: split >= 0 ? text.slice(0, split) : text,
        body: split >= 0 ? text.slice(split + 4) : '',
      });
    });
  });
}

/**
 * 把 JSON 值写进文件并返回 sha256（用于构造"预期内容"比对）。
 * @param {string} file
 * @param {string|Buffer} content
 * @returns {Promise<string>}
 */
export async function writeAndHash(file, content) {
  await fsp.mkdir(path.dirname(file), { recursive: true });
  await fsp.writeFile(file, content);
  return sha256Of(file);
}

/** 目录是否存在。 */
export function existsSync(target) {
  return fsSync.existsSync(target);
}
