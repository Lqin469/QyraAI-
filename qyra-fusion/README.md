# qyra-fusion · QyraAI 融合内核 + Web 控制台

零第三方依赖（Node 22 内置模块）、单进程、可离线自测的对话内核。
唯一跨进程边界是 HTTP + SSE：`POST /v1/rpc`、`GET /v1/events`、`GET /v1/capabilities`。

契约文档：[`docs/contract.md`](docs/contract.md)（路由表 / 27 个方法 / 34 个错误码 / 5 种帧 / 13 种 item / CSP / 限额）。

## 1. 启动

```bash
cd qyra-fusion
node bin/qyra.mjs --port 4317 --data ./.data --demo
# → qyra listening on http://127.0.0.1:4317
# 提示：仅本机可访问（127.0.0.1）
```

打开 <http://127.0.0.1:4317> 即可使用控制台。`--demo` 会种一个可预览的示例项目
（`demo/index.html`，带一个主色按钮）与一个示例插件视图卡。

常用参数：

| 参数 | 默认 | 说明 |
|---|---|---|
| `--host` | `127.0.0.1` | 非回环地址**必须**同时给 `--token`，否则拒绝启动 |
| `--port` | `4317` | 被占用时自动 `+1` 探测 10 次（`--port 0` 由系统分配） |
| `--data` | `./.data` | 数据根（会话 / 事件 / 审计 / 产物 / 插件） |
| `--artifacts-root` | `<data>/artifacts` | 产物根（宿主上报优先） |
| `--workspace-root` | `<data>/workspace` | 工作区根（路径闸门的边界） |
| `--poll-ms` / `--debounce-ms` | `250` / `150` | 预览双次确认轮询与合并窗口 |
| `--approval-timeout-ms` | `120000` | 审批超时 |
| `--demo` | 关 | 种示例项目与示例插件 |
| `--unwatch` | 关 | 关闭预览轮询（调试用） |
| `--engine` | `mock` | 本期只支持确定性模拟引擎 |

## 2. 离线自测

```bash
node --test                # 全绿即通过（9 个测试文件）
node --test test/e2e.test.mjs
```

测试分层（对应验收 AC1–AC8）：

| 文件 | 覆盖 |
|---|---|
| `test/contract.test.mjs` | 零依赖、`/v1/health`、`/v1/capabilities`、`rpcId` 回传、未知方法/路由/畸形请求、`open` 帧无 `id:`、`Last-Event-ID` 续传、契约文档漂移 |
| `test/policy.test.mjs` | 14 行决策表 → 12 格全覆盖、`AUTO×DEVICE` 强制 ASK、`decide()` 纯函数、审批引擎超时/前缀、判定审计 |
| `test/pathGate.test.mjs` | 9 个路径参数名越界、命令 `cwd` 越界、`argv[]` 强制、符号链接逃逸、合法路径放行 |
| `test/tools.test.mjs` | 描述符校验、D8 藏参数、同名拒绝、保序、内置 9 工具 |
| `test/artifacts.test.mjs` | 重名 `_1/_2`、sha256 一致、6 条非法项目名、8 类标签、索引字段、事件先落盘 |
| `test/preview.test.mjs` | 5 条非法迁移、7 条合法迁移、自迁移幂等、半写只刷 1 次、8 连写合并 |
| `test/console.test.mjs` | SSE 帧解析、`seq` 去重、`open` 不推进游标、决策文案、降级禁用 |
| `test/e2e.test.mjs` | **真起服务 + 真 SSE**：完整回合、ASK 零副作用、拒绝、PLAN 拦截、降级写禁、续传、产物取件、插件路由 |
| `test/ac8.test.mjs` | 对 `13-Qyaill` 与 `_ref/dsh-Go` 的 (路径, size, mtime, sha256) 快照比对 |

`test/fixtures/ref-snapshot.json` 是在**实现开始前**拍的参考仓库快照（1404 + 18 个文件）。

## 3. 目录

```
qyra-fusion/
├─ bin/qyra.mjs                 入口（同时导出 buildContext/startServer/seedDemo 供测试）
├─ src/                         恰好 19 个文件
│  ├─ config.mjs                参数解析 · 端口探测 · 回环/令牌安全门
│  ├─ core/errors.mjs           34 个错误码 · AppError · 信封工具
│  ├─ core/bus.mjs              每会话 seq · 环形缓冲 · 续传 · SSE 编码
│  ├─ store/atomic.mjs          原子写 · JSONL · 撕裂尾行截断 · 串行队列
│  ├─ store/repos.mjs           会话/消息/主机/产物索引/插件 五类仓库
│  ├─ kernel/rpc.mjs            方法表与分发 · 快照 · capabilities/health
│  ├─ kernel/workspace.mjs      工作区根 · 绑定目录 · 容器路径 · 越界 · 会话锁
│  ├─ kernel/tools.mjs          能力词表 · 注册表（保序/查重）· 内置 9 工具
│  ├─ kernel/policy.mjs         决策表纯函数 · 审批引擎（前缀记忆/超时）
│  ├─ kernel/pathGate.mjs       9 参数名闸门 · 命令 cwd 强制 · argv 白名单
│  ├─ kernel/artifacts.mjs      项目名校验 · 重名 · 类型标签 · 索引 · 归档
│  ├─ kernel/preview.mjs        阶段机 · 模式 · 双次确认轮询 · 合并刷新
│  ├─ kernel/hosts.mjs          authority 派生 ID · 四态状态机 · 降级写禁
│  ├─ kernel/plugins.mjs        声明/调用 · 视图沙盒
│  ├─ kernel/audit.mjs          九类审计条目 · 按日 JSONL
│  ├─ engine/adapter.mjs        引擎接口 · 注册表（真实 DSH 只留接口位）
│  ├─ engine/mock.mjs           确定性脚本回合（SCRIPT_A / SCRIPT_B）
│  ├─ http/server.mjs           路由表 · 静态资源 · 产物取件 · 预览 · CSP
│  └─ http/sse.mjs              SSE 端点 · 心跳 · 连接生命周期
├─ public/                      控制台（原生 HTML/CSS/JS，无外部资源）
│  ├─ index.html · styles.css · app.js
│  └─ js/sse-client.js（帧解析/投影，纯函数）· js/render.js（文案映射，纯函数）
├─ docs/contract.md             契约镜像（与 /v1/capabilities 逐项一致）
└─ test/                        9 个测试文件 + fixtures/ref-snapshot.json
```

## 4. 控制台用法

- **左栏**：会话列表（按主机分组，圆点表示 `idle/running/error`）。
- **中栏**：对话流（助手消息逐字出现）、工具卡（能力标签 + 判定 + 耗时）、输入框。
- **右栏上**：预览 iframe（`?v=<seq>` 只改 `src` 不重建 DOM）+ `phase` 徽标 + `INTERACT/PICK/DRAW`。
- **右栏下**：产物列表（类型标签 / 大小 / 打开）。
- **顶栏**：四档模式胶囊（`DENY/PLAN/ASK/AUTO`）、主机下拉、连接状态点与「重连」。
- **审批弹层**：允许一次 / 记住该前缀 / 拒绝；`CONTROL_DEVICE` 与 `EXECUTE_COMMANDS` 显示危险警示条。

控制台的事件通道=用 `fetch` 读 `/v1/events` 的字节流，把帧交给同一个 `parseSseFrames`
（与单测同一实现），断线自动退避重连并带 `lastEventId` 续传；**不用 `EventSource`**——
它把命名帧派发、重连与游标都封成黑箱，出问题时既看不到帧也无法接管重连。

演示脚本（`--demo` 后选「示例：改主色」会话）：输入「把首页按钮改成主色」→
助手流式思考 → `fs.write` 触发 ASK 弹层 → 允许一次 → 写盘 → 产物卡出现 → 右侧预览自动刷新（主色变蓝）。

## 5. 关键不变量（改动前必读）

1. **先持久化后投递**：`bus.append()` 先写 `events.jsonl` 拿到 `seq`，再推 SSE。顺序颠倒会偶发丢帧。
2. **`open` 帧永远不带 `id:`**：否则客户端 `Last-Event-ID` 会被推进，重连必丢事件。
3. **判定顺序不可调**：`DENY → PLAN → ASK → AUTO`；`AUTO` 下 `CONTROL_DEVICE` 恒降级 `ASK`。
4. **路径闸门无豁免**：`EXECUTE_COMMANDS` 不再是例外；`shell.exec` 只收 `argv[]` + 强制 `cwd`。
5. **零依赖不可破**：不引入任何 npm 包，不新增 `src/` 第 20 个文件；HTTP/加密/断言/时钟全部用 `node:*`。

## 6. 本期边界（明确不做）

1. 不产出 APK / AAB / iOS / 鸿蒙 编译物。
2. 不复制 `dsh-Go` / `13-Qyaill` 源码，不引入 Deepy/鲸娘/Logo/品牌字体（`test/contract.test.mjs` 有 import 守卫，`test/ac8.test.mjs` 有快照守卫）。
3. 不做第二个 rootfs（不打包 PRoot / Node 运行时）。
4. 不做插件市场 / 分享链接 / 论坛 / 桌宠 / 酒馆（`plugins.mjs` 只留注册与调用形状）。
5. 不做 `targetSdk` 迁移（28 → 30+），不改存储权限模型；内核不硬编码任何 Android 路径。
6. 不做模型接入层（只用 `engine/mock.mjs` 的确定性脚本）。
7. 不做多人协作 / 云端同步。
8. 不做真实 DSH 对接（`engine/adapter.mjs` 只留接口；`capabilities.features.engine.kind = "mock"`）。
9. 不做设备控制执行（`CONTROL_DEVICE` 只做描述 + 审批 + 审计，执行委托壳）。

## 7. 许可与来源

本目录代码为独立实现，未复制 `dsh-Go`（AGPL）与 `13-Qyaill`（GPL）的任何源码或素材；
只沿用其**契约形状与状态机语义**（帧词汇、`rpcId` 关联、模式矩阵、阶段机、双次确认文件监听）。
对外分发前仍需法务复核许可组合。
