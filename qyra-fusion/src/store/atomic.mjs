/**
 * 原子写与 JSONL 追加。
 *
 * 策略（架构 §4.1）：
 * - JSON：同目录写 `<name>.<pid>.<rand>.tmp` → `fsync` → `rename` → 目录 `fsync`（尽力）。
 * - JSONL：`open('a')` + 单行 write + 进程内串行队列；**永不**重写已有行。
 * - 撕裂恢复：启动时截断无 `\n` 结尾或 `JSON.parse` 失败的尾行。
 */

import fsp from 'node:fs/promises';
import path from 'node:path';
import crypto from 'node:crypto';

/** @type {Map<string, {tail: Promise<unknown>}>} */
const QUEUES = new Map();

/**
 * 进程内串行队列（按 key 分组）。返回 `enqueue(task)`。
 * 单进程单写者模型：同 key 的任务严格串行，跨 key 并行。
 * @param {string=} key
 * @returns {<T>(task: () => Promise<T>) => Promise<T>}
 */
export function serialQueue(key = 'global') {
  let state = QUEUES.get(key);
  if (!state) {
    state = { tail: Promise.resolve() };
    QUEUES.set(key, state);
  }
  const bucket = state;
  return function enqueue(task) {
    const run = bucket.tail.then(task, task);
    bucket.tail = run.then(() => undefined, () => undefined);
    return run;
  };
}

/**
 * 递归创建目录。
 * @param {string} dir
 * @returns {Promise<void>}
 */
export async function ensureDir(dir) {
  await fsp.mkdir(dir, { recursive: true });
}

/**
 * 尽力 fsync 目录（Windows 上通常不支持，失败忽略）。
 * @param {string} dir
 * @returns {Promise<void>}
 */
async function syncDir(dir) {
  let handle = null;
  try {
    handle = await fsp.open(dir, 'r');
    await handle.sync();
  } catch {
    /* 目录 fsync 非所有平台支持：尽力而为 */
  } finally {
    if (handle) await handle.close().catch(() => {});
  }
}

/**
 * 原子写 JSON 文件。
 * @param {string} file
 * @param {unknown} value
 * @returns {Promise<void>}
 */
export async function writeJsonAtomic(file, value) {
  const dir = path.dirname(file);
  await fsp.mkdir(dir, { recursive: true });
  const tag = crypto.randomBytes(4).toString('hex');
  const tmp = path.join(dir, `.${path.basename(file)}.${process.pid}.${tag}.tmp`);
  const text = `${JSON.stringify(value, null, 2)}\n`;
  const handle = await fsp.open(tmp, 'w');
  try {
    await handle.writeFile(text, 'utf8');
    await handle.sync();
  } finally {
    await handle.close();
  }
  await fsp.rename(tmp, file);
  await syncDir(dir);
}

/**
 * 读 JSON；失败返回 fallback（启动阶段的容忍策略）。
 * @template T
 * @param {string} file
 * @param {T} fallback
 * @returns {Promise<T>}
 */
export async function readJson(file, fallback) {
  try {
    const text = await fsp.readFile(file, 'utf8');
    if (!text.trim()) return fallback;
    return /** @type {T} */ (JSON.parse(text));
  } catch {
    return fallback;
  }
}

/**
 * 追加一行 JSONL（单行写入 + 串行队列）。
 * @param {string} file
 * @param {unknown} value
 * @returns {Promise<void>}
 */
export function appendJsonl(file, value) {
  const enqueue = serialQueue(`jsonl:${file}`);
  return enqueue(async () => {
    await fsp.mkdir(path.dirname(file), { recursive: true });
    const handle = await fsp.open(file, 'a');
    try {
      await handle.writeFile(`${JSON.stringify(value)}\n`, 'utf8');
    } finally {
      await handle.close();
    }
  });
}

/**
 * 读 JSONL：逐行解析，跳过非法行（撕裂行不致命）。
 * @param {string} file
 * @returns {Promise<unknown[]>}
 */
export async function readJsonl(file) {
  let text = '';
  try {
    text = await fsp.readFile(file, 'utf8');
  } catch {
    return [];
  }
  if (!text) return [];
  /** @type {unknown[]} */
  const out = [];
  for (const line of text.split('\n')) {
    const trimmed = line.trim();
    if (!trimmed) continue;
    try {
      out.push(JSON.parse(trimmed));
    } catch {
      /* 撕裂行：跳过（truncateTornTail 会在启动时截掉） */
    }
  }
  return out;
}

/**
 * 截断撕裂尾行：文件不以 `\n` 结尾，或末行不是合法 JSON 时，丢弃该行。
 * @param {string} file
 * @returns {Promise<{truncated: boolean, bytes: number}>}
 */
export async function truncateTornTail(file) {
  let text = '';
  try {
    text = await fsp.readFile(file, 'utf8');
  } catch {
    return { truncated: false, bytes: 0 };
  }
  if (!text) return { truncated: false, bytes: 0 };
  let keep = text;
  if (!keep.endsWith('\n')) {
    const cut = keep.lastIndexOf('\n');
    keep = cut >= 0 ? keep.slice(0, cut + 1) : '';
  }
  if (keep) {
    const lines = keep.split('\n').filter((line) => line.trim() !== '');
    const last = lines[lines.length - 1];
    if (last !== undefined) {
      try {
        JSON.parse(last);
      } catch {
        lines.pop();
        keep = lines.length ? `${lines.join('\n')}\n` : '';
      }
    }
  }
  if (keep === text) return { truncated: false, bytes: Buffer.byteLength(text) };
  await fsp.writeFile(file, keep, 'utf8');
  return { truncated: true, bytes: Buffer.byteLength(keep) };
}
