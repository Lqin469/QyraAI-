# QyraAI 整合内核 + Web 控制台 · 开发结果

一句话：把「内核（权限/路径/产物/预览/主机）」与「Web 控制台」做成一个**零第三方依赖**的 Node 22 单进程可运行体，所有跨进程边界只有 HTTP + SSE。

## 1. 交付概览

| 项 | 结果 |
|---|---|
| 源码文件 | **19 / 19**（`src/` 严格按 20-architecture §2 路径与导出，无第 20 个文件） |
| 测试 | **`node --test` → 154 tests / 154 pass / 0 fail / 0 skip** |
| 依赖 | `package.json` 无 `dependencies` / `devDependencies`；只用 `node:http` `node:fs` `node:crypto` `node:test` |
| 启动 | `node bin/qyra.mjs --port 4317 --data ./.data --demo` |
| 端口 | 默认 **4317**（`--port 0` 时由系统分配；非回环监听必须 `--token`，否则 `transport.token_required`） |
| 其他交付 | `bin/qyra.mjs`、`public/{index.html,styles.css,app.js,js/sse-client.js,js/render.js}`、`docs/contract.md`、`README.md`、`test/*.test.mjs` |

## 2. 目录与模块职责（19 行）

| 文件 | 职责 |
|---|---|
| `src/config.mjs` | CLI 参数、默认值、端口探测（`base..base+9`）、非回环令牌闸门 |
| `src/core/errors.mjs` | 34 个错误码（4 类）+ `AppError` + RPC/HTTP 序列化与状态映射 |
| `src/core/bus.mjs` | 每会话单调 `seq`、环形缓冲(2000)、订阅/回放、SSE 编码、payload 工厂 |
| `src/store/atomic.mjs` | 原子写（tmp+fsync+rename）、JSONL 追加、撕裂尾截断、按键串行队列 |
| `src/store/repos.mjs` | 会话 / 消息投影 / 产物索引 / 主机 / 插件 五类仓储与启动恢复 |
| `src/kernel/workspace.mjs` | 工作区绑定、容器路径（`/root/workspace`、`~/`）规范化、`realpath` 越界判定、按会话写锁 |
| `src/kernel/pathGate.mjs` | 9 个路径参数 + 命令 `cwd` 强制收敛；纯 `argv[]` + 白名单，无 shell 字符串 |
| `src/kernel/policy.mjs` | 12 格决策表**纯函数**（`DENY→PLAN→ASK→AUTO`）、审批引擎（pending/前缀记忆/120s 超时） |
| `src/kernel/tools.mjs` | 描述符校验与注册表（有序）、9 个内置工具、子进程执行（超时→124） |
| `src/kernel/rpc.mjs` | 27 个 RPC 方法、工具调用主链路（判定→审计→挂起/执行→终态帧）、快照/能力/健康 |
| `src/kernel/audit.mjs` | 9 类审计事件、按日分片、轮转 |
| `src/kernel/artifacts.mjs` | 项目名校验、重名去重（`a.apk`→`a_1.apk`）、落盘与索引、类型标签 |
| `src/kernel/preview.mjs` | 预览相位机（7 条合法边 / 5 条非法边）、双次确认 + debounce 文件监视、`?v=<seq>` 只改 `src` |
| `src/kernel/hosts.mjs` | authority 派生 ID、4 态状态机、降级写禁、探测、全局状态帧扇出 |
| `src/kernel/plugins.mjs` | 插件声明校验、视图资源白名单（禁 `..`）、调用形状与扇出 |
| `src/engine/adapter.mjs` | 引擎适配器接口与注册表；回合计数可回填（重启 id 接续） |
| `src/engine/mock.mjs` | 确定性 SCRIPT_A/B：流式片段、工具暂停与恢复、结束帧 |
| `src/http/server.mjs` | 路由表、三档 CSP、静态/产物/预览/插件资源、错误 → 状态映射 |
| `src/http/sse.mjs` | `/v1/events` 挂载、`Last-Event-ID` 续传、15s 心跳、连接生命周期 |

## 3. 端到端演示（可复现）

1. `node bin/qyra.mjs --port 4317 --data ./.data --demo` → 打印 `qyra listening on http://127.0.0.1:4317`。
2. 打开 `http://127.0.0.1:4317/` → 三栏就绪；左栏「示例：改主色」，右栏预览是**灰主色按钮**（`--accent:#6b7280`），产物显示「暂无」。
3. 中栏输入「把首页按钮改成主色」并回车 → 助手**逐字出现**；随后弹出审批层：工具 `fs.write` / 能力 `WRITE_WORKSPACE` / 模式 `ASK` / `path=demo/index.html` / `content` 截断 / `bytes=1217` / 可记住 `fs.write:demo/*`。
4. 点「允许一次」→ 工具卡变 **完成 + 耗时(ms)**（不再停在“等待许可”）；产物卡出现 `demo/index.html`；右侧预览**自动刷新**，主色变 **#2f6fed**。
5. 再发一次并点「拒绝」→ 工具卡「已拒绝」+ 回合级错误卡 `policy.denied_by_user`，文件不变。
6. （可选）顶栏切 `AUTO` 再发 → 写入自动放行；若说「点击屏幕」→ 设备控制**仍强制弹层**（D15 降级）。

## 4. 与 20-architecture / 11-prd 的偏差清单

| # | 偏差 | 为什么 |
|---|---|---|
| 1 | `approval.respond` 批准后执行失败 → HTTP 200 + `ok:false` + `error.code`，`executed` 放 `error.extra` | 全局规则是「业务失败 200+ok:false」；工具终态以 `tool.result` 帧为准，返回值只作补充 |
| 2 | `bus.append(s, frame, payloadFactory)` 第三参 | `artifact.created.seq` 要自指本帧 `seq`，必须先分配 seq 再生成 payload，事后回填会晚于广播 |
| 3 | `tool.call` 改为**先建 pending 再发帧** | 卡片必须带真实 `pendingId`，否则前端“记住该前缀/重放”无从对应 |
| 4 | `host.state` / `plugin.view` **扇出到真实会话** | `/v1/events` 只认真实 `sessionId`；用 `host.id`/`pluginId` 当会话 id 等于投给无人可订阅的伪会话 |
| 5 | `artifact.save` 的 `project` 允许**空串透传** | 空串语义是“项目名不合法”（`biz.invalid_project_name`），不是“缺参数”（`biz.invalid_args`） |
| 6 | `contract.md` 静态路由改为 `/`、`/app.js`、`/styles.css`、`/js/*` | 仓库没有 `public/assets/`，文档按实际映射收敛，不留不一致 |
| 7 | 控制台事件通道用 **fetch 读流**，不用 `EventSource` | `EventSource` 在本机 Chromium 出现「已连接但零帧派发」且重连/游标不可接管；fetch 流复用同一 `parseSseFrames`、可单测 |
| 8 | `host.upsert` 对内置 `h_local` **幂等** | 一次误调用就能把顶栏「本机」改成「远程·不可达」，内置主机的身份不允许被顺手改写 |
| 9 | 启动时回填 `m_N` / `c_N` / `t_N` 计数器 | 这些是进程内计数器，重启后复用旧 id 会覆盖消息投影（表现为「最新一回合消失」） |

## 5. 已知边界与未验证项

- **真实 DSH 未接**：`engine/adapter.mjs` 只有接口位，跑的是确定性 `mock`，不产生真实模型调用。
- **浏览器兼容只验过 Chromium**（本机 + 800×600 窄屏）；Firefox / Safari 未验。该环境的 CDP 鼠标事件被拒，UI 点击用等价 RPC 驱动 + 截图确认（按钮处理器同一条路径）。
- **真机能力未做**：`device.screen` / `device.tap` 是桩，未接 ADB / Flutter，也不产出 APK/AAB。
- **许可与法务待定**：未引入任何第三方字体、图标库、品牌资源；不复制 `13-Qyaill` / `dsh-Go` 源码（`test/ac8.test.mjs` 快照守卫）。
- **预览只服务工作区文件**：不起 dev server、无 HMR，刷新靠“双次确认轮询 + debounce”。

## 6. 后续演进位

- `src/engine/dsh.mjs`：按 `EngineAdapter` 落真实引擎；新增第 20 个文件需同时裁定 §2 文件表（当前 19 个是硬上限）。
- `/v1/events?hostId=`：多会话合并流，依赖第 4 条（真实会话扇出）已落地。
- `store/repos.mjs` + `store/atomic.mjs` → SQLite：repo 接口不变，只换实现。
- Flutter / Compose 壳映射：按 20 §7 的 host / artifact / preview 契约接，内核不改一行。
