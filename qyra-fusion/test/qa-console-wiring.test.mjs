/**
 * QA · 控制台"静态接线"核验（在无法点击的环境下替代 AC7 的一部分人工项）。
 *
 * 背景：本环境 CDP 鼠标事件会被拒（实现方提示②，**我按提示不把"点不动"当缺陷**），
 * 因此 AC7 的交互验收改为两条腿：
 *   1. 服务端语义 —— 已由 `qa-*.test.mjs` 的 RPC/SSE 用例覆盖；
 *   2. 前端接线 —— 本文件用**静态一致性**证明"点了会怎样"依赖的那条链路是通的：
 *      DOM id 存在、模块路径可解析、状态点样式选择器与 `dataset.state` 对得上、
 *      iframe 刷新用的是 `?v=<seq>`、且无任何外链资源。
 *
 * 这能抓出单元测试抓不到的一类真缺陷：`$('xxx')` 拼错 → 功能静默失效。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const PUBLIC = path.resolve(fileURLToPath(import.meta.url), '..', '..', 'public');

/**
 * @param {string} rel
 * @returns {Promise<string>}
 */
function read(rel) {
  return fsp.readFile(path.join(PUBLIC, rel), 'utf8');
}

/**
 * 从源码里抽 `$('id')` 与 `getElementById('id')` 引用。
 * @param {string} source
 * @returns {string[]}
 */
function domIdRefs(source) {
  const refs = new Set();
  for (const match of source.matchAll(/\$\('([a-zA-Z0-9_-]+)'\)/g)) refs.add(match[1]);
  for (const match of source.matchAll(/getElementById\('([a-zA-Z0-9_-]+)'\)/g)) refs.add(match[1]);
  return [...refs];
}

test('WIRE-1：app.js 引用的每个 DOM id 都在 index.html 中存在（防拼错静默失效）', async () => {
  const [html, app] = await Promise.all([read('index.html'), read('app.js')]);
  const ids = new Set([...html.matchAll(/\bid="([^"]+)"/g)].map((match) => match[1]));
  assert.ok(ids.size >= 30, `index.html 的 id 数量异常少：${ids.size}`);
  const refs = domIdRefs(app);
  assert.ok(refs.length >= 25, `app.js 的 DOM 引用数量异常少：${refs.length}`);
  const missing = refs.filter((id) => !ids.has(id));
  assert.deepEqual(missing, [], `app.js 引用了 index.html 中不存在的 id：${missing.join(',')}`);
});

test('WIRE-2：前端模块图可解析（app.js / sse-client.js / render.js 的每个 import 都落在 public/ 内）', async () => {
  const files = ['app.js', 'js/sse-client.js', 'js/render.js'];
  for (const file of files) {
    // eslint-disable-next-line no-await-in-loop
    const source = await read(file);
    const specifiers = [...source.matchAll(/(?:^|[\s{,(])from\s+['"]([^'"]+)['"]/g)].map((match) => match[1]);
    if (file === 'app.js') {
      assert.ok(specifiers.length >= 1, `${file} 应至少有一个 import`);
    }
    for (const specifier of specifiers) {
      assert.ok(
        specifier.startsWith('./') || specifier.startsWith('../'),
        `${file} 出现了非相对 import：${specifier}（浏览器端不允许裸模块）`,
      );
      const target = path.resolve(path.dirname(path.join(PUBLIC, file)), specifier);
      // eslint-disable-next-line no-await-in-loop
      const exists = await fsp.stat(target).then(() => true, () => false);
      assert.ok(exists, `${file} 的 import 目标不存在：${specifier} → ${target}`);
    }
  }
});

test('WIRE-3：连接状态点接线 —— #conn-state 的 class/data-state 与 CSS 选择器、app.js 赋值三方对齐（AC7④"变红"的前提）', async () => {
  const [html, css, app] = await Promise.all([read('index.html'), read('styles.css'), read('app.js')]);
  // DOM：状态点容器必须同时具备 .conn 与 data-state
  assert.match(html, /class="conn"[^>]*id="conn-state"[^>]*data-state=/,
    '#conn-state 必须是 class="conn" 且带 data-state（否则 CSS 变色规则永不命中）');
  // JS：必须把 state.conn 映射到 dataset.state
  assert.match(app, /conn\.dataset\.state\s*=/, 'app.js 必须把连接状态写入 #conn-state 的 dataset.state');
  // CSS：三种视觉态都必须有规则（open 绿 / connecting 黄 / closed 红）
  for (const [state, token] of [['open', '--ok'], ['connecting', '--warn'], ['closed', '--danger']]) {
    const pattern = new RegExp(`\\.conn\\[data-state="${state}"\\]\\s+\\.dot\\s*\\{\\s*background:\\s*var\\(${token.replace(/[-]/g, '\\-')}\\)`);
    assert.match(css, pattern, `缺少 .conn[data-state="${state}"] .dot 的 ${token} 变色规则`);
  }
});

test('WIRE-4：预览 iframe 用 ?v=<seq> 强制刷新（AC7"生成即刷新"的实现依据）', async () => {
  const [app, render, css, html] = await Promise.all([
    read('app.js'), read('js/render.js'), read('styles.css'), read('index.html'),
  ]);
  assert.match(render, /previewUrl|`\/preview\/\$\{encodeURIComponent\(sessionId\)\}/, 'render.js 应导出预览地址构造函数');
  assert.match(render, /\?v=\$\{version\}/, '预览地址必须带 ?v=<seq> 版本参数');
  assert.match(app, /\?v=\$\{version\}/, 'app.js 组装 iframe 地址时也必须带 ?v=<seq>');
  // 只改 src 不改 DOM 结构：应走 setAttribute('src', ...) 而非重建 iframe
  assert.match(app, /frame\.setAttribute\('src'/, '刷新应只改 iframe 的 src，避免丢滚动位置');
  assert.match(html, /id="preview-frame"/, 'index.html 应有 iframe#preview-frame');
  assert.ok(css.includes('.preview-frame'), 'styles.css 应有预览容器样式');
});

test('WIRE-5：public/ 无任何外链资源（AC7 + Q4 默认禁远程的前提）', async () => {
  const files = ['index.html', 'app.js', 'styles.css', 'js/sse-client.js', 'js/render.js'];
  for (const file of files) {
    // eslint-disable-next-line no-await-in-loop
    const source = await read(file);
    const offenders = [...source.matchAll(/(?:src|href)\s*=\s*["'](https?:)?\/\/[^"']+/gi)].map((match) => match[0]);
    assert.deepEqual(offenders, [], `${file} 含外链资源：${offenders.join(', ')}`);
    assert.equal(/url\(\s*["']?https?:/i.test(source), false, `${file} 的 CSS url() 指向远程`);
  }
});

test('WIRE-6：审批弹层元素与交互入口齐备（点击逻辑所需的 DOM 都在，缺一口即静默不可用）', async () => {
  const [html, app] = await Promise.all([read('index.html'), read('app.js')]);
  const ids = new Set([...html.matchAll(/\bid="([^"]+)"/g)].map((match) => match[1]));
  for (const id of ['approval-modal', 'approval-tool', 'approval-badge', 'approval-meta',
    'approval-summary', 'approval-once', 'approval-prefix', 'approval-deny']) {
    assert.ok(ids.has(id), `审批弹层缺元素 #${id}`);
  }
  // 三个按钮必须都绑了处理器（文案虽多，事件必须真实存在）
  for (const id of ['approval-once', 'approval-prefix', 'approval-deny']) {
    assert.match(app, new RegExp(`\\$\\('${id}'\\)`), `#${id} 未被 app.js 引用（按钮无处理器）`);
  }
  assert.match(app, /allow_once/, 'app.js 应提交 allow_once 决策');
  assert.match(app, /allow_prefix/, 'app.js 应提交 allow_prefix 决策');
  assert.match(app, /'deny'|"deny"/, 'app.js 应提交 deny 决策');
});
