#!/usr/bin/env node
/**
 * 入口：parseArgs → resolveConfig → 装配 → listen → 打印 `qyra listening on ...`。
 *
 * 同时导出 `buildContext` / `startServer` / `seedDemo` 供测试（`node --test`）
 * 以真实服务方式驱动（随机端口、真 SSE）。
 */

import fsp from 'node:fs/promises';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { resolveConfig, pickPort, DEFAULTS } from '../src/config.mjs';
import { AppError } from '../src/core/errors.mjs';
import { EventBus } from '../src/core/bus.mjs';
import { ensureDir, readJsonl, truncateTornTail, writeJsonAtomic } from '../src/store/atomic.mjs';
import { openRepos } from '../src/store/repos.mjs';
import { WorkspaceService } from '../src/kernel/workspace.mjs';
import { AuditLog } from '../src/kernel/audit.mjs';
import { ApprovalEngine } from '../src/kernel/policy.mjs';
import { ArtifactStore } from '../src/kernel/artifacts.mjs';
import { PreviewController } from '../src/kernel/preview.mjs';
import { HostService } from '../src/kernel/hosts.mjs';
import { PluginBridge } from '../src/kernel/plugins.mjs';
import { ToolRegistry, createBuiltinTools } from '../src/kernel/tools.mjs';
import { createEngine } from '../src/engine/adapter.mjs';
import { DEMO_PAGE_V1 } from '../src/engine/mock.mjs';
import { CONTRACT_VERSION, KERNEL_VERSION, buildSnapshot } from '../src/kernel/rpc.mjs';
import { createServer } from '../src/http/server.mjs';

/** 示例插件视图（无外链、无 inline script）。 */
const DEMO_VIEW_HTML = `<!doctype html>
<html lang="zh-CN">
<head><meta charset="utf-8" /><title>示例视图卡</title>
<style>
  body { margin:0; padding:16px; background:#191c21; color:#e6e8ec;
         font-family: ui-sans-serif, system-ui, "PingFang SC", sans-serif; font-size:13px; }
  .row { display:flex; justify-content:space-between; padding:6px 0; border-bottom:1px solid #2a2f36; }
  .k { color:#9aa4b2; }
</style></head>
<body>
  <div class="row"><span class="k">插件</span><span>demo</span></div>
  <div class="row"><span class="k">视图</span><span>demo.hello</span></div>
  <div class="row"><span class="k">能力</span><span>只读</span></div>
</body></html>
`;

/** 已持久化 id 的形态 → 计数器类别（用于启动时回填进程内计数器）。 */
const ID_PATTERNS = Object.freeze([
  [/^m_t_(\d+)$/, 'turn'],
  [/^m_(\d+)$/, 'message'],
  [/^c_(\d+)$/, 'call'],
  [/^t_(\d+)$/, 'turn'],
]);

/**
 * 扫描事件真值，累计各类 id 的最大序号。
 * @param {Array<Record<string, any>>} frames
 * @param {{message: number, call: number, turn: number}} acc
 * @returns {void}
 */
function scanIdMaxima(frames, acc) {
  for (const frame of frames) {
    if (!frame || typeof frame !== 'object') continue;
    const payload = frame.payload || {};
    for (const value of [payload.messageId, payload.callId, frame.turnId]) {
      if (typeof value !== 'string') continue;
      for (const [pattern, bucket] of ID_PATTERNS) {
        const match = pattern.exec(value);
        if (!match) continue;
        const ordinal = Number.parseInt(match[1], 10);
        if (Number.isFinite(ordinal) && ordinal > acc[bucket]) acc[bucket] = ordinal;
      }
    }
  }
}

/**
 * 装配内核上下文。
 * @param {Record<string, any>} config
 * @returns {Promise<Record<string, any>>}
 */
export async function buildContext(config) {
  const now = typeof config.now === 'function' ? config.now : Date.now;
  await ensureDir(config.dataRoot);
  await ensureDir(config.workspaceRoot);
  await ensureDir(config.artifactsRoot);
  await writeJsonAtomic(path.join(config.dataRoot, 'kernel.json'), {
    contract: CONTRACT_VERSION,
    kernel: KERNEL_VERSION,
    createdAt: new Date(now()).toISOString(),
    schema: 1,
  });

  const repos = await openRepos(config.dataRoot, {
    artifactRoot: config.artifactsRoot,
    now,
    pollMs: config.pollMs,
    debounceMs: config.debounceMs,
  });

  /** @type {Map<string, Array<Record<string, any>>>} */
  const frameCache = new Map();
  const bus = new EventBus({
    bufferSize: config.eventBuffer,
    now,
    persist: async (sessionId, frame) => {
      await repos.sessions.appendEvent(sessionId, frame);
      const list = frameCache.get(sessionId) || [];
      list.push(frame);
      frameCache.set(sessionId, list);
      repos.messages.apply(frame);
    },
    loadFrames: (sessionId) => frameCache.get(sessionId) || [],
  });

  const workspace = new WorkspaceService({
    dataRoot: config.dataRoot,
    workspaceRoot: config.workspaceRoot,
    now,
  });
  const audit = new AuditLog({ dataRoot: config.dataRoot, now });
  const approvals = new ApprovalEngine({
    bus, audit, dataRoot: config.dataRoot, now, timeoutMs: config.approvalTimeoutMs,
  });
  const artifacts = new ArtifactStore({
    root: config.artifactsRoot, index: repos.artifacts, bus, audit, now,
  });
  const preview = new PreviewController({
    bus,
    sessions: repos.sessions,
    workspace,
    audit,
    now,
    pollMs: config.pollMs,
    debounceMs: config.debounceMs,
    unwatch: config.unwatch,
  });
  const hosts = new HostService({
    repo: repos.hosts, bus, audit, now, sessions: repos.sessions,
  });
  const plugins = new PluginBridge({
    repo: repos.plugins, bus, dataRoot: config.dataRoot, audit, sessions: repos.sessions,
  });
  const tools = new ToolRegistry();
  const engine = createEngine(config.engine, {
    now,
    previewDelayMs: config.pollMs * 2 + config.debounceMs + 120,
  });

  /** @type {Record<string, any>} */
  const ctx = {
    config,
    now,
    startedAt: now(),
    bus,
    repos,
    sessions: repos.sessions,
    messages: repos.messages,
    workspace,
    audit,
    approvals,
    artifacts,
    preview,
    hosts,
    plugins,
    tools,
    engine,
    counters: { call: 0, message: 0, turn: 0 },
    /** @type {Array<Record<string, any>>} */
    env: [],
    /** @type {Map<string, Array<Record<string, any>>>} */
    todos: new Map(),
    frameCache,
  };
  for (const builtin of createBuiltinTools(ctx)) {
    tools.register(builtin.descriptor, builtin.handler);
  }
  bus.snapshotProvider = (sessionId) => {
    if (!ctx.sessions.has(sessionId)) {
      return {
        session: null, messages: [], pending: [], preview: null, artifacts: [], mode: null,
      };
    }
    return buildSnapshot(ctx, sessionId, 200);
  };

  // 启动恢复：截断撕裂尾行 → 重建 seq / 投影 / 前缀记忆 / 预览监听
  /** @type {{message: number, call: number, turn: number}} */
  const idMax = { message: 0, call: 0, turn: 0 };
  for (const lite of repos.sessions.list()) {
    const sessionId = lite.id;
    const eventsFile = repos.sessions.fileOf(sessionId, 'events.jsonl');
    // eslint-disable-next-line no-await-in-loop
    await truncateTornTail(eventsFile);
    // eslint-disable-next-line no-await-in-loop
    const frames = /** @type {Array<Record<string, any>>} */ (await readJsonl(eventsFile));
    bus.hydrate(sessionId, frames);
    frameCache.set(sessionId, frames);
    repos.messages.rebuild(sessionId, frames);
    scanIdMaxima(frames, idMax);
    const session = repos.sessions.get(sessionId);
    if (session.lastSeq !== bus.lastSeq(sessionId)) {
      // eslint-disable-next-line no-await-in-loop
      await repos.sessions.patch(sessionId, { lastSeq: bus.lastSeq(sessionId) });
    }
    // eslint-disable-next-line no-await-in-loop
    await approvals.loadPrefixes(sessionId);
    if (session.workspace && session.workspace.boundRel !== undefined) {
      // eslint-disable-next-line no-await-in-loop
      await workspace.bind(sessionId, session.workspace.boundRel || '');
    }
    if (session.preview && session.preview.entry) {
      // eslint-disable-next-line no-await-in-loop
      await preview.watch(sessionId);
    }
    if (session.status === 'running') {
      // 进程重启会丢掉在途回合（引擎状态不落盘）：把会话放回 idle，避免永久"卡在运行中"。
      // eslint-disable-next-line no-await-in-loop
      await repos.sessions.patch(sessionId, {
        status: 'idle',
        engine: { kind: config.engine, turnId: null, ready: true },
      });
    }
  }
  if (repos.artifacts.list().length === 0) await repos.artifacts.rebuild();
  // 计数回填：`m_N` / `c_N` / `t_N` 是**进程内**计数器，重启后必须接续已持久化的序号，
  // 否则新回合会复用旧 id 并覆盖消息投影（表现为"最新一回合在控制台里消失"）。
  ctx.counters.message = idMax.message;
  ctx.counters.call = idMax.call;
  if (typeof ctx.engine.seedTurns === 'function') ctx.engine.seedTurns(idMax.turn);
  approvals.startAutoExpiry(5000);
  return ctx;
}

/**
 * 启动 HTTP 服务（随机端口友好）。
 * @param {Record<string, any>} config
 * @returns {Promise<{server: import('node:http').Server, port: number,
 *   ctx: Record<string, any>, url: string, close: () => Promise<void>}>}
 */
export async function startServer(config) {
  const ctx = await buildContext(config);
  const server = createServer(ctx);
  const port = await pickPort(config.port, config.portTries);
  await new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(port, config.host, () => {
      server.removeListener('error', reject);
      resolve(undefined);
    });
  });
  const address = server.address();
  const actualPort = typeof address === 'object' && address ? address.port : port;
  const displayHost = config.host === '0.0.0.0' || config.host === '::' ? '127.0.0.1' : config.host;
  const url = `http://${displayHost}:${actualPort}`;
  const close = async () => {
    ctx.preview.closeAll();
    ctx.approvals.startAutoExpiry();
    const done = new Promise((resolve) => {
      server.close(() => resolve(undefined));
    });
    // SSE 长连接不主动断开会让 close 永久等待：显式销毁
    if (typeof server.closeAllConnections === 'function') server.closeAllConnections();
    await done;
  };
  return {
    server, port: actualPort, ctx, url, close,
  };
}

/**
 * 种一个可预览的示例项目（`--demo`）。
 * @param {Record<string, any>} ctx
 * @returns {Promise<Record<string, any>>}
 */
export async function seedDemo(ctx) {
  const demoDir = path.join(ctx.workspace.resolveRoot(), 'demo');
  await ensureDir(demoDir);
  const entryFile = path.join(demoDir, 'index.html');
  const exists = await fsp.stat(entryFile).then(() => true, () => false);
  if (!exists) await fsp.writeFile(entryFile, DEMO_PAGE_V1, 'utf8');

  await ctx.plugins.register({
    pluginId: 'demo',
    contributions: [{
      contributionId: 'demo.hello',
      kind: 'view',
      title: '示例视图卡',
      capabilities: [],
      permissions: ['read:session'],
    }],
    views: [{
      viewId: 'demo.hello',
      title: '示例视图卡',
      entry: 'index.html',
      capabilities: [],
    }],
  });
  const viewDir = path.join(ctx.config.dataRoot, 'plugins', 'demo', 'demo.hello');
  await ensureDir(viewDir);
  await fsp.writeFile(path.join(viewDir, 'index.html'), DEMO_VIEW_HTML, 'utf8');

  const existing = ctx.sessions.list().find((session) => session.title === '示例：改主色');
  if (existing) {
    const session = ctx.sessions.get(existing.id);
    if (!session.preview || !session.preview.entry) {
      await ctx.preview.open(session.id, 'demo/index.html');
    }
    return session;
  }
  const session = await ctx.sessions.create({
    title: '示例：改主色',
    boundRel: '',
    mode: 'ASK',
    workspaceRoot: ctx.workspace.resolveRoot(),
  });
  await ctx.workspace.bind(session.id, '');
  await ctx.preview.open(session.id, 'demo/index.html');
  return ctx.sessions.get(session.id);
}

/**
 * CLI 主流程。
 * @param {string[]} argv
 * @returns {Promise<void>}
 */
async function main(argv) {
  /** @type {Record<string, any>} */
  let config;
  try {
    config = resolveConfig(argv);
  } catch (error) {
    const code = error instanceof AppError ? error.code : 'biz.invalid_args';
    process.stderr.write(`${code}: ${error instanceof Error ? error.message : String(error)}\n`);
    process.exit(1);
    return;
  }
  const app = await startServer(config);
  if (config.demo) await seedDemo(app.ctx);
  process.stdout.write(`qyra listening on ${app.url}\n`);
  if (!config.loopback) {
    process.stdout.write(`提示：监听 ${config.host}，已启用 --token 鉴权\n`);
  } else {
    process.stdout.write('提示：仅本机可访问（127.0.0.1）\n');
  }

  const shutdown = async () => {
    try {
      await app.close();
    } finally {
      process.exit(0);
    }
  };
  process.on('SIGINT', shutdown);
  process.on('SIGTERM', shutdown);
}

const invokedDirectly = process.argv[1]
  && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href;

if (invokedDirectly) {
  main(process.argv.slice(2)).catch((error) => {
    process.stderr.write(`biz.internal: ${error instanceof Error ? error.stack || error.message : String(error)}\n`);
    process.exit(1);
  });
}

export { DEFAULTS };
