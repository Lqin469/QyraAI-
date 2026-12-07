# 00 · 前期勘察事实（唯一事实源）

> 采集时间：2026-12-07。本文件只记录**实测得到**的事实与路径，供 PM / 架构师 / 工程师 / QA 直接引用。
> 标注【未验证】的项不得当结论使用。

---

## A. 远程项目 dsh-Go

- 仓库：https://github.com/ccch1mneyyy/dsh-Go（默认分支 main，最新提交 2026-12-07 `97de736`）
- 规模：≈39.9k stars / 1.9k forks / 1422 branches；Trendshift 全语言日榜 #1（2026-10-30）
- 许可证：AGPL-3.0；`sdk/` 与 `examples/` 为 MIT；**名称、标识、Deepy/鲸娘素材不在授权范围（ASSETS.md）**
- 采集方式说明：本机直连 github.com / codeload 均被代理拒绝（`CONNECT tunnel failed, response 502`），
  `git clone --depth 1` 挂起 4 分钟后终止；改用 GitHub API（MCP）读取 README、`docs/architecture.md`、
  `app/pubspec.yaml` 与目录清单。**仓库未完整落地到本地**，下文事实来自上述文件与官方架构文档。

### A.1 定位
DeepSeek Harness（DSH）的手机客户端：App 内 PRoot Ubuntu 24.04 + Node 运行 DSH 引擎，
也可连远程 DSH（SSH / DSHarness Remote / WebRTC 中继）。附带桌宠、酒馆（角色扮演）、分享、插件市场、论坛。

### A.2 技术栈
| 层 | 选型 |
|---|---|
| UI | Flutter 3.47 / Dart ^3.13.4 / Riverpod 3（手写 Notifier，无 codegen） |
| 原生 | Android Kotlin（26 个插件通道）；iOS Swift/WidgetKit；鸿蒙 ArkTS（105 个 .ets） |
| 客户端 | 纯 Dart `packages/dsh_client`（无 Flutter 依赖，可单测） |
| 远程 | `packages/dsh_remote`：账号→Relay/WebRTC→Noise IK→RemoteTunnelCarrier |
| 本地运行时 | PRoot + Ubuntu 24.04 + Node 24.22.1；`runtime/` 构建脚本 + 补丁链 + 桥 |
| 存储 | shared_preferences + sqlite3 + flutter_secure_storage |

核心依赖（app/pubspec.yaml）：flutter_riverpod 3.4.3、sqlite3 3.9.1、flutter_secure_storage 11.2.0、
webview_flutter 4.14.1、gpt_markdown 1.4.0、re_highlight、share_plus 13.3.1、dartssh2（vendored 4.1.0）、
sherpa_onnx 1.13.4（语音）、cryptography 2.9.0（AES-256-GCM 托管链接）、xterm 4.0.0（终端）、
flutter_webrtc 1.6.3、yaml、archive、image、mobile_scanner。

### A.3 目录结构（根）
```
app/            Flutter UI + Android Kotlin + iOS Swift + ohos/ ArkTS
packages/       dsh_client, dsh_remote, dsh_tavern, dartssh2
runtime/        Linux 运行时构建、补丁(pins.json/series)、bridge(Cordis 插件)、ios/、out/
sdk/plugin-kit/ 原生插件作者 SDK（schema/checker/JS 孪生）
examples/plugins/ 10 个插件示例
docs/           architecture.md + design(50) + maintenance(61) + testing(14) + guide(12x2) + plugins/pets/live2d
tooling/        build-apk.sh、dev-run.sh、release_assets.py、ohos/、ios/
services/       share-worker（Cloudflare Worker：分享/市场/统计）
market/ site/ infra/forum/   插件市场、官网、Discourse 部署（sparse-checkout 外）
```

### A.4 app/lib 关键目录（Dart 层）
`ui/`（40 子目录：chat 123 文件、settings 六组、engine、remote、plugins、tavern、pets、companion、phone、
terminal、files、workspace、share*/wallpaper/theme…）、`state/`（123 文件，单一 owner：hosts_state、
connection_state、chat_state(autoDispose.family sessionId)、sessions_state、plugins_state、update_state、
phone_state）、`runtime/`（只读镜像 Kotlin 事实源）、`phone/`、`plugins/native` + `plugins/seams`、
`ui_config/`（声明式 ui.json）、`l10n/`（71 组 parts/*.arb → gen）、`share_code/`、`share_hosted/`、
`remote/`、`diagnostics/`、`tavern/`、`usage/`、`voice/`、`update/`、`links/page_links.dart`。

### A.5 引擎与协议（可复用核心）
```
DshConnection（launch-token → cookie，cookie 名 dsh-auth-<base64url(sha256(authority))>，30 天，绑 host:port）
 └─ DshCarrier（默认 DshHttpCarrier）
      ├─ DshRpc   POST /api/<ns>/<method>
      │           req {type:"client-request", rpcId, method, payload:{args}}
      │           res {type:"server-response", rpcId, result:{ok, value|error}}
      ├─ DshMux   WS /api/remote.mux；每世代先开 $events，首帧必须 ready；帧词汇 open/item/end/cancel
      └─ DshClient 27 个 *_api extension（session/prompt/approval/models/workspace/plugins/terminal…）
           └─ ChatTranscript  $events → 聊天条目 reducer（快照 + 连续 seq + assistant revision）
```
- 业务错误：**HTTP 200 + result.ok:false**；仅传输拒绝用 4xx。
- 异常分型：`DshRemoteException`（Host 决定）vs `DshCarrierRefusedException`（管道故障）。
- 本地连接：`dsh web --host 127.0.0.1 --port 3080 --no-open`，从 stdout 解析 token。
- 桥（Cordis 插件）：`/dsh-go/v1/*` = capabilities / inventory / contributions / views / invoke / assets /
  WS stream / media / files upload+complete / plugin-config / sessions/deletion / companion/*；
  错误统一 `{error:{code,message}}`，未知路由 404 `route-not-found`。

### A.6 手机操控（Kotlin）
`PhonePlugin(dsh/phone)` → `PhoneCore`/`PhoneTasks`（任务状态机）→ `SafetyGate`（最终审批门）→
`a11y/`（读屏、OCR、浮层、受保护页）/ `background/`（Shizuku/ADB 虚拟屏）/ `shell/`；
工具集由 `PhoneToolCatalog.kt` 固定，`PhoneGuest.kt` 往 rootfs 写 `/opt/dsh-app/phone/{relay.cjs,phone.patch.yml}`。

### A.7 工程约束（融合必须尊重）
1. 状态单一 owner；`ui/` 外不得 import `ui/`（守卫测试只减不增）。
2. 生成物不手改（l10n/gen、lib/bridge、messages.json、sdk types）。
3. 运行时可执行文件以 `lib*.so` 放 jniLibs + `useLegacyPackaging=true`；targetSdk 28、minSdk 26。
4. 引擎补丁无 fuzz，pins.json 双哈希链；新补丁必须登记 android/ohos targetSets。
5. 验证边界：PRoot / 手机操控 / 安装更新必须真机验证。
6. 构建需 Linux x86_64 + JDK17 + Flutter 3.47.7；本机不具备（见 C）。

---

## B. 本地项目 13-Qyaill（Aiqyll）

- 项目根：`F:/AIzyqu/AIgzqu/13-Qyaill`
- 源码工作树：`F:/AIzyqu/AIgzqu/13-Qyaill/f源码/13-Qyaill源码工作树`（38M，**552 个 .kt**，无 build/.gradle）
- 包名 `com.qyaill.yzqy`，namespace `com.aiqyll`；版本 **2.22 / versionCode 22200**
- 构建：Gradle（AGP）+ Kotlin + Compose Material3 + Hilt/KSP + kotlinx.serialization；
  compileSdk 36 / targetSdk 28 / minSdk 26 / buildTools 35.0.0；模块 `:app` + `:terminal-emulator` + `:terminal-view`
- 中文路径必须 `-Pandroid.overridePathCheck=true`；JDK17 必须显式指定（默认 shell 是 JDK11）
- 签名材料在 `<项目根>/keystore/`（qyaill-yzqy.p12 + properties），外发必须排除

### B.1 定位
AiCode 1.12.0 的全量移植与二次开发：Android 上的通用 AI Coding Agent，
内置 PRoot Alpine 容器 + 终端，Agent 可读写文件、执行 Shell、构建；支持远程 SSH 后端。

### B.2 目录结构（源码树）
```
app/                     主模块（Kotlin + Compose + Hilt）
  src/main/java/com/aiqyll/
    core/                datastore db net security state theme ui util watch
    feature/             agent aistorage backup browser credentials deviceaccess disclaimer
                         editor git lanshare livedev manual onboarding overlay screen
                         settings terminal workspace
    di/
  src/main/assets/       内置技能、模型目录、docs（AI 可读）
  src/_armJniLibs/       proot / adb 等可执行 .so
terminal-emulator/       Termux 终端内核
terminal-view/           终端视图
docs/ docs-site/         内置手册源与 VitePress 站点
scripts/ package-source.sh
```

### B.3 关键接口（实测自源码）
**Agent 工具契约**（`feature/agent/domain/tool/AgentTool.kt`）
```kotlin
sealed class ToolResult { Success(data, images) | Error(message, code) | Partial(data, message) }
data class ToolParameter(name, type: ParameterType, description, required, enum, itemsSchema)
enum class ToolCapability { READ/WRITE_WORKSPACE, EXECUTE_COMMANDS, NETWORK_READ/WRITE,
  READ/MODIFY_AGENT_CONFIG, MODIFY_CONTAINER_ENV, USER_INTERACTION, MODIFY_SESSION_STATE,
  MODIFY_TODO_STATE, EXTERNAL_TOOL, READ_DEVICE_SCREEN, CONTROL_DEVICE }
enum class ToolPermissionPolicy { AUTO_APPROVE, ASK }
abstract class AgentTool { name; description; parameters; permissionPolicy; capabilities;
  suspend fun execute(args): ToolResult; open fun toJsonSchema(): Map<String,Any> }
interface StreamingAgentTool { fun executeStream(args, ctx): Flow<ToolStreamEvent /*Progress|Completed*/> }
```
- `ToolRegistry`：LinkedHashMap 保序（保前缀缓存）+ synchronizedMap。
- `PendingToolPermission(id, toolName, title, summary, details, argsPreview, rememberablePatterns, sessionId)`。
- **ProjectBindGuard**（`executeWithContext`）：路径参数（path/file/dir/source/target/root/cwd/workdir/destination）
  改写为 `~/workspace/<boundRel>/…`；写越界返回 `PROJECT_BIND_WRITE_OUT_OF_BOUND`；EXECUTE_COMMANDS 不受绑定限制。

**产物存储**（`feature/aistorage`）
```kotlin
AiqyllStorageManager: rootDir() / getProjectDir / getSourceDir / createProjectDirs / listProjects /
  listProjectArtifacts / saveArtifact(+FromFile/FromStream) / saveApk / saveSourceFile / listSourceFiles /
  getFileTypeLabel / sanitizeProjectName / isValidProjectName / writeLog / uriOf
sealed interface StorageResult<out T>  （成功/失败/无权限）
FileInfo(fileName, extension, mime, typeLabel, sizeBytes, lastModified, path, uri, displaySize)
```
- 运行时落盘：`/storage/emulated/0/Aiqyll/<项目>/`（产物直放项目层，仅 `source/` 存源码）；
  无权限降级 `Android/data/<包名>/files/Aiqyll/`。

**开发直显 livedev**（`feature/livedev`）
- `LiveDevMode { INTERACT, PICK, DRAW }`：**决定触摸事件归属**，不是视图开关。
- `LiveDevPhase { IDLE, GENERATING_UI, AWAITING_CONFIRM, DEVELOPING_BACKEND }`：显式闸门，
  唯一合法路径 IDLE→GENERATING_UI→AWAITING_CONFIRM→DEVELOPING_BACKEND→IDLE。
- `LiveDevFileWatcher`：轮询当前文件（双次确认避免写一半重载）→ WebView 自动刷新；
  `LiveDevWebView`、`LiveDevBrush`（指针即内容坐标）、`LiveDevViewModel`、`LiveDevPrompts`。

**设备控制**（`feature/deviceaccess` + `feature/screen`）
- `ScreenAccessService`（无障碍）+ `ScreenAccessController`；`screen` 工具 11 个动作；
  节点用**快照签名重定位**（不做坐标兜底）。
- 能力：READ_DEVICE_SCREEN 只读（PLAN 放行）/ CONTROL_DEVICE（PLAN 必须拦截）。
- `ToolPermissionPolicyEngine`：ASK→ALLOW 全模式生效，DENY/PLAN 不动；`EnvironmentSource` 每轮注入
  root/Shizuku/ADB/共享存储状态与行动约束。

**其他模块**：overlay（悬浮助手 OverlayController/OverlayFeed/OverlayWindowGeometry）、
backup（加密导出/还原，分段 meta）、git（可视化提交/分支/diff）、editor（全屏编辑器）、
lanshare（局域网共享）、terminal（PRoot 会话）、workspace（工作区映射 + WorkspacePathMapper 闸门）。

### B.4 其他实测约束
- targetSdk 28 依赖 legacy 存储（`/sdcard` 全盘可读写），升 30+ 必须改 MANAGE_EXTERNAL_STORAGE。
- 全局明文 HTTP 放行（需白名单）；V2.09 起签名材料迁到项目 `keystore/`。
- 备份 meta 缺 `prompt_optimize_mode`（已知缺口）；`ReposDataFetcher` 仍指上游（运行时依赖）。
- 功能/开发日志合计 ≈460KB（2.22 全量记录），`d开发文档/` 是长期事实源。

---

## C. 本机环境（决定"能跑什么"）
| 工具 | 版本 | 结论 |
|---|---|---|
| node | v22.23.4 | 可用，可直接跑 ESM 服务与 `node --test` |
| npm | 10.9.9 | 存在，但**外网被代理拦截（502）→ 不能依赖 npm install** |
| python | 3.13.14 | 可用（脚本/校验） |
| java | 11.0.13 | 可用，但 Gradle/AGP 需 JDK17；本机 JDK17 在 `C:/Users/admin/.jdks/jbr-17.0.14`（13-Qyaill 文档记载） |
| flutter / dart | 未安装（`flutter --version` 无输出后超时） | **不能现场编 Flutter / Android APK** |
| android sdk | `D:/agsdk` 存在（13-Qyaill 文档引用 build-tools 35.0.0）【未验证完整】 | 不保证可完成 Gradle 构建 |

**结论**：本次"核心整合功能"必须交付**不依赖 Flutter/Android SDK 的可运行整合内核**（Node 服务 + Web 控制台），
Android/Flutter 侧的落地以模块映射与迁移计划形式给出，不伪造编译产物。

---

## D. 两项目对照速览（详见 docs/10-analysis.md）
| 维度 | dsh-Go | Aiqyll |
|---|---|---|
| 形态 | Flutter + Kotlin/iOS/ArkTS 多宿主 | Kotlin + Compose 单宿主 Android |
| 引擎 | DSH（Node in PRoot），HTTP/WS 协议客户端 | 自研 Kotlin Agent 工作流（AgentWorkflow/StatefulAgentWorkflow） |
| 工具 | 引擎侧工具 + 手机操控 MCP + 原生插件 v1 | Kotlin `AgentTool` 注册表 + 能力/审批模型 + MCP |
| 审批 | SafetyGate（原生最终门）+ 三档确认 | ToolPermissionPolicy + PLAN/DENY/BUILD/AUTO + 可记忆前缀 |
| 工作区 | `filesDir/projects/<项目>` bind 到 `~/workspace` | 同上 + `/storage/emulated/0/Aiqyll/<项目>/` 产物层 |
| 预览 | 官方 WebView 兜底 + 插件视图卡 | livedev（INTERACT/PICK/DRAW + 阶段闸门 + 文件轮询刷新） |
| 远程 | dsh_remote（SSH/WebRTC/中继/Noise IK）+ 会话备份 | SSH 执行后端（较简单） |
| 扩展 | 插件 SDK + 市场 + 酒馆 + 桌宠 + 分享/论坛 | 技能/记忆/子代理/检查点/备份/悬浮窗/局域网共享 |
| 许可 | AGPL-3.0（品牌素材保留） | GPL-3.0（源自 AiCode） |
