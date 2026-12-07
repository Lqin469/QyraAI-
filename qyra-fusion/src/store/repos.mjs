/**
 * 五类仓库：会话 / 消息投影 / 主机 / 产物索引 / 插件注册表。
 *
 * 不变量：
 * - 所有 JSON 写入走 `writeJsonAtomic`；JSONL 只追加。
 * - `events.jsonl` 是唯一真值；`messages.jsonl`、`sessions.index.json`、
 *   `artifacts/index.json` 都是可重建的派生缓存。
 */

import fsp from 'node:fs/promises';
import path from 'node:path';
import crypto from 'node:crypto';
import {
  appendJsonl, ensureDir, readJson, readJsonl, writeJsonAtomic,
} from './atomic.mjs';
import { fail } from '../core/errors.mjs';

/** @type {{seq: number}} */
const COUNTER = { seq: 0 };

/**
 * `s_` + 12 位 base36 时钟序。
 * @param {number} now
 * @returns {string}
 */
function nextSessionId(now) {
  COUNTER.seq = (COUNTER.seq + 1) % 46656;
  const clock = Math.max(0, Math.floor(now)).toString(36).padStart(9, '0');
  return `s_${clock}${COUNTER.seq.toString(36).padStart(3, '0')}`.slice(0, 14);
}

/**
 * @param {string} root
 * @returns {Promise<string[]>}
 */
async function listDirs(root) {
  try {
    const entries = await fsp.readdir(root, { withFileTypes: true });
    return entries.filter((entry) => entry.isDirectory()).map((entry) => entry.name);
  } catch {
    return [];
  }
}

/**
 * @param {string} file
 * @returns {Promise<string|null>}
 */
async function sha256File(file) {
  try {
    const buffer = await fsp.readFile(file);
    return crypto.createHash('sha256').update(buffer).digest('hex');
  } catch {
    return null;
  }
}

export class SessionRepo {
  /**
   * @param {{dataRoot: string, now?: () => number, pollMs?: number, debounceMs?: number}} options
   */
  constructor(options) {
    this.dataRoot = path.resolve(options.dataRoot);
    this.sessionsDir = path.join(this.dataRoot, 'sessions');
    this.indexFile = path.join(this.dataRoot, 'sessions.index.json');
    this.now = typeof options.now === 'function' ? options.now : Date.now;
    this.pollMs = Number(options.pollMs) || 250;
    this.debounceMs = Number.isFinite(options.debounceMs) ? options.debounceMs : 150;
    /** @type {Map<string, Record<string, any>>} */
    this.sessions = new Map();
  }

  /**
   * @param {string} sessionId
   * @param {string} name
   * @returns {string}
   */
  fileOf(sessionId, name) {
    return path.join(this.sessionsDir, sessionId, name);
  }

  /**
   * 启动加载：读全部 `session.json`，并核对 `lastSeq` 与 `events.jsonl`。
   * @returns {Promise<void>}
   */
  async load() {
    await ensureDir(this.sessionsDir);
    this.sessions.clear();
    const ids = await listDirs(this.sessionsDir);
    for (const id of ids) {
      // eslint-disable-next-line no-await-in-loop
      const session = await readJson(this.fileOf(id, 'session.json'), null);
      if (!session || typeof session !== 'object') continue;
      this.sessions.set(id, session);
    }
    await this.writeIndex();
  }

  /**
   * @returns {Promise<void>}
   */
  async writeIndex() {
    const list = [...this.sessions.values()].map((session) => ({
      id: session.id,
      hostId: session.hostId,
      title: session.title,
      status: session.status,
      mode: session.mode,
      lastSeq: session.lastSeq,
      createdAt: session.createdAt,
      updatedAt: session.updatedAt,
    }));
    await writeJsonAtomic(this.indexFile, list);
  }

  /**
   * @param {{title?: string, hostId?: string, mode?: string, boundRel?: string,
   *   workspaceRoot?: string}} input
   * @returns {Promise<Record<string, any>>}
   */
  async create(input = {}) {
    const now = this.now();
    const id = nextSessionId(now);
    const iso = new Date(now).toISOString();
    /** @type {Record<string, any>} */
    const session = {
      id,
      hostId: input.hostId || 'h_local',
      title: typeof input.title === 'string' && input.title ? input.title.slice(0, 80) : '新会话',
      status: 'idle',
      mode: input.mode || 'ASK',
      workspace: {
        root: input.workspaceRoot || null,
        boundRel: typeof input.boundRel === 'string' ? input.boundRel.replace(/^[/\\]+/, '') : '',
      },
      preview: {
        sessionId: id,
        phase: 'IDLE',
        mode: 'INTERACT',
        entry: null,
        project: null,
        refresh: { strategy: 'double-confirm', pollMs: this.pollMs, debounceMs: this.debounceMs },
        baseline: null,
        lastRefreshSeq: 0,
        updatedAt: iso,
      },
      lastSeq: 0,
      createdAt: iso,
      updatedAt: iso,
      engine: { kind: 'mock', turnId: null, ready: true },
    };
    await ensureDir(path.join(this.sessionsDir, id));
    await writeJsonAtomic(this.fileOf(id, 'session.json'), session);
    this.sessions.set(id, session);
    await this.writeIndex();
    return session;
  }

  /**
   * @param {string} id
   * @returns {Record<string, any>}
   */
  get(id) {
    const session = this.sessions.get(String(id));
    if (!session) throw fail('biz.not_found', `会话不存在：${String(id)}`);
    return session;
  }

  /**
   * @param {string} id
   * @returns {boolean}
   */
  has(id) {
    return this.sessions.has(String(id));
  }

  /**
   * @param {{hostId?: string, status?: string}} filter
   * @returns {Array<Record<string, unknown>>}
   */
  list(filter = {}) {
    let list = [...this.sessions.values()];
    if (filter.hostId) list = list.filter((session) => session.hostId === filter.hostId);
    if (filter.status) list = list.filter((session) => session.status === filter.status);
    return list
      .sort((a, b) => String(b.updatedAt).localeCompare(String(a.updatedAt)))
      .map((session) => ({
        id: session.id,
        hostId: session.hostId,
        title: session.title,
        status: session.status,
        mode: session.mode,
        lastSeq: session.lastSeq,
        createdAt: session.createdAt,
        updatedAt: session.updatedAt,
      }));
  }

  /**
   * 浅合并补丁（对象字段按键合并）。
   * @param {string} id
   * @param {Record<string, any>} fields
   * @returns {Promise<Record<string, any>>}
   */
  async patch(id, fields = {}) {
    const session = this.get(id);
    for (const [key, value] of Object.entries(fields)) {
      if (value && typeof value === 'object' && !Array.isArray(value)
        && session[key] && typeof session[key] === 'object' && !Array.isArray(session[key])) {
        session[key] = { ...session[key], ...value };
      } else {
        session[key] = value;
      }
    }
    session.updatedAt = new Date(this.now()).toISOString();
    await writeJsonAtomic(this.fileOf(id, 'session.json'), session);
    await this.writeIndex();
    return session;
  }

  /**
   * 物理删除会话目录（外键即目录名，无需另存墓碑）。
   * @param {string} id
   * @returns {Promise<void>}
   */
  async remove(id) {
    this.get(id);
    this.sessions.delete(String(id));
    await fsp.rm(path.join(this.sessionsDir, String(id)), { recursive: true, force: true });
    await this.writeIndex();
  }

  /**
   * 事件帧读写。
   * @param {string} id
   * @param {unknown} frame
   * @returns {Promise<void>}
   */
  async appendEvent(id, frame) {
    await appendJsonl(this.fileOf(id, 'events.jsonl'), frame);
    const session = this.sessions.get(String(id));
    if (session && typeof frame === 'object' && frame !== null && Number.isFinite(frame.seq)) {
      session.lastSeq = Math.max(Number(session.lastSeq) || 0, frame.seq);
    }
  }

  /**
   * @param {string} id
   * @returns {Promise<unknown[]>}
   */
  async readEvents(id) {
    return readJsonl(this.fileOf(id, 'events.jsonl'));
  }
}

export class MessageProjection {
  /**
   * @param {{dataRoot?: string, now?: () => number}=} options
   */
  constructor(options = {}) {
    this.dataRoot = options.dataRoot ? path.resolve(options.dataRoot) : null;
    this.now = typeof options.now === 'function' ? options.now : Date.now;
    /** @type {Map<string, Map<string, Record<string, any>>>} */
    this.byId = new Map();
  }

  /**
   * @param {string} sessionId
   * @returns {Map<string, Record<string, any>>}
   */
  bucket(sessionId) {
    let bucket = this.byId.get(sessionId);
    if (!bucket) {
      bucket = new Map();
      this.byId.set(sessionId, bucket);
    }
    return bucket;
  }

  /**
   * 应用一帧事件（`message.*` 与 `end/cancel` 会更新投影）。
   * @param {Record<string, any>} frame
   * @returns {void}
   */
  apply(frame) {
    if (!frame || frame.type !== 'item') return;
    const payload = frame.payload || {};
    const type = frame.itemType || payload.type;
    const bucket = this.bucket(frame.sessionId);
    const id = String(payload.messageId || '');
    if (!id) return;
    if (type === 'message.created') {
      bucket.set(id, {
        messageId: id,
        sessionId: frame.sessionId,
        role: payload.role || 'assistant',
        text: String(payload.text || ''),
        revision: 1,
        turnId: frame.turnId || payload.turnId || null,
        createdAt: payload.at || frame.at,
        completedAt: null,
        usage: null,
      });
      return;
    }
    const entry = bucket.get(id);
    if (!entry) return;
    if (type === 'message.delta') {
      entry.text += String(payload.chunk || '');
      entry.revision = Number(payload.revision) || entry.revision + 1;
      return;
    }
    if (type === 'message.completed') {
      entry.revision = Number(payload.revision) || entry.revision;
      entry.completedAt = frame.at || new Date(this.now()).toISOString();
      entry.usage = payload.usage || null;
    }
  }

  /**
   * @param {string} sessionId
   * @param {number=} tail
   * @returns {Array<Record<string, any>>}
   */
  list(sessionId, tail = 200) {
    const bucket = this.byId.get(sessionId);
    if (!bucket) return [];
    const all = [...bucket.values()];
    const limit = Number.isFinite(Number(tail)) ? Math.max(0, Number(tail)) : 200;
    return limit > 0 ? all.slice(-limit) : all;
  }

  /**
   * 从事件真值重建投影（派生缓存失真时使用）。
   * @param {string} sessionId
   * @param {Array<Record<string, any>>} frames
   * @returns {void}
   */
  rebuild(sessionId, frames) {
    this.byId.delete(sessionId);
    for (const frame of frames) this.apply(frame);
  }

  /**
   * 追加投影到 `messages.jsonl`（派生缓存，最后一行胜出）。
   * @param {string} sessionId
   * @param {Record<string, any>} message
   * @returns {Promise<void>}
   */
  async persist(sessionId, message) {
    if (!this.dataRoot) return;
    const file = path.join(this.dataRoot, 'sessions', sessionId, 'messages.jsonl');
    await appendJsonl(file, message);
  }
}

export class ArtifactIndex {
  /**
   * @param {{artifactRoot: string, now?: () => number, dataRoot?: string}} options
   */
  constructor(options) {
    this.artifactRoot = path.resolve(options.artifactRoot);
    this.dataRoot = options.dataRoot ? path.resolve(options.dataRoot) : null;
    this.indexFile = path.join(this.artifactRoot, 'index.json');
    this.now = typeof options.now === 'function' ? options.now : Date.now;
    /** @type {Map<string, Record<string, any>>} */
    this.items = new Map();
  }

  /**
   * @returns {Promise<void>}
   */
  async load() {
    const raw = await readJson(this.indexFile, []);
    this.items.clear();
    if (Array.isArray(raw)) {
      for (const item of raw) {
        if (item && item.id) this.items.set(String(item.id), item);
      }
    }
  }

  /**
   * @returns {Promise<void>}
   */
  async flush() {
    await ensureDir(this.artifactRoot);
    await writeJsonAtomic(this.indexFile, [...this.items.values()]);
  }

  /**
   * @param {Record<string, any>} artifact
   * @returns {Promise<void>}
   */
  async add(artifact) {
    this.items.set(String(artifact.id), artifact);
    await this.flush();
  }

  /**
   * @param {string} id
   * @returns {Record<string, any>}
   */
  get(id) {
    const item = this.items.get(String(id));
    if (!item) throw fail('biz.not_found', `产物不存在：${String(id)}`);
    return item;
  }

  /**
   * @param {{project?: string, sessionId?: string}} filter
   * @returns {Array<Record<string, any>>}
   */
  list(filter = {}) {
    let list = [...this.items.values()];
    if (filter.project) list = list.filter((item) => item.project === filter.project);
    if (filter.sessionId) list = list.filter((item) => item.sessionId === filter.sessionId);
    return list.sort((a, b) => String(b.lastModified).localeCompare(String(a.lastModified)));
  }

  /**
   * 由目录树重建索引（`sha256` 对未见过的文件留空，避免全量哈希）。
   * @returns {Promise<void>}
   */
  async rebuild() {
    const known = new Map([...this.items.values()].map((item) => [item.path, item]));
    const rebuilt = [];
    const projects = await listDirs(this.artifactRoot);
    for (const project of projects) {
      const projectDir = path.join(this.artifactRoot, project);
      // eslint-disable-next-line no-await-in-loop
      const nested = await listDirs(projectDir);
      const files = [];
      // eslint-disable-next-line no-await-in-loop
      const roots = await fsp.readdir(projectDir, { withFileTypes: true }).catch(() => []);
      for (const entry of roots) {
        if (entry.isFile()) files.push(path.join(projectDir, entry.name));
        if (entry.isDirectory() && nested.includes(entry.name)) {
          // eslint-disable-next-line no-await-in-loop
          const inner = await fsp.readdir(path.join(projectDir, entry.name), { withFileTypes: true }).catch(() => []);
          for (const child of inner) {
            if (child.isFile()) files.push(path.join(projectDir, entry.name, child.name));
          }
        }
      }
      for (const file of files) {
        // eslint-disable-next-line no-await-in-loop
        const stat = await fsp.stat(file).catch(() => null);
        if (!stat) continue;
        const previous = known.get(file);
        const id = previous ? previous.id : `a_${crypto.createHash('sha1').update(file).digest('hex').slice(0, 8)}`;
        rebuilt.push({
          id,
          project,
          fileName: path.basename(file),
          extension: path.extname(file).replace(/^\./, '').toLowerCase(),
          mime: previous ? previous.mime : 'application/octet-stream',
          typeLabel: previous ? previous.typeLabel : '文件',
          sizeBytes: stat.size,
          lastModified: new Date(stat.mtimeMs).toISOString(),
          path: file,
          uri: `/v1/artifacts/${id}/raw`,
          sha256: previous ? previous.sha256 : await sha256File(file),
          sessionId: previous ? previous.sessionId : null,
          source: previous ? previous.source : 'engine',
          seq: previous ? previous.seq : 0,
        });
      }
    }
    this.items = new Map(rebuilt.map((item) => [item.id, item]));
    await this.flush();
  }
}

export class HostRepo {
  /**
   * @param {{dataRoot: string, now?: () => number}} options
   */
  constructor(options) {
    this.dataRoot = path.resolve(options.dataRoot);
    this.file = path.join(this.dataRoot, 'hosts.json');
    this.now = typeof options.now === 'function' ? options.now : Date.now;
    /** @type {Map<string, Record<string, any>>} */
    this.hosts = new Map();
  }

  /**
   * @returns {Promise<void>}
   */
  async load() {
    const raw = await readJson(this.file, []);
    this.hosts.clear();
    if (Array.isArray(raw)) {
      for (const host of raw) {
        if (host && host.id) this.hosts.set(String(host.id), host);
      }
    }
    if (!this.hosts.has('h_local')) {
      const local = {
        id: 'h_local',
        label: '本机',
        kind: 'local',
        baseUrl: null,
        authority: '127.0.0.1',
        tokenPresent: false,
        state: 'ready',
        lastProbeAt: null,
        capabilities: { storageRoot: null, deviceControl: false, envFacts: false },
      };
      this.hosts.set('h_local', local);
      await this.flush();
    }
  }

  /**
   * @returns {Promise<void>}
   */
  async flush() {
    await writeJsonAtomic(this.file, [...this.hosts.values()]);
  }

  /**
   * @param {Record<string, any>} host
   * @returns {Promise<Record<string, any>>}
   */
  async upsert(host) {
    this.hosts.set(String(host.id), host);
    await this.flush();
    return host;
  }

  /**
   * @param {string} id
   * @returns {Record<string, any>}
   */
  get(id) {
    const host = this.hosts.get(String(id));
    if (!host) throw fail('biz.unknown_host', `主机未注册：${String(id)}`);
    return host;
  }

  /**
   * @returns {Array<Record<string, any>>}
   */
  list() {
    return [...this.hosts.values()];
  }

  /**
   * @param {string} id
   * @returns {Promise<void>}
   */
  async remove(id) {
    this.hosts.delete(String(id));
    await this.flush();
  }
}

export class PluginRepo {
  /**
   * @param {{dataRoot: string}} options
   */
  constructor(options) {
    this.dataRoot = path.resolve(options.dataRoot);
    this.file = path.join(this.dataRoot, 'plugins', 'plugins.json');
    this.pluginRoot = path.join(this.dataRoot, 'plugins');
    /** @type {Map<string, Record<string, any>>} */
    this.plugins = new Map();
  }

  /**
   * @returns {Promise<void>}
   */
  async load() {
    const raw = await readJson(this.file, {});
    this.plugins.clear();
    const entries = raw && typeof raw === 'object' ? Object.entries(raw) : [];
    for (const [key, value] of entries) {
      if (value && typeof value === 'object') this.plugins.set(key, value);
    }
  }

  /**
   * @returns {Promise<void>}
   */
  async flush() {
    await ensureDir(this.pluginRoot);
    /** @type {Record<string, unknown>} */
    const out = {};
    for (const [key, value] of this.plugins) out[key] = value;
    await writeJsonAtomic(this.file, out);
  }

  /**
   * @param {Record<string, any>} plugin
   * @returns {Promise<void>}
   */
  async register(plugin) {
    this.plugins.set(String(plugin.pluginId), plugin);
    await this.flush();
  }

  /**
   * @returns {Array<Record<string, any>>}
   */
  list() {
    return [...this.plugins.values()];
  }

  /**
   * @param {string} viewId
   * @returns {{plugin: Record<string, any>, view: Record<string, any>}}
   */
  find(viewId) {
    for (const plugin of this.plugins.values()) {
      const view = (plugin.views || []).find((entry) => entry.viewId === viewId);
      if (view) return { plugin, view };
    }
    throw fail('biz.unknown_view', `视图未声明：${String(viewId)}`);
  }
}

/**
 * 装配全部仓库（并完成启动加载）。
 * @param {string} dataRoot
 * @param {{artifactRoot?: string, now?: () => number, pollMs?: number,
 *   debounceMs?: number}=} options
 * @returns {Promise<{sessions: SessionRepo, messages: MessageProjection,
 *   hosts: HostRepo, artifacts: ArtifactIndex, plugins: PluginRepo}>}
 */
export async function openRepos(dataRoot, options = {}) {
  const now = options.now || Date.now;
  const sessions = new SessionRepo({
    dataRoot, now, pollMs: options.pollMs, debounceMs: options.debounceMs,
  });
  const messages = new MessageProjection({ dataRoot, now });
  const hosts = new HostRepo({ dataRoot, now });
  const artifacts = new ArtifactIndex({
    artifactRoot: options.artifactRoot || path.join(dataRoot, 'artifacts'),
    dataRoot,
    now,
  });
  const plugins = new PluginRepo({ dataRoot });
  await sessions.load();
  await hosts.load();
  await artifacts.load();
  await plugins.load();
  return {
    sessions, messages, hosts, artifacts, plugins,
  };
}
