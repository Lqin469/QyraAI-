/**
 * 工具注册表（描述符校验、保序、查重）+ 内置工具集。
 *
 * 能力词表 = 14 项（架构 §3.3 口径说明）。内置 9 个工具，覆盖
 * 只读 / 写入 / 执行 / 设备控制四类，保证 12 组模式判定有实际载体。
 */

import fsp from 'node:fs/promises';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { fail } from '../core/errors.mjs';
import { PERMISSION_POLICIES, READ_CAPABILITIES } from './policy.mjs';
import { PATH_ARG_KEYS } from './pathGate.mjs';

/** 能力词表（14 项，逐项对应 Aiqyll `ToolCapability` 枚举）。 */
export const CAPABILITIES = Object.freeze([
  'READ_WORKSPACE',
  'WRITE_WORKSPACE',
  'EXECUTE_COMMANDS',
  'NETWORK_READ',
  'NETWORK_WRITE',
  'READ_AGENT_CONFIG',
  'MODIFY_AGENT_CONFIG',
  'MODIFY_CONTAINER_ENV',
  'CONTROL_DEVICE',
  'READ_DEVICE_SCREEN',
  'USER_INTERACTION',
  'MODIFY_SESSION_STATE',
  'MODIFY_TODO_STATE',
  'EXTERNAL_TOOL',
]);

/** 描述符必填字段。 */
export const DESCRIPTOR_FIELDS = Object.freeze([
  'name', 'description', 'parameters', 'permissionPolicy', 'capabilities',
]);

/**
 * 校验工具描述符；不合法抛 `biz.invalid_tool_descriptor`。
 * @param {Record<string, any>} descriptor
 * @returns {Record<string, any>} 规范化后的副本
 */
export function validateDescriptor(descriptor) {
  if (!descriptor || typeof descriptor !== 'object') {
    throw fail('biz.invalid_tool_descriptor', '工具描述符必须是对象');
  }
  for (const field of DESCRIPTOR_FIELDS) {
    if (descriptor[field] === undefined) {
      throw fail('biz.invalid_tool_descriptor', `工具描述符缺少字段：${field}`);
    }
  }
  const name = String(descriptor.name || '');
  if (!/^[a-z][a-zA-Z0-9]*\.[a-z][a-zA-Z0-9_]*$/.test(name)) {
    throw fail('biz.invalid_tool_descriptor', `工具名不合法（应为 namespace.action 小写形式）：${name}`);
  }
  if (typeof descriptor.description !== 'string' || !descriptor.description.trim()) {
    throw fail('biz.invalid_tool_descriptor', `工具 ${name} 缺少中文描述`);
  }
  if (!descriptor.parameters || typeof descriptor.parameters !== 'object' || Array.isArray(descriptor.parameters)) {
    throw fail('biz.invalid_tool_descriptor', `工具 ${name} 的 parameters 必须是对象`);
  }
  if (!PERMISSION_POLICIES.includes(descriptor.permissionPolicy)) {
    throw fail(
      'biz.invalid_tool_descriptor',
      `工具 ${name} 的 permissionPolicy 不合法：${String(descriptor.permissionPolicy)}`,
    );
  }
  const capabilities = descriptor.capabilities;
  if (!Array.isArray(capabilities) || capabilities.length === 0) {
    throw fail('biz.invalid_tool_descriptor', `工具 ${name} 未声明 capabilities`);
  }
  for (const capability of capabilities) {
    if (!CAPABILITIES.includes(capability)) {
      throw fail('biz.invalid_tool_descriptor', `工具 ${name} 声明了未知能力：${String(capability)}`);
    }
  }
  // D8：带路径参数名却没声明工作区能力 ⇒ 视同"藏参数绕闸门"
  const pathParams = Object.keys(descriptor.parameters).filter((key) => PATH_ARG_KEYS.includes(key));
  if (pathParams.length > 0
    && !capabilities.includes('READ_WORKSPACE')
    && !capabilities.includes('WRITE_WORKSPACE')) {
    throw fail(
      'biz.invalid_tool_descriptor',
      `工具 ${name} 含路径参数（${pathParams.join(',')}）但未声明 READ_WORKSPACE/WRITE_WORKSPACE`,
    );
  }
  return {
    name,
    description: descriptor.description,
    parameters: descriptor.parameters,
    permissionPolicy: descriptor.permissionPolicy,
    capabilities: [...capabilities],
  };
}

/**
 * 工具注册表：保序、查重。
 */
export class ToolRegistry {
  constructor() {
    /** @type {string[]} */
    this.order = [];
    /** @type {Map<string, Record<string, any>>} */
    this.tools = new Map();
  }

  /**
   * @param {Record<string, any>} descriptor
   * @param {(args: Record<string, unknown>, ctx: Record<string, any>) => Promise<Record<string, any>>} handler
   * @returns {void}
   */
  register(descriptor, handler) {
    const normalized = validateDescriptor(descriptor);
    if (typeof handler !== 'function') {
      throw fail('biz.invalid_tool_descriptor', `工具 ${normalized.name} 缺少 execute`);
    }
    if (this.tools.has(normalized.name)) {
      throw fail('biz.duplicate_tool', `同名工具已注册：${normalized.name}`);
    }
    this.tools.set(normalized.name, { ...normalized, handler });
    this.order.push(normalized.name);
  }

  /**
   * @param {string} name
   * @returns {Record<string, any>}
   */
  get(name) {
    const tool = this.tools.get(String(name));
    if (!tool) throw fail('biz.unknown_tool', `工具未注册：${String(name)}`);
    return tool;
  }

  /**
   * @param {string} name
   * @returns {boolean}
   */
  has(name) {
    return this.tools.has(String(name));
  }

  /**
   * 按注册顺序返回描述符（不含 handler）。
   * @returns {Array<Record<string, any>>}
   */
  list() {
    return this.order.map((name) => {
      const tool = this.tools.get(name);
      return {
        name: tool.name,
        description: tool.description,
        parameters: tool.parameters,
        permissionPolicy: tool.permissionPolicy,
        capabilities: tool.capabilities,
      };
    });
  }
}

/**
 * @param {Record<string, any>} ctx
 * @param {string} key
 * @returns {string}
 */
function pathArg(ctx, key = 'path') {
  const abs = ctx.abs ? ctx.abs[key] : undefined;
  if (!abs) throw fail('biz.invalid_args', `缺少路径参数：${key}`);
  return abs;
}

/**
 * @param {Record<string, any>} ctx
 * @param {string} key
 * @returns {string}
 */
function relArg(ctx, key = 'path') {
  return ctx.container && ctx.container[key]
    ? String(ctx.container[key]).replace(/^\/root\/workspace\/?/, '')
    : '';
}

/**
 * 内置工具集。返回 `[{descriptor, handler}]`，由装配层逐个 `registry.register`。
 * @param {Record<string, any>=} ctx 装配上下文（handler 内部优先使用调用级 ctx）
 * @returns {Array<{descriptor: Record<string, any>, handler: Function}>}
 */
export function createBuiltinTools(ctx = {}) {
  /**
   * @param {string} rel
   * @param {string} content
   * @param {Record<string, any>} t
   * @returns {Promise<Record<string, any>>}
   */
  async function writeFileWithArtifact(abs, rel, content, t) {
    await fsp.mkdir(path.dirname(abs), { recursive: true });
    const buffer = Buffer.from(content, 'utf8');
    await fsp.writeFile(abs, buffer);
    const store = t.artifacts || ctx.artifacts;
    const segments = String(rel).split('/').filter(Boolean);
    const project = segments.length > 1 ? segments[0] : 'demo';
    const fileName = segments.length > 1 ? segments[segments.length - 1] : segments[0];
    let artifact = null;
    if (store) {
      artifact = await store.save({
        project,
        fileName,
        text: content,
        sessionId: t.session ? t.session.id : null,
        source: 'tool',
        turnId: t.turnId || null,
      });
    }
    return {
      ok: true,
      value: { path: rel, bytes: buffer.length, artifact },
      summary: `写入 ${rel}（${buffer.length} 字节）`,
      pathsTouched: [rel],
      bytesWritten: buffer.length,
    };
  }

  return [
    {
      descriptor: {
        name: 'fs.read',
        description: '读取工作区内文本文件',
        parameters: {
          path: { type: 'STRING', required: true, description: '工作区内相对路径' },
          offset: { type: 'NUMBER', required: false, description: '起始字符偏移' },
          limit: { type: 'NUMBER', required: false, description: '最多读取字符数' },
        },
        permissionPolicy: 'AUTO_APPROVE',
        capabilities: ['READ_WORKSPACE'],
      },
      handler: async (args, t) => {
        const abs = pathArg(t, 'path');
        const buffer = await fsp.readFile(abs);
        const text = buffer.toString('utf8');
        const offset = Math.max(0, Number(args.offset) || 0);
        const limit = Number(args.limit) > 0 ? Number(args.limit) : 0;
        const slice = limit ? text.slice(offset, offset + limit) : text.slice(offset);
        const rel = relArg(t, 'path');
        return {
          ok: true,
          value: {
            path: rel, text: slice, bytes: buffer.length, truncated: slice.length < text.length - offset,
          },
          summary: `读取 ${rel}（${buffer.length} 字节）`,
          pathsTouched: [rel],
          bytesWritten: 0,
        };
      },
    },
    {
      descriptor: {
        name: 'fs.list',
        description: '列出工作区内目录条目',
        parameters: {
          path: { type: 'STRING', required: false, description: '工作区内相对目录，缺省为会话绑定目录' },
        },
        permissionPolicy: 'AUTO_APPROVE',
        capabilities: ['READ_WORKSPACE'],
      },
      handler: async (args, t) => {
        const abs = t.abs && t.abs.path ? t.abs.path : t.boundDir;
        const entries = await fsp.readdir(abs, { withFileTypes: true }).catch(() => []);
        const items = entries.map((entry) => ({
          name: entry.name,
          type: entry.isDirectory() ? 'dir' : 'file',
        }));
        const rel = relArg(t, 'path') || '.';
        return {
          ok: true,
          value: { path: rel, entries: items },
          summary: `列出 ${rel}（${items.length} 项）`,
          pathsTouched: [rel],
          bytesWritten: 0,
        };
      },
    },
    {
      descriptor: {
        name: 'fs.write',
        description: '写入工作区文件',
        parameters: {
          path: { type: 'STRING', required: true, description: '工作区内相对路径' },
          content: { type: 'STRING', required: true, description: '文本内容' },
        },
        permissionPolicy: 'ASK',
        capabilities: ['WRITE_WORKSPACE'],
      },
      handler: async (args, t) => {
        const abs = pathArg(t, 'path');
        const rel = relArg(t, 'path');
        return writeFileWithArtifact(abs, rel, String(args.content == null ? '' : args.content), t);
      },
    },
    {
      descriptor: {
        name: 'fs.edit',
        description: '在工作区文件内做字符串替换',
        parameters: {
          path: { type: 'STRING', required: true, description: '工作区内相对路径' },
          find: { type: 'STRING', required: true, description: '待替换文本' },
          replace: { type: 'STRING', required: true, description: '替换后文本' },
        },
        permissionPolicy: 'ASK',
        capabilities: ['WRITE_WORKSPACE'],
      },
      handler: async (args, t) => {
        const abs = pathArg(t, 'path');
        const rel = relArg(t, 'path');
        const original = await fsp.readFile(abs, 'utf8').catch(() => null);
        if (original === null) {
          return {
            ok: false,
            errorCode: 'biz.not_found',
            summary: `文件不存在：${rel}`,
            pathsTouched: [],
            bytesWritten: 0,
          };
        }
        const find = String(args.find == null ? '' : args.find);
        if (!find || !original.includes(find)) {
          return {
            ok: false,
            errorCode: 'biz.invalid_args',
            summary: `未找到待替换文本：${find.slice(0, 40)}`,
            pathsTouched: [rel],
            bytesWritten: 0,
          };
        }
        const next = original.split(find).join(String(args.replace == null ? '' : args.replace));
        return writeFileWithArtifact(abs, rel, next, t);
      },
    },
    {
      descriptor: {
        name: 'shell.exec',
        description: '在工作区内执行命令（只接受 argv[]，强制 cwd）',
        parameters: {
          argv: { type: 'ARRAY', required: true, description: '命令与参数数组（不接受 shell 字符串）' },
          cwd: { type: 'STRING', required: false, description: '工作区内相对目录，缺省为会话绑定目录' },
          timeoutMs: { type: 'NUMBER', required: false, description: '超时毫秒，上限 30000' },
        },
        permissionPolicy: 'ASK',
        capabilities: ['EXECUTE_COMMANDS', 'WRITE_WORKSPACE'],
      },
      handler: async (args, t) => {
        const command = t.command;
        if (!command) throw fail('biz.invalid_args', '命令未通过闸门校验');
        const timeoutMs = Math.min(30000, Math.max(500, Number(args.timeoutMs) || 10000));
        const started = Date.now();
        const result = await runProcess(command.argv, command.cwd, timeoutMs);
        return {
          ok: result.code === 0,
          value: {
            code: result.code,
            stdout: result.stdout.slice(0, 8000),
            stderr: result.stderr.slice(0, 8000),
            cwd: command.containerCwd,
          },
          errorCode: result.code === 0 ? undefined : 'biz.internal',
          summary: `${command.argv.join(' ')} → exit ${result.code}（${Date.now() - started}ms）`,
          pathsTouched: [command.containerCwd.replace(/^\/root\/workspace\/?/, '') || '.'],
          bytesWritten: 0,
        };
      },
    },
    {
      descriptor: {
        name: 'search.grep',
        description: '在工作区内按关键字检索文本',
        parameters: {
          pattern: { type: 'STRING', required: true, description: '关键字或正则' },
          path: { type: 'STRING', required: false, description: '检索根（工作区内相对路径）' },
          limit: { type: 'NUMBER', required: false, description: '最多返回条数，默认 100' },
        },
        permissionPolicy: 'AUTO_APPROVE',
        capabilities: ['READ_WORKSPACE'],
      },
      handler: async (args, t) => {
        const root = t.abs && t.abs.path ? t.abs.path : t.boundDir;
        const limit = Math.max(1, Math.min(500, Number(args.limit) || 100));
        const matches = await grepTree(root, String(args.pattern || ''), limit);
        const rel = relArg(t, 'path') || '.';
        return {
          ok: true,
          value: { root: rel, matches, truncated: matches.length >= limit },
          summary: `检索 ${rel}：命中 ${matches.length} 条`,
          pathsTouched: [rel],
          bytesWritten: 0,
        };
      },
    },
    {
      descriptor: {
        name: 'todo.write',
        description: '写入会话待办清单',
        parameters: {
          items: { type: 'ARRAY', required: true, description: '待办数组（字符串或 {text,done}）' },
        },
        permissionPolicy: 'ASK',
        capabilities: ['MODIFY_TODO_STATE'],
      },
      handler: async (args, t) => {
        const items = (Array.isArray(args.items) ? args.items : []).map((item, index) => {
          if (typeof item === 'string') return { id: `todo_${index + 1}`, text: item, done: false };
          return {
            id: String(item?.id || `todo_${index + 1}`),
            text: String(item?.text || ''),
            done: Boolean(item?.done),
          };
        });
        const store = t.todos || ctx.todos;
        if (store && t.session) store.set(t.session.id, items);
        return {
          ok: true,
          value: { items },
          summary: `写入 ${items.length} 条待办`,
          pathsTouched: [],
          bytesWritten: 0,
        };
      },
    },
    {
      descriptor: {
        name: 'device.screen',
        description: '读取宿主设备屏幕快照（只读，宿主代理执行）',
        parameters: {
          format: { type: 'STRING', required: false, description: 'png|jpeg，缺省 png' },
        },
        permissionPolicy: 'AUTO_APPROVE',
        capabilities: ['READ_DEVICE_SCREEN'],
      },
      handler: async () => ({
        ok: true,
        value: {
          supported: false,
          note: '本期无原生能力：只做描述与审批语义，快照由壳（Flutter/Kotlin）代理',
        },
        summary: '设备屏幕快照（能力已声明，执行委托宿主）',
        pathsTouched: [],
        bytesWritten: 0,
      }),
    },
    {
      descriptor: {
        name: 'device.tap',
        description: '在宿主设备上点击坐标（危险：需要审批）',
        parameters: {
          x: { type: 'NUMBER', required: true, description: '横坐标' },
          y: { type: 'NUMBER', required: true, description: '纵坐标' },
        },
        permissionPolicy: 'ASK',
        capabilities: ['CONTROL_DEVICE'],
      },
      handler: async (args) => {
        const x = Number(args.x);
        const y = Number(args.y);
        if (!Number.isFinite(x) || !Number.isFinite(y)) {
          return {
            ok: false,
            errorCode: 'biz.invalid_args',
            summary: '坐标不合法',
            pathsTouched: [],
            bytesWritten: 0,
          };
        }
        return {
          ok: false,
          errorCode: 'perm.device_control_unavailable',
          summary: `设备控制执行委托宿主（点击 ${x},${y} 未执行）`,
          pathsTouched: [],
          bytesWritten: 0,
        };
      },
    },
  ];
}

/**
 * 执行子进程（无 shell 字符串，无 `shell:true`）。
 * @param {string[]} argv
 * @param {string} cwd
 * @param {number} timeoutMs
 * @returns {Promise<{code: number, stdout: string, stderr: string}>}
 */
function runProcess(argv, cwd, timeoutMs) {
  return new Promise((resolve) => {
    /** @type {string[]} */
    const stdout = [];
    /** @type {string[]} */
    const stderr = [];
    let settled = false;
    const child = spawn(argv[0], argv.slice(1), {
      cwd, shell: false, windowsHide: true,
    });
    const finish = (code) => {
      if (settled) return;
      settled = true;
      resolve({ code, stdout: stdout.join(''), stderr: stderr.join('') });
    };
    const timer = setTimeout(() => {
      child.kill('SIGKILL');
      finish(124);
    }, timeoutMs);
    if (typeof timer.unref === 'function') timer.unref();
    child.stdout.on('data', (chunk) => stdout.push(String(chunk)));
    child.stderr.on('data', (chunk) => stderr.push(String(chunk)));
    child.on('error', (error) => {
      clearTimeout(timer);
      stderr.push(String(error.message || error));
      finish(127);
    });
    child.on('close', (code) => {
      clearTimeout(timer);
      finish(code === null ? 1 : code);
    });
  });
}

/**
 * 有界递归检索（跳过重目录与二进制扩展）。
 * @param {string} root
 * @param {string} pattern
 * @param {number} limit
 * @returns {Promise<Array<{path: string, line: number, text: string}>>}
 */
async function grepTree(root, pattern, limit) {
  if (!pattern) return [];
  /** @type {RegExp|null} */
  let matcher = null;
  try {
    matcher = new RegExp(pattern, 'i');
  } catch {
    matcher = null;
  }
  const skip = new Set(['node_modules', '.git', '.data', 'dist', 'build']);
  /** @type {Array<{path: string, line: number, text: string}>} */
  const out = [];
  /** @type {Array<{dir: string, depth: number}>} */
  const queue = [{ dir: root, depth: 0 }];
  while (queue.length && out.length < limit) {
    const { dir, depth } = queue.shift();
    if (depth > 8) continue;
    // eslint-disable-next-line no-await-in-loop
    const entries = await fsp.readdir(dir, { withFileTypes: true }).catch(() => []);
    for (const entry of entries) {
      if (out.length >= limit) break;
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) {
        if (skip.has(entry.name)) continue;
        queue.push({ dir: full, depth: depth + 1 });
        continue;
      }
      if (!entry.isFile()) continue;
      if (!/\.(mjs|js|ts|tsx|jsx|json|md|txt|html|css|kt|dart|py|go|rs|java|yml|yaml)$/i.test(entry.name)) continue;
      // eslint-disable-next-line no-await-in-loop
      const buffer = await fsp.readFile(full).catch(() => null);
      if (!buffer || buffer.length > 262144) continue;
      const lines = buffer.toString('utf8').split('\n');
      for (let index = 0; index < lines.length; index += 1) {
        const line = lines[index];
        const hit = matcher ? matcher.test(line) : line.toLowerCase().includes(pattern.toLowerCase());
        if (!hit) continue;
        out.push({
          path: path.relative(root, full).split(path.sep).join('/'),
          line: index + 1,
          text: line.slice(0, 240),
        });
        if (out.length >= limit) break;
      }
    }
  }
  return out;
}

/** READ 能力清单透传（供 capability 段文档化）。 */
export { READ_CAPABILITIES };
