# 10 · 分析结论（dsh-Go × Aiqyll → QyraAI）

> 事实来源：`docs/00-recon.md`（唯一事实源，2026-12-07 实测）。
> 标注约定：**「推断」**= 基于事实的推理，未经实测；**【未验证】**= 事实源明确未证实。
> 本文不重复抓取仓库，不修改 `13-Qyaill` / `dsh-Go` 任何文件。

## 术语

| 词 | 含义（本文固定用法） |
|---|---|
| 引擎 | 真正跑 Agent 循环、决定工具调用的一方 |
| 壳 / 宿主 | 承载 UI 与原生能力的 App（Flutter 或 Android 原生） |
| 桥 | 引擎 ↔ 宿主的跨进程边界（HTTP/WS 或 RPC） |
| 内核 | 本次交付的 Node 整合服务，位于"引擎之上、壳之下" |
| 单一真值 | 某类数据唯一可写、其余方只读投影的那一侧 |

---

## A. 两项目目标与定位

| 项 | dsh-Go | Aiqyll |
|---|---|---|
| 解决什么问题 | 把**桌面级 DSH 引擎装进手机**：PRoot Ubuntu + Node 跑真实引擎，App 只是壳；同时可连远程 DSH（SSH / DSHarness Remote / WebRTC 中继） | 把**手机变成能出活的工作站**：内置 PRoot Alpine + 终端，Agent 可直接读写文件、跑 shell、构建、出 APK |
| 一句话定位 | 跨平台 DSH 瘦客户端 + 社区生态（插件市场 / 分享 / 论坛 / 桌宠 / 酒馆） | 单平台 AI Coding 胖客户端 + 本地工程闭环（产物归档 / 预览 / 设备控制） |
| 目标用户 | 重度 DSH/DeepSeek 用户、极客、需要连自家主机算力的人、想随时随地跑 agent 的人 | 要在手机上真正改代码/构建/交付的独立开发者 |
| 形态 | Flutter 3.47 多宿主：Android Kotlin（26 插件通道）+ iOS Swift/WidgetKit + 鸿蒙 ArkTS（105 个 .ets） | Kotlin + Compose Material3 单宿主 Android，Hilt/KSP |
| 重心在哪 | **协议层与远程层**（引擎是可替换的远端） | **原生能力与工程闭环**（引擎是内置的一段 Kotlin 循环） |
| 规模锚点 | ≈39.9k stars / 1422 branches，Trendshift 全语言日榜 #1（2026-10-30） | 552 个 .kt，版本 2.22 / 22200，功能+开发日志 ≈460KB |
| 许可 | AGPL-3.0；`sdk/`+`examples/` 为 MIT；**名称/标识/Deepy/鲸娘素材不在授权范围** | GPL-3.0（源自 AiCode 1.12.0） |

**形态差异的本质**：dsh-Go 把"引擎"当成**外部可寻址服务**，因此它的核心资产是连接、协议、事件投影、跨宿主适配；Aiqyll 把"引擎"当成**App 内的一段代码**，因此它的核心资产是工具契约、审批策略、路径闸门、产物落盘。前者擅长"连得上、投得准"，后者擅长"管得住、落得下"。

---

## B. 核心功能清单对照

图例：`●` 完备 / `◐` 部分或受限 / `○` 缺失或极简

| 维度 | dsh-Go | Aiqyll | 差距判定 |
|---|---|---|---|
| 引擎形态 | ● 外部 DSH（本地 PRoot Node 24.22.1 / 远程 SSH / WebRTC 中继） | ● 内置 Kotlin `AgentWorkflow` / `StatefulAgentWorkflow` | 不可互换：一个是网络服务，一个是进程内循环 |
| 工具系统 | ● 引擎侧工具 + 手机操控 MCP（`PhoneToolCatalog.kt` 固定集）+ 原生插件 v1（`sdk/plugin-kit`） | ● `AgentTool` 注册表 + capability 词表 + 流式工具 + MCP | Aiqyll 契约更细（能力/审批/参数），dsh-Go 边界更干净（工具在引擎侧） |
| 审批 / 权限 | ● 三档确认 + `SafetyGate`（Kotlin 侧**最终**审批门） | ● `ToolPermissionPolicy`(AUTO_APPROVE/ASK) + 模式矩阵 `ToolPermissionPolicyEngine` + 可记忆前缀 `rememberablePatterns` | dsh-Go 是"兜底门"，Aiqyll 是"策略引擎"；需两层而不是二选一 |
| 工作区 | ● `filesDir/projects/<项目>` bind 到容器 `~/workspace` | ● 同上 + `/storage/emulated/0/Aiqyll/<项目>/` 产物层 + `WorkspacePathMapper` 闸门 | Aiqyll 多一层"宿主可寻址" |
| 预览 | ◐ 官方 WebView 兜底 + 插件视图卡（`/dsh-go/v1/views`+contributions） | ● livedev：`LiveDevMode{INTERACT,PICK,DRAW}` 决定触摸归属 + `LiveDevPhase` 阶段闸门 + `LiveDevFileWatcher` 双次确认轮询 | Aiqyll 有"谁接收触摸/到哪一步"的显式设计，dsh-Go 交给插件自由发挥 |
| 远程 | ● `packages/dsh_remote`：账号→Relay/WebRTC→Noise IK→`RemoteTunnelCarrier`；SSH；会话备份 | ◐ 远程 SSH 执行后端（较简单） | dsh-Go 明显领先，本期只取"host 抽象" |
| 扩展 | ● 插件 SDK（schema/checker/JS 孪生）+ 市场 + 酒馆 + 桌宠 + 分享/论坛 | ◐ 技能 / 记忆 / 子代理 / 检查点 | 生态 vs 个人效率，互补而非重叠 |
| 分享 | ● `services/share-worker`（Cloudflare Worker）+ `share_code`/`share_hosted` + AES-256-GCM 托管链接 | ○ 仅 backup（加密导出/还原）+ lanshare（局域网） | dsh-Go 有"链接分享"，Aiqyll 有"本机备份"，语义不同不可直接替换 |
| UI | Flutter + Riverpod 3 手写 Notifier；`ui/` 40 子目录（chat 123 文件）；声明式 `ui_config/ui.json`；l10n 71 组 | Compose Material3 + 强制 token 规范（颜色/间距/圆角/动效），`SettingsGroup`/`SettingsRow`/`AdaptiveModalBottomSheet` 等既有组件 | 两套设计语言，迁移成本最高的部分 |
| 产物管理 | ◐ 桥 `files upload+complete` / `media` / `assets` 上传到宿主；落盘策略【未验证】 | ● `AiqyllStorageManager` 15+ 方法，重名不覆盖、类型标签、FileProvider uri、无权限降级 | Aiqyll 是唯一具备"可寻址产物层"的一方 |
| 会话模型 | ● 引擎侧真值 + `ChatTranscript` reducer（快照 + 连续 seq + assistant revision）可重放 | ◐ Room `aicode_agent_db` + 检查点 `filesDir/checkpoints/` | 真值位置不同（见 F.1） |
| 设备控制 | ● Kotlin `PhonePlugin`→`PhoneCore`/`PhoneTasks`→`SafetyGate`→a11y/background(Shizuku/ADB)/shell | ● `ScreenAccessService` + `screen` 工具 11 动作 + 快照签名重定位 + 悬浮窗 | 都是原生强项，但工具命名与参数完全不同 |
| 终端 | ● `xterm 4.0.0` + `terminal` UI | ● `:terminal-emulator` + `:terminal-view`（Termux 内核） | 各自可独立存在，不构成整合点 |
| 供应链 | ● `runtime/pins.json` 双哈希链、补丁 series、无 fuzz | ◐ 构建需 JDK17 + 中文路径开关；`RepoDataFetcher` 仍指上游 | dsh-Go 可复现性更强 |

---

## C. 目录结构对照

### C.1 dsh-Go（根）

| 层 | 路径 | 职责 |
|---|---|---|
| 壳(UI) | `app/` | Flutter UI + Android Kotlin + iOS Swift + `ohos/` ArkTS |
| UI 细分 | `app/lib/ui/`（40 子目录：`chat` 123 文件、`settings` 六组、`engine`、`remote`、`plugins`、`tavern`、`pets`、`phone`、`terminal`、`files`、`workspace`、`share*`、`wallpaper`、`theme`） | 全部界面与页面级状态装配 |
| 状态 | `app/lib/state/`（123 文件） | 单一 owner：`hosts_state`、`connection_state`、`chat_state`(autoDispose.family sessionId)、`sessions_state`、`plugins_state`、`update_state`、`phone_state` |
| 协议/客户端 | `packages/dsh_client/`（纯 Dart，无 Flutter 依赖，可单测） | `DshConnection`/`DshCarrier`/`DshRpc`/`DshMux`/`DshClient`/`ChatTranscript` |
| 远程 | `packages/dsh_remote/` | 账号 → Relay/WebRTC → Noise IK → `RemoteTunnelCarrier` |
| 其他包 | `packages/dsh_tavern/`、`packages/dartssh2/`（vendored 4.1.0） | 角色扮演；SSH |
| 原生镜像 | `app/lib/runtime/` | **只读镜像** Kotlin 事实源（禁止反向写） |
| 原生通道 | `app/lib/plugins/native` + `plugins/seams`、`app/lib/phone/` | 插件通道与手机操控的 Dart 侧 |
| 声明式 UI | `app/lib/ui_config/`（`ui.json`） | 界面配置外置 |
| 本地化 | `app/lib/l10n/`（71 组 `parts/*.arb` → gen） | 生成物不手改 |
| 运行时 | `runtime/`（构建脚本 + `pins.json` + `series` 补丁链 + `bridge/` Cordis 插件 + `ios/` + `out/`） | PRoot Ubuntu 24.04 + Node 24.22.1 |
| 扩展 SDK | `sdk/plugin-kit/`（schema/checker/JS 孪生，MIT）、`examples/plugins/`（10 个） | 第三方插件作者 |
| 后端服务 | `services/share-worker/`（Cloudflare Worker）、`market/`、`site/`、`infra/forum/` | 分享/市场/官网/论坛（sparse-checkout 外） |
| 工程 | `tooling/`（`build-apk.sh`、`dev-run.sh`、`release_assets.py`、`ohos/`、`ios/`）、`docs/`（architecture + design 50 + maintenance 61 + testing 14 + guide 12×2 + plugins/pets/live2d） | 构建与文档 |

### C.2 Aiqyll（`f源码/13-Qyaill源码工作树`）

| 层 | 路径 | 职责 |
|---|---|---|
| 主模块 | `app/` | Kotlin + Compose + Hilt/KSP |
| 基础 | `app/src/main/java/com/aiqyll/core/` | `datastore`、`db`、`net`、`security`、`state`、`theme`、`ui`（`PageMotion.kt`、`SafeInsets.kt`、`SettingsRow` 等）、`util`、`watch` |
| 业务 | `app/src/main/java/com/aiqyll/feature/` | `agent`、`aistorage`、`backup`、`browser`、`credentials`、`deviceaccess`、`disclaimer`、`editor`、`git`、`lanshare`、`livedev`、`manual`、`onboarding`、`overlay`、`screen`、`settings`、`terminal`、`workspace` |
| 注入 | `app/src/main/java/com/aiqyll/di/` | Hilt 模块 |
| 资产 | `app/src/main/assets/` | 内置技能、模型目录、`docs`（AI 可读） |
| 可执行 | `app/src/_armJniLibs/` | `proot` / `adb` 等可 exec 的 `lib*.so` |
| 终端 | `terminal-emulator/`、`terminal-view/` | Termux 内核与视图（独立模块） |
| 文档 | `docs/`、`docs-site/` | 内置手册源 + VitePress |
| 脚本 | `scripts/`（`package-source.sh`） | 源码打包（排除签名材料） |

### C.3 分层职责对照

| 层 | dsh-Go | Aiqyll | 可合并性 |
|---|---|---|---|
| UI | `app/lib/ui/*` | `feature/*/ui` + `core/ui` | 不可合并（框架不同），只能做信息架构迁移 |
| 状态 | `app/lib/state/*`（Riverpod 单 owner） | ViewModel + StateFlow + Room | 原则可合并（单 owner），实现不可 |
| 协议边界 | `packages/dsh_client/*` | 无独立协议层（进程内调用） | **这是唯一适合作为融合骨架的层** |
| 工具契约 | 引擎侧 + 桥 `/dsh-go/v1/*` | `feature/agent/domain/tool/*` | 需适配后合并 |
| 原生能力 | Kotlin 26 通道 + `phone/` | `deviceaccess`/`screen`/`overlay`/`terminal` | 语义重叠，参数不同 |
| 运行时 | PRoot Ubuntu + Node | PRoot Alpine + JDK | 冲突（见 I.7） |
| 产物 | 桥上传（落盘策略【未验证】） | `AiqyllStorageManager` + 公共目录 | Aiqyll 侧胜出 |

---

## D. 依赖对照

| 类别 | dsh-Go | Aiqyll |
|---|---|---|
| UI 框架 | Flutter 3.47 / Dart ^3.13.4 | Jetpack Compose Material3（AGP + Kotlin） |
| 状态 | flutter_riverpod 3.4.3（手写 Notifier，无 codegen） | ViewModel + StateFlow + Hilt（KSP 代码生成） |
| 存储 | shared_preferences + sqlite3 3.9.1 + flutter_secure_storage 11.2.0 | Room / DataStore（`databases/aicode_agent_db`）+ DataStore 偏好 |
| 网络 | 自研 `dsh_client`（HTTP + WS）；`dartssh2`；`flutter_webrtc 1.6.3` | OkHttp/Retrofit 类栈 + SSH 后端 + 局域网共享 |
| 加密 | `cryptography 2.9.0`（AES-256-GCM 托管链接）；Noise IK | Android Keystore + 备份分段加密 |
| 渲染 | `gpt_markdown 1.4.0` + `re_highlight`、`webview_flutter 4.14.1`、`xterm 4.0.0` | Compose 文本/代码渲染 + WebView（livedev）+ `terminal-view` |
| 分享/导出 | `share_plus 13.3.1`、`archive`、`image`、`mobile_scanner` | FileProvider + SAF + backup |
| 语音 | `sherpa_onnx 1.13.4` | 未在事实源中列出 |
| 运行时 | PRoot + Ubuntu 24.04 + Node 24.22.1 | PRoot + Alpine + JDK17（容器内构建） |
| 构建链 | Linux x86_64 + JDK17 + Flutter 3.47.7；`tooling/build-apk.sh` | Gradle/AGP + `buildTools 35.0.0` + JDK17（中文路径需 `-Pandroid.overridePathCheck=true`） |
| SDK 级别 | `targetSdk 28` / `minSdk 26` | `compileSdk 36` / `targetSdk 28` / `minSdk 26` |
| 许可 | AGPL-3.0（`sdk/`+`examples/` MIT；素材保留） | GPL-3.0（源自 AiCode 1.12.0） |

**依赖层面的唯一共同点**：两者都停在 `targetSdk 28` 且都依赖 legacy 存储语义（`/sdcard` 全盘可读写）。这一点既是"能合"的原因（存储假设一致），也是"不能长期这样"的原因（见 J.10）。

---

## E. 接口对照

### E.1 dsh-Go：连接 → 载波 → RPC/Mux → 事件投影

```
DshConnection（launch-token → cookie；cookie 名 dsh-auth-<base64url(sha256(authority))>，30 天，绑 host:port）
 └─ DshCarrier（默认 DshHttpCarrier）
      ├─ DshRpc   POST /api/<ns>/<method>
      │           req {type:"client-request", rpcId, method, payload:{args}}
      │           res {type:"server-response", rpcId, result:{ok, value|error}}
      ├─ DshMux   WS /api/remote.mux；每世代先开 $events，首帧必须 ready；帧词汇 open/item/end/cancel
      └─ DshClient 27 个 *_api extension（session / prompt / approval / models / workspace / plugins / terminal …）
           └─ ChatTranscript  $events → 聊天条目 reducer（快照 + 连续 seq + assistant revision）
```

| 接口 | 关键约定（事实） | 对融合的含义 |
|---|---|---|
| `DshConnection` | launch-token 换 cookie；cookie 名由 authority 的 sha256 派生；30 天；绑 host:port | 天然的**多 host 隔离**模型，可直接借为内核对多主机的寻址方式 |
| `DshCarrier` | 可替换载波，默认 HTTP | 载波可换 → 内核可以只依赖"载波接口"而不绑定 HTTP |
| `DshRpc` | `POST /api/<ns>/<method>`，`rpcId` 关联请求/响应，业务载荷在 `payload:{args}` | 命名空间化方法 → 适合做统一工具/资源寻址 |
| `DshMux` | `WS /api/remote.mux`；每世代先开 `$events`；首帧必须 `ready`；帧词汇仅 `open/item/end/cancel` | 极小的流词汇 → 易在多宿主复刻（含 Web） |
| `DshClient` | 27 个 `*_api` extension | 覆盖面大，融合时**不做全量复刻**，只取会话/工具/审批/工作区四类 |
| `ChatTranscript` | 快照 + 连续 seq + assistant revision | 可用于"中途刷新后不重复、不丢字"，是 Web 控制台的关键 |
| 错误模型 | 业务错误 **HTTP 200 + `result.ok:false`**；仅传输拒绝用 4xx | 与 HTTP 状态码直觉相反，**必须写进契约文档**，否则壳侧误判 |
| 异常分型 | `DshRemoteException`（Host 决定）vs `DshCarrierRefusedException`（管道故障） | 决定"重试还是提示用户"的分叉点 |
| 本地连接 | `dsh web --host 127.0.0.1 --port 3080 --no-open`，从 stdout 解析 token | 端口/启动方式成事实约定 |
| 桥 `/dsh-go/v1/*` | `capabilities` / `inventory` / `contributions` / `views` / `invoke` / `assets` / WS stream / `media` / `files` upload+complete / `plugin-config` / `sessions/deletion` / `companion/*`；错误统一 `{error:{code,message}}`；未知路由 404 `route-not-found` | 这是"插件能力发现 + 统一错误"的现成范式，融合内核可照此形状定义自己的 `/v1` |
| 手机操控 | `PhonePlugin(dsh/phone)` → `PhoneCore`/`PhoneTasks`（状态机）→ `SafetyGate`（最终审批门）→ `a11y/`（读屏/OCR/浮层/受保护页）/ `background/`（Shizuku/ADB 虚拟屏）/ `shell/`；工具集固定于 `PhoneToolCatalog.kt`；`PhoneGuest.kt` 往 rootfs 写 `/opt/dsh-app/phone/{relay.cjs,phone.patch.yml}` | 原生工具集是**闭集**，融合时只能映射不能扩写 |

### E.2 Aiqyll：工具契约 → 审批 → 路径闸门 → 产物

**工具契约**（`feature/agent/domain/tool/AgentTool.kt`）

| 符号 | 形状（事实） |
|---|---|
| `ToolResult`（sealed） | `Success(data, images)` / `Error(message, code)` / `Partial(data, message)` |
| `ToolParameter` | `(name, type, description, required, enum, itemsSchema)` |
| `ToolCapability`（enum，15 值） | `READ/WRITE_WORKSPACE`、`EXECUTE_COMMANDS`、`NETWORK_READ/WRITE`、`READ/MODIFY_AGENT_CONFIG`、`MODIFY_CONTAINER_ENV`、`USER_INTERACTION`、`MODIFY_SESSION_STATE`、`MODIFY_TODO_STATE`、`EXTERNAL_TOOL`、`READ_DEVICE_SCREEN`、`CONTROL_DEVICE` |
| `ToolPermissionPolicy` | `AUTO_APPROVE` / `ASK` |
| `AgentTool`（abstract） | `name`、`description`、`parameters`、`permissionPolicy`、`capabilities`、`suspend fun execute(args): ToolResult`、`open fun toJsonSchema(): Map<String,Any>` |
| `StreamingAgentTool` | `fun executeStream(args, ctx): Flow<ToolStreamEvent /*Progress|Completed*/>` |
| `ToolRegistry` | `LinkedHashMap` 保序（保护前缀缓存）+ `synchronizedMap` |
| `PendingToolPermission` | `(id, toolName, title, summary, details, argsPreview, rememberablePatterns, sessionId)` |

**路径与审批闸门**

| 符号 | 关键行为（事实） | 融合价值 |
|---|---|---|
| `ProjectBindGuard`（`executeWithContext`） | 路径参数（`path`/`file`/`dir`/`source`/`target`/`root`/`cwd`/`workdir`/`destination`）改写为 `~/workspace/<boundRel>/…`；写越界返回 `PROJECT_BIND_WRITE_OUT_OF_BOUND`；`EXECUTE_COMMANDS` **不受绑定限制** | 唯一"按参数名重写路径"的实现，可直接迁为内核中间件 |
| `ToolPermissionPolicyEngine` | `ASK`→`ALLOW` 全模式生效；`DENY`/`PLAN` 不动 | 模式矩阵是决策表，天然可移植 |
| `EnvironmentSource` | 每轮注入 root / Shizuku / ADB / 共享存储状态与行动约束 | 让模型对执行环境有确定性认知 |
| `WorkspacePathMapper.toHostFile` | 本地文件访问闸门（排除工作区根子树，避免误伤 `EXTERNAL_LOCAL`） | 路径安全第二道闸 |

**产物存储**（`feature/aistorage`）

| 符号 | 签名/语义（事实） |
|---|---|
| `AiqyllStorageManager` | `rootDir()` / `getProjectDir` / `getSourceDir` / `createProjectDirs` / `listProjects` / `listProjectArtifacts` / `saveArtifact`(+`FromFile`/`FromStream`) / `saveApk` / `saveSourceFile` / `listSourceFiles` / `getFileTypeLabel` / `sanitizeProjectName` / `isValidProjectName` / `writeLog` / `uriOf` |
| `StorageResult<out T>` | sealed：成功 / 失败 / 无权限 |
| `FileInfo` | `(fileName, extension, mime, typeLabel, sizeBytes, lastModified, path, uri, displaySize)` |
| 落盘布局 | `/storage/emulated/0/Aiqyll/<项目>/`（产物直放项目层，仅 `source/` 存源码）；无权限降级 `Android/data/<包名>/files/Aiqyll/` |
| 命名规则 | 项目名 ≤64、禁 `/ \ : * ? " < > \|`、禁 `..`、不以 `.` 起止；重名 `a.apk`→`a_1.apk`；APK 名 `MyApp_yyyyMMdd_HHmmss.apk` |

**开发直显**（`feature/livedev`）

| 符号 | 关键语义（事实） |
|---|---|
| `LiveDevMode { INTERACT, PICK, DRAW }` | **决定触摸事件归属**，不是视图开关 |
| `LiveDevPhase { IDLE, GENERATING_UI, AWAITING_CONFIRM, DEVELOPING_BACKEND }` | 显式闸门，唯一合法路径 `IDLE→GENERATING_UI→AWAITING_CONFIRM→DEVELOPING_BACKEND→IDLE` |
| `LiveDevFileWatcher` | 轮询当前文件（**双次确认**避免写一半重载）→ WebView 自动刷新 |
| `LiveDevWebView` / `LiveDevBrush` / `LiveDevViewModel` / `LiveDevPrompts` | 承载 / 指针即内容坐标 / 状态 / 提示词 |

**设备控制**：`ScreenAccessService` + `ScreenAccessController`；`screen` 工具 11 个动作；节点用**快照签名重定位**（不做坐标兜底）；`READ_DEVICE_SCREEN` 只读（PLAN 放行）/ `CONTROL_DEVICE`（PLAN 必须拦截）。

### E.3 概念映射（融合命名基线）

| 概念 | dsh-Go | Aiqyll | QyraAI 统一层（建议） |
|---|---|---|---|
| 会话 | 引擎侧 session + `ChatTranscript` 投影 | Room 会话行 + 检查点 | `session`（内核侧单一真值） |
| 终态事件 | `$events` 帧 `open/item/end/cancel` | `ToolStreamEvent` | `event` 帧 `open/item/end/cancel/error` |
| 请求关联 | `rpcId` | 无（同步调用） | `rpcId` |
| 业务失败 | `200 + result.ok:false` | `ToolResult.Error(code)` | `200 + ok:false + code` |
| 工具 | 引擎工具 + 桥 `invoke` | `AgentTool` | `tool` 描述符（含 `capabilities`/`permissionPolicy`） |
| 审批 | `SafetyGate` 最终门 + 三档确认 | `ToolPermissionPolicy` + 策略引擎 + 可记忆前缀 | `approval` 请求（一次性 + 前缀记忆） |
| 主机 | `DshConnection` per authority | SSH 后端 | `host`（含 authority 派生 ID） |
| 工作区 | bind 到 `~/workspace` | 同上 + 产物层 | `workspace`（容器路径）+ `artifact`（宿主路径） |
| 预览 | 插件视图卡 | `LiveDevPhase`/`LiveDevMode` | `preview`（phase + mode + refresh） |
| 扩展 | `/dsh-go/v1/contributions`+`views` | 技能/子代理 | `capability` 清单 + `view` 注册 |

---

## F. 数据流对照

### F.1 一次对话

**dsh-Go**：输入 → `chat_state(sessionId)`（autoDispose.family）→ `DshClient.prompt_api` → `DshRpc POST /api/prompt/...`（带 `rpcId`）→ 引擎受理（`200 + ok:true`）→ `DshMux $events` 增量推送 → `ChatTranscript` 按 `seq` 合并、按 `assistant revision` 修正 → UI 渲染。
失败分叉：`DshRemoteException`（Host 决定，如无权限）→ 提示；`DshCarrierRefusedException`（管道断）→ 重连 / 换 host。
**会话真值在引擎侧**，客户端是**可重放投影**。

**Aiqyll**：输入 → `AIAgentViewModel` → `AgentWorkflow`/`StatefulAgentWorkflow` 循环 → 模型流式返回 → 工具调用走 `ToolRegistry` → 消息写 Room（`databases/aicode_agent_db`），AI 日志写 `files/ai-logs/` → Compose `StateFlow` 渲染。检查点写 `filesDir/checkpoints/`。
**会话真值在 Android Room**。

> **差异结论**：融合必须**先定单一真值**。若真值留在引擎侧，内核就只是投影层（可重放）；若真值移到内核，引擎必须允许"外部持有会话"。前者改动小，后者体验好。**建议**：内核持有会话索引与事件日志（可重放），引擎侧会话作为"执行上下文"（推断，需架构师定稿）。

### F.2 一次工具调用

**dsh-Go**：引擎决定工具 → 引擎在 rootfs 内执行 → 若涉原生能力，经桥 / phone MCP → Kotlin `PhonePlugin` → `PhoneCore`/`PhoneTasks`（任务状态机）→ `SafetyGate`（**最终**审批门）→ `a11y/` / `background/`（Shizuku/ADB 虚拟屏）/ `shell/` → 结果回桥 → 引擎继续。
**执行主体在引擎，Kotlin 只接管原生能力。**

**Aiqyll**：模型返回 tool_call → `ToolRegistry` 查 `AgentTool` → `ToolPermissionPolicyEngine` 按模式判定（`ASK` 需 `PendingToolPermission` 由用户确认，可记忆前缀；`PLAN` 拦 `CONTROL_DEVICE`）→ `ProjectBindGuard.executeWithContext` 重写路径参数 / 越界拒绝 → `execute(args)`（或 `executeStream`）→ `ToolResult` → 落库 + UI。
**执行主体在 App 内，审批在调用前。**

> **差异结论**：审批点位置不同——dsh-Go 是"原生兜底门"，Aiqyll 是"调用前策略"。融合若两层都保留，会出现**同一次调用被问两次**（见 I.6 / J.4）。必须显式规定优先级：策略引擎先判，`SafetyGate` 只审"策略引擎无权判定的未知能力"。

### F.3 一次产物落盘

**dsh-Go**：引擎在 rootfs 产出 → 经桥 `files` upload+complete / `media` / `assets` 上传到宿主 → 记录在 sqlite/shared_preferences → 由共享 UI 打开。**宿主侧实际落盘目录【未验证】**。

**Aiqyll**：工具或用户 → `AiqyllStorageManager.saveArtifact` / `saveApk` / `saveArtifactFromStream` → `/storage/emulated/0/Aiqyll/<项目>/`（无权限降级 `Android/data/<pkg>/files/Aiqyll/`）→ `FileInfo`（含 `uri`，来自 `${applicationId}.fileprovider`）→ 聊天产物卡（`APK` 标签 + 「归档」按钮）→ 归档到 `Aiqyll/<当前工作区名>/`，重名不覆盖，Toast 真实路径。

> **差异结论**：Aiqyll 有"可寻址 + 可交付"的完整闭环（命名规则、类型标签、去重、uri、降级）。dsh-Go 只有"上传通道"。融合取 Aiqyll 的布局规则，取 dsh-Go 的"上传即事件"语义（产物一落盘就有事件，UI 无需轮询）。

### F.4 一次预览交互

**dsh-Go**：官方 WebView 兜底 → 插件通过 `/dsh-go/v1/contributions` 与 `views` 声明视图 → `invoke` 取数据 → 插件自己渲染。**框架只承载，语义交给插件。**

**Aiqyll**：`LiveDevMode` 决定触摸归属（`INTERACT` 交给页面 / `PICK` 交给点选 / `DRAW` 交给画笔）→ `LiveDevPhase` 阶段闸门控制在哪个阶段允许 `AWAITING_CONFIRM` → `LiveDevFileWatcher` 轮询当前文件（双次确认）→ 触发 WebView 刷新 → `PICK`/`DRAW` 结果经 `onSendToAgent` → 宿主 `enqueueAgentRequest` 直接入队。

> **差异结论**：Aiqyll 的预览是**有阶段语义的协议**（谁接收触摸、下一步是否允许），dsh-Go 的预览是**承载点**。融合内核应把 `phase` 与 `mode` 作为事件发出（预览状态是会话状态的一部分），视图层（Web 控制台 / 插件卡 / Flutter 壳）各自决定渲染。

---

## G. 可复用模块清单

判定含义：**直接复用** = 契约/规则/决策表可原样搬到内核，不改语义；**需适配** = 语义可保留但载体要换（Kotlin→JS、进程内→HTTP）；**仅借设计** = 只借思路，不搬代码。

| # | 模块 | 来源 | 判定 | 理由 | 代价 / 风险 |
|---|---|---|---|---|---|
| 1 | `$events` 帧词汇（`open/item/end/cancel`）+ 首帧 `ready` | dsh-Go | **直接复用** | 词汇极简，足以表达流式文本/工具进度/产物出现；Web 侧 `EventSource`/WS 都能承载 | 需补一个 `error` 帧（原词汇无业务错误帧，业务错误走 `ok:false`） |
| 2 | `200 + result.ok:false` 业务错误语义 + `rpcId` 关联 | dsh-Go | **直接复用** | 反直觉但一致性极强，避免"4xx 到底是网络还是业务"的歧义 | 必须写进契约文档并在控制台显式区分传输失败/业务失败 |
| 3 | 统一错误体 `{error:{code,message}}` + 未知路由 404 `route-not-found` | dsh-Go 桥 | **直接复用** | 现成的机器可读错误范式，QA 可直接断言 | 无 |
| 4 | `capabilities` / `contributions` / `views` 能力发现形状 | dsh-Go 桥 | **需适配** | "先声明再调用"是插件卡的前提；但 dsh-Go 的 payload 结构【未验证】细节 | 需要自己定义最小 schema，可能与壳侧预期不一致 |
| 5 | `DshConnection` 的 authority 派生 cookie/cookie 名 | dsh-Go | **仅借设计** | 多 host 隔离的巧思；但 cookie 依赖浏览器语义，Node 内核用 header/token 更直接 | 若强搬会让 Web 控制台与内核鉴权耦合 |
| 6 | `ChatTranscript` reducer（快照 + 连续 seq + assistant revision） | dsh-Go | **需适配** | 刷新不重复、中途修正不丢字，是 Web 控制台的成败点 | 需在 Node 里重写状态合并，且有"seq 空洞"补拉逻辑 |
| 7 | `AgentTool` 契约（`name/description/parameters/permissionPolicy/capabilities/execute/toJsonSchema`） | Aiqyll | **需适配** | 字段集完整、可直接映射为 JSON 描述符；`toJsonSchema()` 是给模型看的，天然可序列化 | `suspend`/`Flow` 需换成 async/iterator；`ToolResult.Partial` 在单进程里语义要重新定义 |
| 8 | `ToolCapability` 15 值词表 | Aiqyll | **直接复用** | 纯词表，且 `READ_DEVICE_SCREEN` 与 `CONTROL_DEVICE` 的区分是 PLAN 模式的关键 | 无；但需规定"能力未声明即拒绝" |
| 9 | `ToolPermissionPolicyEngine` 模式矩阵（`ASK→ALLOW` 全模式生效，`DENY`/`PLAN` 不动） | Aiqyll | **直接复用** | 决策表可直接写成内核里的纯函数，最易测试（原项目 53 项单测） | 模式语义必须与 dsh-Go 三档确认对齐，否则用户困惑 |
| 10 | `ProjectBindGuard` 路径绑定（按参数名重写 + 越界码 + `EXECUTE_COMMANDS` 例外） | Aiqyll | **需适配** | 唯一"按参数名识别路径"的实现，安全性高于黑名单 | 参数名表是硬编码集合，扩新工具易漏；且 `EXECUTE_COMMANDS` 例外是**已知的安全口子** |
| 11 | `PendingToolPermission` 结构 + `rememberablePatterns` | Aiqyll | **直接复用** | 字段刚好覆盖"审批弹层要显示什么"和"记住什么" | 前缀记忆需要持久化位置与撤销入口（PRD P1） |
| 12 | `AiqyllStorageManager` 布局与命名规则 | Aiqyll | **需适配** | 规则（项目名校验 / 重名 `_1` / 类型标签 / `source/` 单独）是可直接照抄的规格；Android FS API 要换成 Node `fs` | 内核跑在宿主侧时无 Android 权限模型，降级逻辑需重新设计（宿主 root 由壳传入） |
| 13 | `LiveDevPhase` 阶段机 + `LiveDevMode` 触摸归属 | Aiqyll | **直接复用** | 纯状态机，作为预览事件源最合适；非法迁移可拒绝 | 需定义非法迁移的返回码，并让控制台/壳一致处理 |
| 14 | `LiveDevFileWatcher` 双次确认轮询 | Aiqyll | **直接复用** | "写一半重载"是真实踩坑，双次确认成本低 | 轮询间隔需可配（大文件/慢盘） |
| 15 | `EnvironmentSource` 环境自述注入 | Aiqyll | **需适配** | 让模型知道 root/Shizuku/ADB/存储状态，减少无效尝试 | 内核拿不到这些状态，必须由壳主动上报（新增接口面） |
| 16 | `dsh_remote` 的账号→Relay→WebRTC→Noise IK 分层 | dsh-Go | **仅借设计** | 分层正确（发现/通道/加密/载波分离），可指导后续演进 | 本期不实现；`flutter_webrtc`/Noise 在 Node 侧无现成零依赖替代【未验证】 |
| 17 | `pins.json` 双哈希 + 补丁 series | dsh-Go | **仅借设计** | "运行时可复现"是长期正确方向 | 内核本期无运行时构建，无落点 |
| 18 | Flutter UI / 桌宠 / 酒馆 / 市场 / 论坛 / Deepy 素材 | dsh-Go | **不复用** | 框架不可合并；素材明确不在授权范围 | 迁移只有信息架构与交互模式，无代码 |
| 19 | `PhoneToolCatalog` 固定工具集 + `SafetyGate` | dsh-Go | **仅借设计** | "原生能力闭集 + 最终门"的思路对设备控制正确 | 工具集是 Kotlin 闭集，无法在 Node 内执行；只能映射为"需宿主代理" |
| 20 | `screen` 工具 11 动作 + 快照签名重定位 | Aiqyll | **仅借设计** | 不做坐标兜底是重要决定（避免误点） | 需宿主侧实现，内核只做描述与审批 |

---

## H. 互补点

| # | 互补内容 | 谁补谁 | 补齐了什么缺口 |
|---|---|---|---|
| H1 | 多宿主壳 + `dsh_remote` 分层 ↔ Aiqyll 单宿主 + 简单 SSH | dsh-Go 补 Aiqyll | 补"设备形态与远程可控性"缺口：Aiqyll 只能在 Android 上且远程仅 SSH，无法换壳、无法跨设备接续 |
| H2 | `AiqyllStorageManager` 可寻址产物层 ↔ dsh-Go 桥上传（落盘策略【未验证】） | Aiqyll 补 dsh-Go | 补"产物可交付"缺口：dsh-Go 能上传但缺统一命名/去重/类型标签/公共目录，产物难以被用户直接取走 |
| H3 | `LiveDevPhase`/`LiveDevMode` 预览协议 ↔ dsh-Go 插件视图卡承载点 | 双方互补 | 补"预览的语义层"缺口：dsh-Go 有承载无阶段，Aiqyll 有阶段无插件生态 |
| H4 | `AgentTool` + `ToolCapability` + 策略矩阵 ↔ `SafetyGate` 最终门 | 双方互补 | 补"审批粒度"缺口：Aiqyll 缺原生兜底门（容器外能力不可控），dsh-Go 缺"工具级细粒度 + 可记忆前缀" |
| H5 | 插件 SDK / 市场 / 桥 `/v1` ↔ Aiqyll 技能/子代理 | dsh-Go 补 Aiqyll | 补"第三方扩展生态"缺口：Aiqyll 的扩展只能靠技能文本，无法注册自定义视图卡 |
| H6 | `EnvironmentSource` 环境自述 ↔ dsh-Go 无环境自述 | Aiqyll 补 dsh-Go | 补"模型对执行环境的确定性认知"缺口：减少模型盲试 root/Shizuku/存储权限导致的失败轮次 |
| H7 | `pins.json` 双哈希 + 补丁 series ↔ Aiqyll 构建可复现性弱 | dsh-Go 补 Aiqyll | 补"运行时供应链可复现"缺口：Aiqyll 的 `RepoDataFetcher` 仍指上游，运行时依赖不可锁 |
| H8 | 分享（AES-256-GCM 托管链接 / Worker）↔ Aiqyll backup + lanshare | dsh-Go 补 Aiqyll | 补"跨设备传递"缺口：Aiqyll 只能本机备份或局域网，无法给远端一个链接 |

---

## I. 冲突点

| # | 冲突 | dsh-Go | Aiqyll | 后果 | 处理方向 |
|---|---|---|---|---|---|
| I1 | **框架** | Flutter 3.47 / Dart + Riverpod | Kotlin + Compose + Hilt | 无法在同一 App 内并存；UI 无法代码级合并 | 二选一或"双壳共享内核"；本期选内核，UI 用 Web 控制台中立化 |
| I2 | **许可** | AGPL-3.0（`sdk/`+`examples/` MIT；名称/标识/Deepy/鲸娘不在授权范围） | GPL-3.0（源自 AiCode） | 代码级合并后整体受 AGPL 约束，且**素材一律不可用**；GPL 与 AGPL 兼容但方向单一（推断，需法务复核） | 内核**不复制**任一方源码，只按契约独立实现；素材零引入 |
| I3 | **协议** | HTTP `/api/<ns>/<method>` + WS `/api/remote.mux`，`rpcId` 关联 | 进程内 Kotlin 调用 + MCP | 无共同序列化层，工具参数 schema 不可直接互喂 | 以 dsh 的 wire 语义为骨架（因它是唯一跨进程的层），工具描述符用 Aiqyll 的字段 |
| I4 | **状态模型** | Riverpod 单一 owner，`chat_state` 为 `autoDispose.family(sessionId)`，会话真值在引擎 | ViewModel + StateFlow + Room，会话真值在 DB | "会话何时存在、谁可销毁"语义不同；双写必然不一致 | PRD 明确规定单一真值（建议内核持索引与事件日志） |
| I5 | **存储布局** | `filesDir/projects/<项目>` bind `~/workspace` | 同一套 + `/storage/emulated/0/Aiqyll/<项目>/` 产物层 | 两套"权威位置"并存导致产物丢失或分叉 | 明确双根职责：容器路径只做执行，公共目录只做交付；映射表由内核维护 |
| I6 | **工具命名与审批重复** | 引擎工具（27 个 api ns）+ `PhoneToolCatalog` 闭集 + `SafetyGate` | `AgentTool.name` + 15 个 capability + 策略引擎 | 同名不同义（如"执行"类）、同调用问两次、或渠道绕过审批 | 建立名字映射表 + 审批优先级规则；未知工具默认 ASK |
| I7 | **targetSdk / 运行时** | `targetSdk 28` / `minSdk 26` / PRoot Ubuntu + Node 24.22.1 / 端口 3080 | `targetSdk 28` / `minSdk 26` / PRoot Alpine + JDK17 | 两个 rootfs 并存体积大、端口冲突、内存竞争；targetSdk 28 的 legacy 存储假设绑死未来迁移 | 本期不引入第二个 rootfs；内核跑在宿主 Node（若存在）或纯逻辑模式 |
| I8 | **品牌与视觉** | Deepy/鲸娘/Logo 保留，不可随 AGPL 分发；Flutter 主题 | 强制 token 规范（`MaterialTheme` + `semanticColors` + `Brand.*`），`SettingsRow`/`AdaptiveModalBottomSheet` 等组件约定 | 直接搬视觉资产 = 侵权；混用两套 token = 视觉崩坏 | QyraAI 用自己的 token；只借信息架构（三栏、会话列表分组） |
| I9 | **构建工具链** | Linux x86_64 + JDK17 + Flutter 3.47.7 | Gradle/AGP + JDK17 + buildTools 35.0.0（中文路径需 `-Pandroid.overridePathCheck=true`） | 本机两者都不完整（无 Flutter/Android SDK 保证） | 本期交付零 npm 依赖的 Node 内核 + Web 控制台，不产出编译包 |
| I10 | **错误与失败语义** | 业务错 `200 + ok:false`；`DshRemoteException` vs `DshCarrierRefusedException` | `ToolResult.Error(message, code)`；`StorageResult`（含"无权限"三态） | 两类语义混用会让 UI 无法区分"重试有用/无权限/要用户决策" | 统一错误码分层：传输 / 业务 / 权限 / 策略拒绝，四类分开 |

---

## J. 融合风险

| # | 风险 | 触发条件 | 影响 | 缓解措施 | 需真机验证 |
|---|---|---|---|---|---|
| J1 | **许可传染** | 任何一方源码被整段搬进 QyraAI 并对外分发 | 整体受 AGPL-3.0 约束；若混入 Deepy/鲸娘素材直接侵权 | 只按契约独立实现，不复制源码；素材零引入；对外分发前做许可复核（推断，需法务意见） | 否 |
| J2 | **双真值导致会话错乱** | 内核写会话索引、引擎也写会话；网络抖动导致事件重放 | 消息重复、丢工具结果、审批状态错位 | 单一真值 + `seq` 单调 + 空洞补拉；内核事件日志可重放；禁止引擎侧二次持久化 | 是（断网/切后台/杀进程恢复） |
| J3 | **端口与进程冲突** | 内核与 `dsh web --port 3080` 同时起；或用户已装 dsh-Go | 端口占用、双引擎抢 workspace 锁 | 端口从 3080 起自动探测递增；内核持全局 `workspace` 排他锁；启动时检测既有实例 | 是（同机双开） |
| J4 | **审批双问 / 审批绕过** | 策略引擎放行后 `SafetyGate` 再问；或原生通道跳过策略引擎 | 用户被重复打扰；或危险动作无人拦 | 审批优先级规则写进契约（策略先判，最终门只审"策略未覆盖"）；原生通道强制走后置审计日志 | 是（设备控制类动作） |
| J5 | **产物路径分叉** | 公共目录降级到 `Android/data/...` 后用户仍按 `/sdcard/Aiqyll` 找 | 产物"消失"，用户信任崩塌 | 界面常显"当前实际根"；产物卡带真实 `uri`；归档事件写日志 | 是（Android 11+ 未授权存储） |
| J6 | **预览越权执行** | livedev WebView 加载模型生成的任意 HTML；或插件卡加载远程资源 | 本地文件/接口被页面读取；数据外泄 | 预览域隔离（独立 origin/目录）+ CSP + 禁 file:// 跨目录；插件卡只允许声明式视图 | 是（WebView 安全策略在国产 ROM 表现） |
| J7 | **协议漂移** | 上游 dsh `*_api` extension 或 `/dsh-go/v1` 路由变更 | 内核与新引擎不兼容，静默失败 | 契约版本号 + 能力探测（capabilities）+ 未支持即降级；契约文档单独版本化 | 部分（需新版本引擎） |
| J8 | **交付物与最终形态偏差** | 本机无 Flutter/Android SDK、npm 外网 502，交付的是"内核 PoC" | 被误认为"完整 App"，造成验收争议 | PRD 范围声明写死"内核 PoC"；接口设计预留"壳内服务"演进路径；不产出伪造编译物 | 否（文档层解决） |
| J9 | **鉴权与明文传输** | 内核默认监听 `127.0.0.1` 但用户改绑 `0.0.0.0`；或沿用全局明文 HTTP 放行 | Token 泄露、局域网被拖库 | 默认只绑回环；非回环必须显式 token + 警告；不继承明文放行默认值 | 是（局域网访问） |
| J10 | **targetSdk 28 的存储假设扩散** | 把 Aiqyll 的 legacy 直写路径逻辑搬进内核，未来升 30+ | 内核成为迁移阻碍，`/sdcard` 整体被拒 | 内核只接受"宿主告知的根路径"，不硬编码 `/storage/emulated/0`；路径能力来自能力探测 | 是（升级 targetSdk 后） |
| J11 | **`EXECUTE_COMMANDS` 例外被滥用** | 工具声明 `EXECUTE_COMMANDS` 即可绕过 `ProjectBindGuard` | 命令执行越界写满盘 | 内核里给命令执行加"工作目录强制 + 参数白名单 + 审计"，不复用"不受绑定限制"结论 | 是 |
| J12 | **体积与内存** | 同时安装 dsh-Go 与 QyraAI（两个 rootfs + 两个 Node） | 中低端机 OOM、启动慢 | 本期不打包 rootfs；壳侧复用一个运行时；启动检测既有运行时并复用 | 是 |

---

## K. 结论

### K.1 可行性判定：**有条件可行**

支撑"可行"的事实：
1. 两项目**技术假设高度一致**：都是 `minSdk 26` / `targetSdk 28`、都用 PRoot 容器、都把工作区 bind 到 `~/workspace`、都有"工具 + 审批 + 工作区"三元结构。
2. 存在**唯一适合作为骨架的层**：dsh-Go 的跨进程协议边界（RPC/Mux/事件投影）是唯一天然可为多宿主复用的部分；Aiqyll 的 `AgentTool`/`ToolCapability`/`StorageManager`/`LiveDevPhase` 都是纯契约，可脱离 Kotlin 表达。
3. 两项目**重心正交**：一个强在连接与投影，一个强在闸门与落盘，不存在"重复造同一个轮子"的正面冲突。

构成"有条件"的三个约束：
- **许可**：AGPL + 素材保留 ⇒ 不能代码级合并，只能契约级借鉴（J1、I2）。
- **框架**：Flutter 与 Compose 不可共存 ⇒ 融合必须发生在**框架之下**，不能发生在 UI 层（I1）。
- **环境**：本机无 Flutter/Android SDK、npm 外网 502 ⇒ 本期只能交付可运行的 Node 内核 + Web 控制台（I9、J8）。

### K.2 三个必须坚持的边界

**边界一 · 许可边界**
QyraAI 只实现"契约/规则/状态机"，不复制 dsh-Go 与 Aiqyll 的源码文件；不引入 Deepy/鲸娘/Logo 等保留素材；对外分发前必须做许可复核。任何"为了省事直接拷一份"的提议一律否决。

**边界二 · 框架边界**
融合只发生在**协议层与契约层**。内核不得 import 任何 Flutter/Dart 或 Kotlin 符号，只能通过 HTTP/WS 契约被消费；壳侧（未来 Flutter 或 Compose）只能作为消费者，不得反向要求内核改动语义。这保证内核可被任一壳复用，也保证本期交付物不会因壳未就绪而作废。

**边界三 · 可回退边界**
不修改 `13-Qyaill` 与 `dsh-Go` 的任何文件；所有适配、映射、规则都只落在 `QyraAI` 侧。任一集成点出问题时，删除 `QyraAI` 目录即回到两个原项目各自可用的状态。这条同时保护了现有 2.22 版本的可发布性。

### K.3 对下一步的输入

- 架构师：以"协议层为骨架"定稿模块划分；必须显式给出单一真值、审批优先级、错误码分层三张表（对应 I4、I6、I10）。
- 工程师：先落地内核的可测纯逻辑（工具描述符、模式矩阵、路径闸门、阶段机），再接 HTTP/WS 与 Web 控制台。
- QA：优先验证 J2 / J3 / J4 / J5 四条，这四条不需要真机也能在本地复现。
