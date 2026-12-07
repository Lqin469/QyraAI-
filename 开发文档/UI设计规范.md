# UI设计规范 · QyraAI 控制台

> 位置：`<项目源码根>/开发文档/UI设计规范.md`
> 建此文档的原因：本项目**涉及 UI**（Web 控制台三栏 + 审批弹层 + 预览三模式，桌面与 Android WebView 共用同一份 `assets/public`），按规范必须建。
> **唯一权威来源**：`qyra-fusion/public/styles.css`（498 行）。本文件所有数值均为该文件**实测值**，不含臆造色值／字号。改 UI 必须先改 `styles.css`，再回写本文件。
> 共用关系：`android/app/src/main/assets/public/` 与 `qyra-fusion/public/` 是同一份控制台（`index.html`、`styles.css`、`app.js`、`js/sse-client.js`、`js/render.js`），**不存在两套样式**。

---

## 一、设计不变量（硬约束，违反即视为缺陷）

| # | 约束 | 依据 |
|---|---|---|
| 1 | **零外链**：无 CDN、无外部字体、无图标库、无远程图片；图形一律用 CSS 或文本符号绘制 | `styles.css:1-2` 文件头注释；QA `AC7` 断言 `public/` 无外链、CSP `default-src 'self'; connect-src 'self'` |
| 2 | **单主题**：仅深色主题，无浅色变体、无主题切换 | `:root` 只给出一套 token（`styles.css:4-22`） |
| 3 | **单主色强调**：全站仅一个强调色 `--accent`；状态色（warn / danger / ok）只用于状态语义，不得用作装饰 | `styles.css:13-17` |
| 4 | **等宽字体只给“机器产物”**：路径、工具名、参数值、ID、字节数、阶段代号一律 `--font-mono`；正文用 `--font-sans` | `.mono` / `.card-path` / `.approval-tool` / `.session-meta` / `.chip-type` |
| 5 | **`hidden` 必须压过组件 display**：`[hidden] { display: none !important; }` | `styles.css:26-27`（否则 `.banner{display:flex}` 会让横幅常驻） |
| 6 | **窄屏不牺牲预览**：≤1080px 仍保三栏；预览栏保底 240px，不得把预览/产物整块隐藏 | `styles.css:481-484` 注释 + 媒体查询 |

---

## 二、色彩 Token

| Token | 值 | 用途（实测使用位置） |
|---|---|---|
| `--bg` | `#0f1115` | 页面底色（`html,body`） |
| `--panel` | `#15181d` | 顶栏、中栏、左栏、输入区、审批弹层底色 |
| `--panel-2` | `#191c21` | 右栏底色、消息气泡、工具卡/产物卡、下拉框、`textarea`、胶囊容器 |
| `--line` | `#262b33` | 常规分隔线 / 卡片描边 / 表头下边线 |
| `--line-strong` | `#333a44` | 强调描边：胶囊容器、`select`、`textarea`、徽标、审批弹层边框 |
| `--fg` | `#e6e8ec` | 主文本 |
| `--fg-dim` | `#c2c8d2` | 次级文本、参数值、按钮默认字色 |
| `--muted` | `#98a2b3` | 弱文本：分组标题、字段标签、空态、元信息 |
| `--accent` | `#4f8cff` | **主色**：品牌方块、选中胶囊字底、主按钮、流式光标、链接 |
| `--accent-dim` | `#2a4f96` | 主色弱化：选中胶囊底、聚焦描边、用户气泡描边、链接下划线点 |
| `--warn` | `#d1a24a` | 需注意：审批徽标、阶段被拦截、警告横幅、`connecting` 状态点 |
| `--danger` | `#d05a52` | 危险：拒绝按钮、`closed` 状态点、危险能力警示、`banner[data-tone=danger]` |
| `--ok` | `#5dbb84` | 正常：已连接状态点、成功徽标、`tone-ok` 会话点 |

### 2.1 硬编码补充色（未进 token，改动时需同步本表）

| 值 | 用途 |
|---|---|
| `#fff` | 主按钮字色、选中胶囊字色、`.linklike:hover` |
| `#6a9cff` | `.btn-primary:hover`（主色 hover 提亮） |
| `#1b2333` | 选中会话项底色 / 用户消息气泡底色 |
| `#20242b` | `.chip-type` 类型标签底色 |
| `#1b1f26` | `.artifact-item:hover` |
| `#0b0d10` | 预览 iframe 容器与 iframe 底色（比分栏更暗，形成“画布”层次） |
| `#2a3038` | 滚动条滑块 |
| `rgba(79,140,255,0.14)` | 品牌方块外发光（`box-shadow 0 0 0 3px`） |
| `rgba(8,10,13,0.62)` | 审批弹层 `::backdrop` |
| `rgba(0,0,0,0.55)` + `0 24px 60px` | 审批弹层投影 |
| `rgba(x,0.08/0.1)` | 各语义徽标/横幅的极淡底色（accent / ok / warn / danger 各一套） |

### 2.2 色值语义映射

| 语义 | 承接 token | 落地形态 |
|---|---|---|
| 主色强调 | `--accent` / `--accent-dim` | 选中胶囊、主按钮、流式光标、`.linklike`、`badge-accent` |
| 成功 / 就绪 | `--ok` | 连接点、`badge-ok`、会话点 `tone-ok` |
| 待确认 / 受拦截 | `--warn` | `badge-warn`、阶段徽标被拦截态、`banner` 默认色、审批徽标 |
| 失败 / 危险 | `--danger` | `btn-danger`、`badge-danger`、`banner[data-tone=danger]`、连接 `closed` |
| 中性 / 未知 | `--muted` | 空态、弱标签、`badge-muted`、连接点默认色 |

---

## 三、字体与字号刻度

| 项 | 值 | 用途 |
|---|---|---|
| 正文字族 | `ui-sans-serif, system-ui, "Segoe UI", "PingFang SC", "Microsoft YaHei", sans-serif` | 全部正文与按钮 |
| 等宽字族 | `ui-monospace, SFMono-Regular, "SF Mono", Menlo, Consolas, "Liberation Mono", monospace` | 路径 / 工具 / 参数 / ID / 字节数 / 阶段代号 |
| 基准字号 | `13px` | `html, body` |
| 行高 | `1.5` | 全局 |
| 抗锯齿 | `-webkit-font-smoothing: antialiased` | 全局 |
| `.mono` | `11.5px`，`letter-spacing: -0.01em` | 单调排版段落 |
| 10px | `.chip-type`、`.session-group`(10.5px)、`.msg-role`(10.5px)、`.badge`(10.5px)、`.artifact-size`(10.5px) | 最小刻度：仅限短标签，不得用于句子 |
| 11–11.5px | `.card-path`、`.card-args`、`.approval-meta`、`.hint`、`.field-label`、`.conn`、`.col-title` | 辅助信息 |
| 12–12.5px | `.btn`(12)、`.select`(12)、`.msg[data-role=system]`(12)、`.session-name`(12.5)、`.approval-summary`(12.5)、`.banner`(12) | 控件与次级内容 |
| 13px | `.chat-title`、`textarea#prompt-input` | 主标题与输入 |
| 字重 | 仅 `600` 一处（`.brand-name`、`.chat-title`）；其余默认 | 不引入 700 |

> 规范：**不新增字号刻度**。需要强调时用 `--fg` / `--fg-dim` / 颜色与字重 600，不加新尺寸。

---

## 四、圆角 / 阴影 / 间距

| Token | 值 | 用途 |
|---|---|---|
| `--radius` | `8px` | 按钮、卡片、输入框、下拉框、会话项、产物项、审批信息块、胶囊容器 |
| `--radius-lg` | `12px` | 仅审批弹层 `dialog.approval` |
| 其他圆角 | `999px`（`.badge` 胶囊）、`4px`（`.chip-type`）、`2px`（`.brand-mark`）、`6px`（滚动条滑块）、`50%`（状态点） | 固定，勿改 |

| 间距 | 值 | 位置 |
|---|---|---|
| 顶栏高 | `50px`，内边距 `0 16px`，`gap 16px` | `.topbar` |
| 栏头高 | `38px`，内边距 `0 12px`（对话头 `0 14px`） | `.col-head` / `.chat-head` |
| 三栏列宽 | `236px / minmax(0,1fr) / minmax(320px,40%)`，`gap 0`，靠 `border` 分隔 | `.layout` |
| 对话流 | `padding 14px`，`gap 12px` | `.stream` |
| 输入区 | `padding 10px 14px 12px`，`gap 8px` | `.composer` |
| 卡片 | `padding 10px 12px`，`gap 8px` | `.card` |
| 预览容器 | `min-height 180px` | `.preview-frame` |
| 产物区 | `max-height 44%`、`min-height 132px` | `.artifacts` |
| 审批弹层 | 宽 `min(560px, 92vw)`；内边距 `16px 18px 14px`；`gap 10px` | `dialog.approval` / `.approval-inner` |
| 审批信息块 | `grid-template-columns: 76px minmax(0,1fr)`，`gap 4px 10px`，`padding 10px` | `.approval-meta` |
| 消息最大宽 | `92%` | `.msg` |
| 滚动条 | 宽 `10px`，滑块 `border: 2px solid var(--panel)` | `::-webkit-scrollbar` |

---

## 五、布局结构

```
┌─────────────────────────────── 顶栏 .topbar (50px) ───────────────────────────────┐
│ 品牌方块+QyraAI+“内核控制台”  │  模式胶囊(DENY/PLAN/ASK/AUTO)  │ 主机下拉 │ ●状态 │ 重连 │
├──────────────────────── 横幅 .banner（默认 hidden，warn / danger 两 tone）─────────┤
│ 左栏 236px         │  中栏 minmax(0,1fr)                │  右栏 minmax(320px,40%)   │
│ 会话（分组+状态点） │  会话标题 + 元信息                  │  预览 + 阶段徽标 + 三模式  │
│ +「新建」          │  对话流（消息/工具卡/产物卡）        │  iframe（#0b0d10 画布）   │
│ 会话列表           │                                    │  产物列表（max 44%）      │
│ 会话统计（col-foot）│  输入栏（textarea + 提示 + 发送）    │                          │
└───────────────────────────────────────────────────────────────────────────────────┘
                                  审批弹层（原生 <dialog>，非页面内浮层）
```

| 分区 | 实现位置 | 规范要点 |
|---|---|---|
| 顶栏 | `index.html:10-30` | 三段 flex：左品牌、中模式胶囊居中（`.topbar-mid` 用 `justify-content:center`）、右主机/连接/重连 |
| 横幅 | `index.html:32-35` | 默认 `hidden`；`data-tone="danger"` 切换 danger 配色；必有「知道了」关闭按钮 |
| 三栏 | `index.html:37-82` | 用 `grid`，左/右栏靠 `border-right` / `border-left` 分隔，**不用 gap** |
| 右栏 | 同上 | 垂直三段：`.preview-head`（38px）→ `.preview-frame`（flex:1）→ `.artifacts`（max 44%，min 132px） |

### 5.1 响应式

| 断点 | 变化 | 出处 |
|---|---|---|
| `max-width: 1080px` | 列宽 `176px / 1fr / minmax(240px,32%)`；顶栏 `gap 10px`、`padding 0 12px`；隐藏 `.brand-sub`；隐藏 `.route`（产物根路径）；隐藏 `.preview-head .col-title`（“预览”二字）；胶囊内边距 `4px 7px`；阶段徽标 `10.5px`；`.stream`/`.composer` 内边距收窄 | `styles.css:483-498` |
| 无其他断点 | 不设移动端第二套布局；窄屏仍保三栏 | 同上注释：「改主色」演示必须始终能看到预览 |

---

## 六、组件规范

### 6.1 顶栏模式胶囊（`.segmented`）

| 项 | 规范 |
|---|---|
| 四档文案 | `DENY` / `PLAN` / `ASK` / `AUTO`（`app.js:19`） |
| 形态 | 内联按钮组，`border 1px --line-strong`，容器圆角 `--radius`，容器底 `--panel-2`，按钮间 `1px --line` 竖分隔，末项无右边线 |
| 未选中 | 字色 `--muted`，等宽字体 `11.5px`，`letter-spacing .04em`，内边距 `6px 14px` |
| hover | 字色转 `--fg` |
| 选中 | `aria-pressed="true"` → 底 `--accent-dim`，字 `#fff` |
| 小号变体 | `.segmented-sm` → 内边距 `4px 10px`、字号 `11px`（预览三模式用） |
| 提示 | 当前模式的中文解释写在输入栏 `.hint`（`MODE_HINT[mode]`），不放进胶囊 |

### 6.2 连接状态点（`.conn` + `.dot`）

| `data-state` | 点色 | 文字色 | 文案 |
|---|---|---|---|
| `idle`（默认） | `--muted` | `--muted` | 未连接 |
| `open` | `--ok` | `--fg-dim` | 已连接 |
| `connecting` | `--warn` | `--muted` | 连接中 / 重连中 |
| `closed` | `--danger` | `--danger` | 已断开 |

- 点尺寸 `7×7px`、`border-radius 50%`；文案 `11.5px`；右侧必有「重连」按钮（`.btn-ghost`）。
- 三方对齐是硬要求：`class` / `data-state` / CSS 选择器必须一一对应（QA `WIRE-3` 已断言）。

### 6.3 会话项（`.session-item`）

| 态 | 规范 |
|---|---|
| 默认 | 透明底 + 透明描边，`padding 8px 10px`，圆角 `--radius` |
| hover | 底 `--panel-2` |
| 选中 | `aria-current="true"` → 描边 `--accent-dim`，底 `#1b2333` |
| 内容 | 名称（`12.5px`，单行省略）+ 状态点（`.dot.tone-ok/warn/danger/muted`）+ 元信息（`.session-meta`，等宽 `10.5px`） |
| 分组标题 | `.session-group`：`--muted`、`10.5px`、`letter-spacing .08em`、`padding 8px 8px 4px` |

### 6.4 消息（`.msg`）

| 角色 | 规范 |
|---|---|
| 助手（默认） | 气泡底 `--panel-2`、描边 `--line`、`padding 9px 12px`、圆角 `--radius`、`white-space: pre-wrap`、`word-break: break-word` |
| 用户 | `data-role="user"` → 右对齐（`align-self: flex-end`），气泡底 `#1b2333`、描边 `--accent-dim` |
| 系统 | `data-role="system"` → 字色 `--muted`、`12px`、无强调底 |
| 角色标签 | `.msg-role` 等宽 `10.5px`、大写感（`letter-spacing .08em`）、`--muted` |
| 流式光标 | `.msg-streaming .msg-body::after` → `6×13px` 方块、`--accent`、`animation: caret 1s steps(1) infinite` |
| 消息宽 | `max-width 92%` |

### 6.5 工具卡 / 产物卡（`.card`）

| 元素 | 规范 |
|---|---|
| 容器 | 描边 `--line`、底 `--panel-2`、圆角 `--radius`、`padding 10px 12px`、纵向 `gap 8px` |
| `card-head` | 横向 flex + `flex-wrap`、`gap 8px`（工具名 + 状态徽标 + 耗时） |
| `card-title`（工具名） | `--font-mono` `12px` `--fg` |
| `card-path` | `--font-mono` `11px` `--muted`，`word-break: break-all` |
| `card-args` | 两列 grid：`max-content minmax(0,1fr)`，`gap 2px 10px`，`11px`；键 `.k` = `--muted`，值 `.v` = `--fg-dim`，截断值 `.v-long` = `--muted` |
| `card-foot` | `11px` `--muted`（耗时 / 字节数 / 结果摘要） |
| 终态 | 工具卡必须收敛到唯一终态（成功「完成 xxx ms」/ 失败 / 「已被 PLAN 拦截」/ 已拒绝），禁止长期停在「已批准」（D1 修复项） |
| 产物卡 | `.artifact-card` 标题用 `--fg`；`.chip-type` 类型标签：等宽 `10px`、`min-width 34px`、`padding 1px 6px`、圆角 `4px`、底 `#20242b`、描边 `--line-strong` |

### 6.6 徽标（`.badge`）

| 类 | 字色 / 描边 / 底 | 语义 |
|---|---|---|
| `.badge`（基类） | `--muted` / `--line-strong` / 透明 | 中性 |
| `.badge-accent` | `--accent` / `--accent-dim` / `rgba(79,140,255,.08)` | 主色态（如当前模式） |
| `.badge-ok` | `--ok` / `rgba(93,187,132,.4)` / `rgba(93,187,132,.08)` | 成功 |
| `.badge-warn` | `--warn` / `rgba(209,162,74,.45)` / `rgba(209,162,74,.08)` | 待确认 / 受拦截 |
| `.badge-danger` | `--danger` / `rgba(208,90,82,.45)` / `rgba(208,90,82,.08)` | 失败 / 危险 |
| `.badge-muted` | `--muted` | 弱（如阶段徽标常态） |

- 徽标形态：`border-radius 999px`、`padding 1px 7px`、等宽 `10.5px`、`gap 4px`、`white-space: nowrap`。
- **阶段徽标**：文案 `"<PHASE> · <中文标签>"`（如 `AWAITING_CONFIRM · 待确认`）；被拦截时 `badge-warn`，否则 `badge-muted`（`app.js:159-165`）。四阶段：`IDLE` → `GENERATING_UI` → `AWAITING_CONFIRM` / 失败分支。

### 6.7 预览区（右栏上半）

| 元素 | 规范 |
|---|---|
| 头部 | `.preview-head`：`col-title`「预览」+ 阶段徽标 + spacer + 三模式胶囊 |
| 三模式 | `INTERACT` / `PICK` / `DRAW`（`app.js:20` `PREVIEW_MODES`），默认 `INTERACT`；按钮文案取 `PREVIEW_MODE_LABEL`，`title` 为「预览交互模式：<中文名>」 |
| iframe | 绝对定位铺满容器，`border 0`，容器与 iframe 底均 `#0b0d10`；`sandbox="allow-scripts allow-same-origin"`（同源是 PICK/DRAW 的前提） |
| 空态 | `.empty` 绝对居中、`--muted`、`12px`、`padding 20px`，文案「尚未打开预览。告诉助手“改主色”，批准写入后这里会自动刷新。」 |
| 刷新 | iframe URL 带 `?v=<seq>`（QA `WIRE-4`），值变化即重载，避免缓存 |

### 6.8 输入栏（`.composer`）

| 元素 | 规范 |
|---|---|
| textarea | 满宽、`rows=2`、不可手动拉伸、底 `--panel-2`、描边 `--line-strong`、聚焦描边 `--accent-dim`、`outline: none`、`13px` |
| 占位文案 | 「描述你要做的改动，例如：把首页按钮改成主色」（示例必须可直接触发一次演示） |
| 提示 | `.hint` 显示当前模式中文说明，`11px` `--muted` |
| 发送 | `.btn-primary`（`--accent` 底 + 白字）；发送中 / 无会话时 `disabled`（`opacity .4`、`cursor: not-allowed`） |

### 6.9 审批弹层（`dialog.approval`）

| 项 | 规范 |
|---|---|
| 形态 | 原生 `<dialog>` + `::backdrop`，**不用页面内浮层** |
| 尺寸 | `width: min(560px, 92vw)`，圆角 `12px`，描边 `--line-strong`，底 `--panel`，投影 `0 24px 60px rgba(0,0,0,.55)`，`padding 0`（内层 `.approval-inner` 负责间距） |
| 头部 | 徽标（默认 `.badge-warn`「需要你的许可」；危险能力时文案改「危险能力 · 需要你的许可」，见 `app.js:340`）+ 等宽工具名 |
| 摘要 | `.approval-summary`：`--fg-dim` `12.5px`，一句话说清“要做什么” |
| 参数预览 | `.approval-meta`：两列 grid（`76px` + `1fr`），底 `--panel-2`、描边 `--line`、`padding 10px`；`dt` = `--muted`，`dd` = 等宽 `11px` `--fg-dim`、`word-break: break-all`；值过长截断预览（如 content 截断、`bytes 1217`） |
| 危险能力警示条 | 能力命中 `DANGEROUS_CAPABILITIES`（`CONTROL_DEVICE`、`EXECUTE_COMMANDS`，`render.js:76`）时必须额外显示警示条 + 徽标改文案；**不得默认允许** |
| 动作区 | 左「拒绝」（`.btn-danger`）+ spacer + 「记住该前缀」（`.btn-ghost`）+ 「允许一次」（`.btn-primary`）；三者顺序与主次不得调换 |
| 可记住前缀 | 必须显示将要记住的具体前缀（如 `fs.write:demo/*`），不得只写“记住” |
| 不出弹层的场景 | **PLAN 模式拦截**：不弹层、直接以工具卡「已被 PLAN 拦截」收尾、零副作用；**DENY**：不弹层直接拒绝 |
| 关闭语义 | 弹层不使用“点背景关闭”；必须显式选择动作（拒绝/允许），避免误关后悬空 `pendingId` |

### 6.10 横幅（`.banner`）

| tone | 描边 / 底 / 字色 | 示例场景 |
|---|---|---|
| 默认（warn） | `rgba(209,162,74,.35)` / `rgba(209,162,74,.1)` / `--warn` | 主机降级、能力受限提示 |
| `danger` | `rgba(208,90,82,.4)` / `rgba(208,90,82,.1)` / `--danger` | 连接断开、错误态 |

- 高度自适应，`padding 8px 16px`，`12px`，右侧必有「知道了」（`.btn-sm`）；默认 `hidden`。

---

## 七、交互与状态规范

| 场景 | 规范 |
|---|---|
| 模式切换 | 点胶囊 → `mode.set` RPC → 成功后更新选中态与 `.hint`；失败回滚并提示，不允许乐观更新后不校对 |
| 预览模式切换 | 点 `preview.setMode`，默认 `INTERACT`；`PICK` / `DRAW` 只在同源 iframe 内生效 |
| 贴底跟随 | 滚动容器**禁用 `scroll-behavior: smooth`**（动画触发的 scroll 事件会被误判为用户上滚），仅当用户在底部时自动跟随 |
| 长内容 | 路径 / 参数值一律 `word-break: break-all`；气泡 `pre-wrap`；不得出现横向溢出 |
| 空态 | 会话 / 对话 / 产物 / 预览各有空态文案，不许留空白面板 |
| 危险操作 | 危险能力 → 警示条 + 文案“危险能力 · 需要你的许可”；`AUTO` 模式下 `CONTROL_DEVICE` 仍降级 ASK（UI 不得显示为自动允许） |
| 耗时与字节 | 统一格式：`161ms` / `1.2 KB`（`formatBytes` / `formatTime`），不混用单位写法 |

## 八、可访问性

| 项 | 规范 |
|---|---|
| 模式胶囊 | `role="group"` + `aria-label="审批模式"`；每档 `aria-pressed` 表达选中 |
| 预览胶囊 | `role="group"` + `aria-label="预览交互模式"` |
| 会话项 | 选中用 `aria-current="true"` |
| 对话流 | `role="log"` + `aria-live="polite"` |
| 装饰元素 | 品牌方块 / 状态点 `aria-hidden="true"` |
| 按钮 | 一律 `<button type="button">`（避免表单内误提交），提交键唯一为 `#send` |
| 对比度 | 正文 `--fg` on `--panel` 已满足常规可读；**`--muted` 不得用于长句**，仅短标签 |

---

## 九、已验证 / 未验证（收尾核对）

| 项 | 状态 | 说明 |
|---|---|---|
| 三栏布局 + 四档模式胶囊 + 主机下拉 + 连接点 | 已验证 | 桌面实测首屏（`docs/60-android-apk.md` §8） |
| 审批弹层字段（工具/能力/模式/path/content/bytes/可记住前缀） | 已验证 | 实测 `fs.write` / `WRITE_WORKSPACE` / `ASK` / `bytes 1217` / `fs.write:demo/*` |
| 工具卡终态 + 产物卡 + 预览自动刷新 | 已验证 | 实测「完成 161ms」、`demo/index.html 1.2 KB`、主色 `#6b7280` → `#2f6fed` |
| 阶段徽标随回合推进 | 已验证 | `seq 2 = IDLE→GENERATING_UI`、`seq 19 → AWAITING_CONFIRM`、`seq 20 = end` |
| 危险能力警示条 | 已验证（代码路径 + DOM 接线） | `WIRE-6` 断言弹层元素与处理器齐备；视觉像素未做人工比对 |
| 浏览器点击 / 像素级视觉复核 | **未验证** | 环境 CDP 鼠标事件被拒；需真浏览器人工核对 |
| WebView 内渲染 | **未验证** | 真机启动未验证（Play 镜像 ADB 授权 + 无 KVM），仅核对静态资源与桌面同一份 |
| `PICK` / `DRAW` 触摸穿透 | **未验证** | 需真机同源 iframe 上点选 / 画框，风险在 WebView 触摸事件 |
| 自定义应用图标（Android 启动图标） | **未实现** | 当前为默认图标 |

## 十、变更流程

1. 改视觉 → 先改 `qyra-fusion/public/styles.css` 的 `:root` token 或组件规则；
2. 同步 `android/app/src/main/assets/public/`（同一份文件，**必须保持一致**，否则桌面与 APK 出现两套 UI）；
3. 回写本文件对应的 token 表 / 组件表；
4. 在 `开发日志.md` 追加一条记录（四类齐全），并在 `功能日志.md` 更新对应行状态；
5. 有新增色 / 字号 / 圆角时，**先加 token 再加硬编码**，禁止散落裸值。
