/**
 * 启动参数解析、默认值、端口探测、监听地址安全门、数据根解析。
 *
 * 安全门（A9 / N8）：默认只绑回环；若绑非回环地址而没给 `--token`，
 * **拒绝启动**（退出码 1，stderr 输出 `transport.token_required`）。
 */

import net from 'node:net';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { AppError, fail } from './core/errors.mjs';

/** 项目根目录（`src/config.mjs` → 上两级）。 */
export const PROJECT_ROOT = path.resolve(fileURLToPath(import.meta.url), '..', '..');

/** 回环地址白名单（含 IPv6 写法）。 */
export const LOOPBACK_HOSTS = Object.freeze([
  '127.0.0.1', 'localhost', '::1', '0:0:0:0:0:0:0:1',
]);

/** 默认配置（全部可被命令行覆盖）。 */
export const DEFAULTS = Object.freeze({
  host: '127.0.0.1',
  port: 4317,
  portTries: 10,
  dataRoot: './.data',
  artifactsRoot: null,
  workspaceRoot: null,
  engine: 'mock',
  token: null,
  demo: false,
  offline: false,
  pollMs: 250,
  debounceMs: 150,
  heartbeatMs: 15000,
  approvalTimeoutMs: 120000,
  unwatch: false,
  maxRpcBytes: 8388608,
  maxArtifactBytes: 268435456,
  eventBuffer: 2000,
});

/**
 * 把 `--key value` / `--key=value` / `--flag` 解析成扁平对象。
 * 未知键保留（便于前向兼容与诊断），不抛异常。
 * @param {string[]} argv
 * @returns {Record<string, string|boolean>}
 */
export function parseArgs(argv) {
  /** @type {Record<string, string|boolean>} */
  const raw = {};
  const list = Array.isArray(argv) ? argv.slice() : [];
  for (let index = 0; index < list.length; index += 1) {
    const token = list[index];
    if (typeof token !== 'string' || !token.startsWith('--') || token === '--') continue;
    const body = token.slice(2);
    const eq = body.indexOf('=');
    if (eq > -1) {
      raw[body.slice(0, eq)] = body.slice(eq + 1);
      continue;
    }
    const next = list[index + 1];
    if (next === undefined || (typeof next === 'string' && next.startsWith('--'))) {
      raw[body] = true;
    } else {
      raw[body] = next;
      index += 1;
    }
  }
  return raw;
}

/**
 * @param {Record<string, string|boolean>} raw
 * @param {string} key
 * @param {number} fallback
 * @returns {number}
 */
function numberOption(raw, key, fallback) {
  if (raw[key] === undefined) return fallback;
  const value = Number(raw[key]);
  if (!Number.isFinite(value)) {
    throw fail('biz.invalid_args', `参数 --${key} 必须是数字`);
  }
  return value;
}

/**
 * @param {Record<string, string|boolean>} raw
 * @param {string} key
 * @returns {boolean}
 */
function boolOption(raw, key) {
  if (raw[key] === undefined) return false;
  if (raw[key] === true) return true;
  const text = String(raw[key]).toLowerCase();
  return text === '1' || text === 'true' || text === 'yes' || text === 'on';
}

/**
 * 判断监听地址是否回环。
 * @param {string} host
 * @returns {boolean}
 */
export function isLoopback(host) {
  return LOOPBACK_HOSTS.includes(String(host).toLowerCase());
}

/**
 * 命令行 argv → 完整配置对象。会做安全门与端口合法性校验。
 * @param {string[]=} argv
 * @returns {{
 *   host: string, port: number, portTries: number, dataRoot: string,
 *   artifactsRoot: string, workspaceRoot: string, engine: string,
 *   token: string|null, demo: boolean, offline: boolean, pollMs: number,
 *   debounceMs: number, heartbeatMs: number, approvalTimeoutMs: number,
 *   unwatch: boolean, maxRpcBytes: number, maxArtifactBytes: number,
 *   eventBuffer: number, projectRoot: string, loopback: boolean
 * }}
 */
export function resolveConfig(argv = []) {
  const raw = parseArgs(argv);
  const host = raw.host === undefined ? DEFAULTS.host : String(raw.host);
  const port = numberOption(raw, 'port', DEFAULTS.port);
  if (!Number.isInteger(port) || port < 0 || port > 65535) {
    throw fail('biz.invalid_args', `端口不合法：${String(raw.port)}`);
  }
  const dataRoot = path.resolve(raw.data === undefined || raw.data === true
    ? DEFAULTS.dataRoot
    : String(raw.data));
  const artifactsRoot = raw['artifacts-root'] && raw['artifacts-root'] !== true
    ? path.resolve(String(raw['artifacts-root']))
    : path.join(dataRoot, 'artifacts');
  const workspaceRoot = raw['workspace-root'] && raw['workspace-root'] !== true
    ? path.resolve(String(raw['workspace-root']))
    : path.join(dataRoot, 'workspace');
  const token = raw.token && raw.token !== true ? String(raw.token) : null;
  const loopback = isLoopback(host);
  if (!loopback && !token) {
    throw new AppError(
      'transport.token_required',
      '非本机监听必须配置访问令牌：请追加 --token <令牌>',
    );
  }
  const engine = raw.engine === undefined || raw.engine === true ? DEFAULTS.engine : String(raw.engine);
  if (engine !== 'mock') {
    throw fail('biz.invalid_args', `本期仅支持 --engine mock（收到 ${engine}）`);
  }
  return {
    host,
    port,
    portTries: numberOption(raw, 'port-tries', DEFAULTS.portTries),
    dataRoot,
    artifactsRoot,
    workspaceRoot,
    engine,
    token,
    demo: boolOption(raw, 'demo'),
    offline: boolOption(raw, 'offline'),
    pollMs: Math.max(1, numberOption(raw, 'poll-ms', DEFAULTS.pollMs)),
    debounceMs: Math.max(0, numberOption(raw, 'debounce-ms', DEFAULTS.debounceMs)),
    heartbeatMs: Math.max(1000, numberOption(raw, 'heartbeat-ms', DEFAULTS.heartbeatMs)),
    approvalTimeoutMs: Math.max(1000, numberOption(raw, 'approval-timeout-ms', DEFAULTS.approvalTimeoutMs)),
    unwatch: boolOption(raw, 'unwatch'),
    maxRpcBytes: DEFAULTS.maxRpcBytes,
    maxArtifactBytes: DEFAULTS.maxArtifactBytes,
    eventBuffer: DEFAULTS.eventBuffer,
    projectRoot: PROJECT_ROOT,
    loopback,
  };
}

/**
 * 端口探测：从 base 起逐个尝试 `tries` 次，返回第一个可用端口。
 * `base === 0` 时交给操作系统分配（直接返回 0）。
 * @param {number} base
 * @param {number} tries
 * @returns {Promise<number>}
 */
export async function pickPort(base, tries = DEFAULTS.portTries) {
  if (base === 0) return 0;
  const attempts = Math.max(1, Number(tries) || 1);
  let lastError = null;
  for (let offset = 0; offset < attempts; offset += 1) {
    const candidate = base + offset;
    // eslint-disable-next-line no-await-in-loop
    const free = await probePort(candidate);
    if (free) return candidate;
    lastError = candidate;
  }
  throw fail(
    'transport.port_unavailable',
    `端口被占用且无可用备用端口（从 ${base} 尝试了 ${attempts} 个，最后失败端口 ${lastError}）`,
  );
}

/**
 * @param {number} port
 * @returns {Promise<boolean>}
 */
function probePort(port) {
  return new Promise((resolve) => {
    const probe = net.createServer();
    probe.once('error', () => {
      resolve(false);
    });
    probe.once('listening', () => {
      probe.close(() => resolve(true));
    });
    probe.listen(port, '127.0.0.1');
  });
}
