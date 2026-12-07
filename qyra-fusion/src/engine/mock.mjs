/**
 * 确定性模拟执行器：固定脚本化回合（含工具调用 / 审批 / 产物 / 预览事件）。
 *
 * 两个脚本：
 * - `SCRIPT_A`：流式思考 → `fs.write`（ASK 审批）→ 获批后写盘 → `artifact.created` → `preview.refresh` → `end`。
 * - `SCRIPT_B`：计划说明 → `device.tap`（`CONTROL_DEVICE`）→ PLAN 拦截 / ASK 弹层 → `end`。
 *
 * 本文件不含任何模型客户端（PRD 6.1-6）。
 */

import { EngineAdapter, registerEngine } from './adapter.mjs';
import { describe } from '../core/errors.mjs';

/** 示例项目首页（主色 `--accent`，方便演示"改主色"）。 */
export const DEMO_PAGE_V1 = `<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>QyraAI 示例项目</title>
  <style>
    :root { --accent: #6b7280; --bg: #14161a; --fg: #e6e8ec; }
    * { box-sizing: border-box; }
    body {
      margin: 0; min-height: 100vh; display: grid; place-items: center;
      background: var(--bg); color: var(--fg);
      font-family: ui-sans-serif, system-ui, "Segoe UI", "PingFang SC", sans-serif;
    }
    .card { padding: 32px 36px; border: 1px solid #2a2f36; border-radius: 12px; background: #191c21; }
    h1 { font-size: 18px; margin: 0 0 8px; letter-spacing: 0.02em; }
    p { margin: 0 0 20px; color: #9aa4b2; font-size: 13px; }
    button {
      padding: 10px 18px; border-radius: 8px; border: 0; cursor: pointer;
      background: var(--accent); color: #fff; font-size: 14px;
    }
    code { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; color: #9aa4b2; }
  </style>
</head>
<body>
  <main class="card">
    <h1>QyraAI 示例项目</h1>
    <p>主色当前为 <code>--accent: #6b7280</code>（中性灰）。</p>
    <button type="button">主色按钮</button>
  </main>
</body>
</html>
`;

/** 改主色后的版本（演示 `preview.refresh`）。 */
export const DEMO_PAGE_V2 = DEMO_PAGE_V1.replace('--accent: #6b7280;', '--accent: #2f6fed;')
  .replace('主色当前为 <code>--accent: #6b7280</code>（中性灰）。', '主色已改为 <code>--accent: #2f6fed</code>（品牌蓝）。');

/** 脚本 A：普通写文件回合。 */
export const SCRIPT_A = Object.freeze([
  { kind: 'delta', chunks: ['好的，', '我先看一下首页的样式。', '主色写在 ', '`--accent` 变量里。'] },
  { kind: 'complete' },
  {
    kind: 'tool',
    toolName: 'fs.write',
    args: { path: 'demo/index.html', content: DEMO_PAGE_V2 },
  },
  { kind: 'delta', chunks: ['已把主色改成 ', '#2f6fed', '，预览正在刷新。'] },
  { kind: 'complete' },
  { kind: 'end', reason: 'done' },
]);

/** 脚本 B：设备控制回合（验证 PLAN 拦截与 AUTO 强制 ASK）。 */
export const SCRIPT_B = Object.freeze([
  { kind: 'delta', chunks: ['这一步需要点一下屏幕：', '坐标 (100, 200)。'] },
  { kind: 'complete' },
  { kind: 'tool', toolName: 'device.tap', args: { x: 100, y: 200 } },
  { kind: 'delta', chunks: ['设备控制属于危险能力，', '需要你的确认。'] },
  { kind: 'complete' },
  { kind: 'end', reason: 'done' },
]);

/**
 * @param {number} ms
 * @returns {Promise<void>}
 */
function sleep(ms) {
  if (!ms) return Promise.resolve();
  return new Promise((resolve) => {
    const timer = setTimeout(resolve, ms);
    if (typeof timer.unref === 'function') timer.unref();
  });
}

/**
 * 按提示词选择脚本（确定性规则，不含模型）。
 * @param {string} text
 * @returns {'A'|'B'}
 */
export function scriptFor(text) {
  return /(点击|点一下|tap|屏幕|设备|device)/i.test(String(text || '')) ? 'B' : 'A';
}

export class MockEngine extends EngineAdapter {
  /**
   * @param {{now?: () => number, stepDelayMs?: number, scripts?: Record<string, readonly any[]>=,
   *   seedDemoPage?: string}} options
   */
  constructor(options = {}) {
    super({ kind: 'mock' });
    this.now = typeof options.now === 'function' ? options.now : Date.now;
    this.stepDelayMs = Number.isFinite(options.stepDelayMs) ? Number(options.stepDelayMs) : 2;
    // 等待一次「双次确认轮询 + debounce」的窗口，保证 preview.refresh 落在 end 之前
    this.previewDelayMs = Number.isFinite(options.previewDelayMs) ? Number(options.previewDelayMs) : 750;
    /** @type {Map<string, readonly any[]>} */
    this.scripts = new Map(Object.entries(options.scripts || { A: SCRIPT_A, B: SCRIPT_B }));
    /** @type {Map<string, Record<string, any>>} */
    this.turns = new Map();
    /** @type {Map<string, Array<{callId: string, resolve: Function}>>} */
    this.waiters = new Map();
    this.counter = 0;
  }

  /**
   * 回填回合计数：`turnId` 决定助手消息 id（`m_<turnId>`），重启后必须接续。
   * @param {number} count
   * @returns {void}
   */
  seedTurns(count) {
    const parsed = Number(count);
    if (Number.isFinite(parsed) && parsed > this.counter) this.counter = Math.floor(parsed);
  }

  /**
   * @returns {{ok: boolean, kind: string, ready: boolean, detail: string}}
   */
  probe() {
    return {
      ok: true, kind: 'mock', ready: true, detail: '确定性模拟引擎（无模型调用）',
    };
  }

  /**
   * @param {{session: Record<string, any>, text: string, mode: string,
   *   emit: Function, runTool: Function, end: Function, script?: string}} input
   * @returns {string} turnId（受理即返回）
   */
  startTurn(input) {
    this.counter += 1;
    const turnId = `t_${this.counter}`;
    const key = input.script || scriptFor(input.text);
    const script = this.scripts.get(String(key)) || this.scripts.get('A') || [];
    /** @type {Record<string, any>} */
    const state = {
      turnId,
      sessionId: input.session.id,
      script,
      input,
      cancelled: false,
      done: false,
    };
    this.turns.set(turnId, state);
    this._run(state).catch(() => {});
    return turnId;
  }

  /**
   * @param {Record<string, any>} state
   * @returns {Promise<void>}
   */
  async _run(state) {
    const { input } = state;
    const messageId = `m_${state.turnId}`;
    let revision = 0;
    let toolDenied = null;
    let endReason = 'done';
    const emit = input.emit;
    /** @param {string} chunk */
    const delta = async (chunk) => {
      revision += 1;
      await emit('message.delta', { messageId, chunk, revision });
    };
    await emit('message.created', {
      messageId,
      role: 'assistant',
      text: '',
      at: new Date(this.now()).toISOString(),
    });
    for (const step of state.script) {
      if (state.cancelled) break;
      if (step.kind === 'delay') {
        // eslint-disable-next-line no-await-in-loop
        await sleep(step.ms || 0);
      } else if (step.kind === 'delta') {
        for (const chunk of step.chunks) {
          if (state.cancelled) break;
          // eslint-disable-next-line no-await-in-loop
          await delta(chunk);
          // eslint-disable-next-line no-await-in-loop
          await sleep(this.stepDelayMs);
        }
      } else if (step.kind === 'complete') {
        // eslint-disable-next-line no-await-in-loop
        await emit('message.completed', { messageId, revision });
      } else if (step.kind === 'end') {
        endReason = step.reason || 'done';
      } else if (step.kind === 'tool') {
        // eslint-disable-next-line no-await-in-loop
        const result = await input.runTool({
          toolName: step.toolName,
          args: step.args,
          turnId: state.turnId,
        });
        if (result && result.status === 'approval_required') {
          // eslint-disable-next-line no-await-in-loop
          const resumed = await this._waitForTool(state, result.callId);
          const ok = resumed && resumed.ok !== false;
          if (!ok) {
            toolDenied = (resumed && resumed.error && resumed.error.code) || 'policy.denied_by_user';
            break;
          }
        } else if (result && (result.status === 'denied' || result.ok === false)) {
          toolDenied = (result.code || (result.error && result.error.code) || 'biz.internal');
          break;
        }
        // 给「双次确认轮询 + debounce」留出窗口，让 preview.refresh 先于 end
        // eslint-disable-next-line no-await-in-loop
        await sleep(this.previewDelayMs);
      }
    }
    if (state.cancelled) {
      await input.end('denied');
      this._cleanup(state);
      return;
    }
    if (toolDenied) {
      const meta = describe(toolDenied);
      await input.error({
        code: meta.code,
        message: meta.message,
        retryable: Boolean(meta.retryable),
      });
      await input.end('denied');
      this._cleanup(state);
      return;
    }
    await input.end(endReason);
    this._cleanup(state);
  }

  /**
   * 等待内核执行完挂起的工具调用（审批通过/拒绝/超时都会 resolve）。
   * @param {Record<string, any>} state
   * @param {string} callId
   * @returns {Promise<Record<string, any>>}
   */
  _waitForTool(state, callId) {
    return new Promise((resolve) => {
      const list = this.waiters.get(state.turnId) || [];
      list.push({ callId, resolve });
      this.waiters.set(state.turnId, list);
      state.waiting = callId;
    });
  }

  /**
   * @param {string} sessionId
   * @param {string} callId
   * @param {Record<string, any>} result
   * @returns {void}
   */
  resolveToolCall(sessionId, callId, result) {
    void sessionId;
    for (const [turnId, list] of this.waiters.entries()) {
      const index = list.findIndex((item) => item.callId === String(callId));
      if (index === -1) continue;
      const [waiter] = list.splice(index, 1);
      if (list.length === 0) this.waiters.delete(turnId);
      waiter.resolve(result || { ok: false });
      return;
    }
  }

  /**
   * @param {string} sessionId
   * @param {string} turnId
   * @returns {void}
   */
  cancelTurn(sessionId, turnId) {
    const state = this.turns.get(turnId) || [...this.turns.values()]
      .find((item) => item.sessionId === sessionId && !item.done);
    if (!state) return;
    state.cancelled = true;
    const list = this.waiters.get(state.turnId) || [];
    for (const waiter of list) {
      waiter.resolve({ ok: false, error: { code: 'policy.denied_by_user' } });
    }
    this.waiters.delete(state.turnId);
  }

  /**
   * @param {Record<string, any>} state
   * @returns {void}
   */
  _cleanup(state) {
    state.done = true;
    this.turns.delete(state.turnId);
    this.waiters.delete(state.turnId);
  }

  /**
   * 当前活跃回合数（测试用）。
   * @returns {number}
   */
  activeTurns() {
    return this.turns.size;
  }
}

registerEngine('mock', (options) => new MockEngine(options));
