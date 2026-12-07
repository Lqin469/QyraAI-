# 60 · Android APK（QyraAI 1.0.0）

> 目标：把 `qyra-fusion` 的「内核 + 控制台」变成可安装的 Android 应用。
> 结论：**已出可安装包**（v2+v3 签名，713 KB）；真机启动未验证（原因见 §6）。

## 1. 交付物

| 项 | 值 |
|---|---|
| APK | `dist/QyraAI-1.0.0-release.apk`（713,676 B） |
| 包名 / 版本 | `com.qyra.ai` / versionName `1.0.0`，versionCode `1` |
| SDK | minSdk 26 / targetSdk 34 / compileSdk 35 |
| 签名 | v2=true、v3=true；证书 `CN=QyraAI`，SHA-256 `cdab5f7f271916fc5e7a03bad5b3beacd41223f675bfcf8b21758c8db24a3dee` |
| 权限 | 仅 `android.permission.INTERNET` |
| 体积构成 | `classes.dex` 2.19 MB（含 Kotlin 内核）/ assets 76 KB |

## 2. 形态：进程内内核 + WebView

```
┌────────────────── Apk（单 Activity，无 AndroidX） ──────────────────┐
│ MainActivity(Kotlin)                                                │
│   ├─ Kernel(filesDir/qyra)      内核：store/bus/policy/pathGate/…    │
│   ├─ HttpServer(127.0.0.1:0)    ServerSocket + 手写 SSE              │
│   └─ WebView ──> http://127.0.0.1:<port>/  ← assets/public（控制台） │
└──────────────────────────────────────────────────────────────────────┘
```

- 唯一的跨层边界仍是 **HTTP + SSE**：WebView 只消费 `/v1/*`，与桌面版同一份契约。
- 没有引入 AndroidX / Compose / 协程：只有 `android.jar` + Kotlin 标准库，依赖面最小、构建稳定。
- 内核包 `com.qyra.ai.kernel` **不 import 任何 android.***，因此能在 JVM 上跑真测试。

## 3. 代码对照（JS 契约 → Kotlin）

| qyra-fusion（JS） | Android（Kotlin） | 说明 |
|---|---|---|
| `core/errors.mjs` | `kernel/Errors.kt` | 34 码四类 + 中文文案 + retryable |
| `core/bus.mjs` | `kernel/Bus.kt` | 每会话 seq、先落 `events.jsonl` 再投递、环形 2000、replay |
| `store/*` | `kernel/Store.kt` | 会话/消息/产物索引/主机/插件/审计，tmp+rename 原子写 |
| `kernel/policy.mjs` | `kernel/Policy.kt` | 12 格决策表纯函数 + 审批引擎（前缀记忆/超时） |
| `kernel/pathGate.mjs` | `kernel/PathGate.kt` | 9 参数名闸门；**命令无豁免**，`shell.exec` 只收 argv |
| `kernel/artifacts.mjs` | `kernel/Artifacts.kt` | 项目名校验、`_1/_2`、类型标签、`artifact.created` |
| `kernel/preview.mjs` | `kernel/Preview.kt` | 阶段机 4 边、双次确认轮询、合并刷新 |
| `kernel/tools.mjs` | `kernel/Tools.kt` | 9 个内置工具 + 描述符校验（D8 防藏参数） |
| `kernel/hosts.mjs` | `kernel/Hosts.kt` | authority 派生 id、四态、降级写禁、扇出到真实会话 |
| `kernel/plugins.mjs` | `kernel/Plugins.kt` | 声明/调用/视图资源沙盒 |
| `kernel/rpc.mjs` | `kernel/Rpc.kt` | 27 方法、`rpcId` 回传、业务错 200 |
| `engine/mock.mjs` | `Kernel.runTurn` | 确定性脚本：流式 → 工具 → 审批 → 产物 → 预览 → end |
| `http/server.mjs` + `sse.mjs` | `kernel/HttpServer.kt` | ServerSocket 路由、SSE、产物取件、预览 CSP、静态资源 |
| `Json`（自研） | `kernel/Json.kt` | 解析/序列化 ~250 行，单测与真机同一条路径 |

## 4. 验证（已执行）

```
./gradlew :app:testDebugUnitTest     # 16 tests / 16 pass
./gradlew :app:assembleRelease       # BUILD SUCCESSFUL
apksigner verify --print-certs -v    # v2=true v3=true
aapt2 dump badging                   # package/minSdk/targetSdk/launchable-activity 正确
```

JVM 测试覆盖（真起 HTTP 服务、真写文件、真发事件，不 mock）：

1. 12 格模式矩阵 + `AUTO×CONTROL_DEVICE` 强制降级；
2. 能力分类（空集算只读）；
3. 9 个路径参数名越界 + 绝对路径逃逸 + 容器路径等价；
4. `shell.exec` 只收 argv、cwd 越界优先报 `write_out_of_bounds`；
5. 产物重名 `_1/_2`、8 类类型标签、9 种非法项目名（含中文原因）；
6. 预览 5 条非法迁移被拒且状态不变 + 4 条合法路径；
7. `rpcId` 回传、未知方法 `biz.unknown_method`、27 方法齐全；
8. 工具注册表：9 个保序、非法描述符/重名/D8 拒绝；
9. `/v1/health`、`/v1/capabilities`（9 工具/13 item/14 能力）、静态首页 200、未知路由 404；
10. 端到端：ASK 出现前文件**一字未变** → 批准 → 主色变 `#2f6fed` → 产物登记 → `seq` 连续且含 `artifact.created` → `end` → 阶段停在 `AWAITING_CONFIRM`；
11. PLAN 写拦截 + 零副作用；
12. 批准后闸门失败：`tool.result` **恰好 1 条 failed**，错误带 `executed`；
13. 重启后 `seq` 不重置、不覆盖旧事件；
14. 降级主机写禁、`h_local` 幂等不可改名。

## 5. 构建

```bash
cd android
export JAVA_HOME=/c/Users/admin/.jdks/jbr-17.0.14        # 必须 JDK17
./gradlew :app:assembleRelease   -Pandroid.overridePathCheck=true
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

签名材料在 **仓库外** `../.signing/`（`keystore.properties` + p12），`.gitignore` 已排除；
缺失时自动退回未签名 release（CI 可跑通）。仓库内不含任何私钥。

## 6. 未验证项（必须如实标注）

| 项 | 状态 | 原因 / 补验方式 |
|---|---|---|
| 真机/模拟器启动 | **未验证** | 本机仅有 `android-30 google_apis_playstore` 镜像，ADB 授权需在窗口点「允许」，且无 KVM；`-no-window` 下 `adb` 一直 `unauthorized`。补验：`adb install -r dist/QyraAI-1.0.0-release.apk` 后看首页是否出现三栏 |
| WebView 控制台渲染 | **未验证**（仅静态资源一致性已查） | 同上；补验：启动后确认左会话/中对话/右预览三栏与顶部模式胶囊 |
| PICK/DRAW 手势 | **未验证** | 需 iframe 同源 + 触摸事件；桌面版逻辑未改，风险在 WebView 触摸穿透 |
| 设备控制 | 未实现（按设计） | `device.tap` 返回 `perm.device_control_unavailable`，需壳侧接无障碍/Shizuku |
| 真实引擎 | 未接（按设计） | `engine` 仍是确定性 mock，`capabilities.engine.kind="mock"` |

## 7. 与本期 PRD 边界的关系

APK 是**内核 PoC 的宿主**，不是最终产品：不打包 PRoot/Node、不做插件市场/分享/桌宠、不接真实 DSH。
它证明了「同一套契约可以脱离桌面直接装进手机」，为后续 Flutter/Compose 壳提供可运行的对照实现。

## 8. 补充：阶段机对齐与 UI 实测（同日）

**发现并修复的差异**：桌面 mock 引擎原本**不发** `preview.phase`，控制台阶段徽标一直停在 `IDLE`；而 Kotlin 版按 PRD P0-5 会在回合内推进。已在 `qyra-fusion/src/kernel/rpc.mjs` 补齐：

- 回合开始：`IDLE → GENERATING_UI`（仅从 IDLE 推进，不覆盖用户已确认的阶段）；
- 回合成功收尾：`GENERATING_UI → AWAITING_CONFIRM`，且**先定阶段再发 `end`**（与 Kotlin 版顺序一致）。

回归：`node --test` 155/155 通过；实测事件流 `seq 2 = IDLE→GENERATING_UI`、`seq 19 = GENERATING_UI→AWAITING_CONFIRM`、`seq 20 = end`。

**UI 实测（同一份 `assets/public` 控制台）**：

1. 首屏：三栏（会话 / 对话 / 预览）、顶部四档模式（ASK 选中）、主机「本机·就绪」、已连接、右栏预览渲染示例项目（主色 `#6b7280`）、产物空态；
2. 发「把首页按钮改成主色」后：助手逐字流式 → 审批弹层（工具 `fs.write` / 能力 `WRITE_WORKSPACE` / 模式 `ASK` / `path` / content 截断 / `bytes 1217` / 可记住 `fs.write:demo/*`）；
3. 允许一次后：工具卡「完成 161ms」、产物卡 `demo/index.html 1.2 KB 打开`、预览 iframe 自动刷新为主色 `#2f6fed`。

限制：该环境 CDP 鼠标事件被拒，交互是用 RPC 等价驱动、页面经 SSE 实时更新；WebView 内的触摸穿透（PICK/DRAW）仍未验证。
