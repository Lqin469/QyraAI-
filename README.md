# QyraAI

手机与平板上的 AI 开发工作站：**一个对话页 + 一个执行容器**，两种运行模式。

- **内置 DeepSeek 模式** —— 不落地容器，直接与内置引擎对话；
- **AiQyll 模式** —— 交给容器 / 终端 / 远程主机执行。

两种模式共用同一套版式与交互动效，只在「色相 / 文案 / 起步预设」三处区分，切换后状态、配色、预设同时联动。

> 当前版本 **2.2.0**。界面已完整成型并可在真机运行，但**两条执行链路都还没有接入真实后端**——应用内所有状态位都如实写着「未接入 / 未接管」，没有伪装的运行态。

## 界面

**顶部统一导航栏 + 侧边栏**，没有底部 Tab：

- 顶部两级：身份行（菜单 / 字标 / 设置）+ 四个 Tab（对话 · 工作台 · 终端 · 会话），选中色跟随当前模式；
- 侧边栏：手机是抽屉，平板常驻，分「主要」「配置」两组；
- 底部只有一个玻璃输入容器：只读状态行（点击进设置）+ 输入框 + 发送键；
- **模式切换在设置页**（「运行模式」单选），主界面不再放开关。

| 手机首页 | 侧边栏抽屉 |
|---|---|
| ![chat](docs/shots/v22-chat.png) | ![drawer](docs/shots/v22-drawer.png) |

| 设置（运行模式） | 平板（侧栏常驻） |
|---|---|
| ![settings](docs/shots/v22-settings.png) | ![tablet](docs/shots/v22-tablet.png) |

## 架构

```
┌────────── Android App（单 Activity）──────────┐
│ Kotlin / Compose 外壳                          │
│   QyraRoot：根页面 + 覆盖页（QyraPanel）        │
│   MethodChannel "qyra/host"  ←→  Flutter        │
│ ┌────────────────────────────────────────────┐ │
│ │ Flutter 引擎（add-to-app，texture 渲染）      │ │
│ │   lib/qyra/  新 UI（品牌令牌 / 控制坞 / 双模式）│ │
│ │   lib/       dsh-Go 全量 Dart（待接引擎）      │ │
│ └────────────────────────────────────────────┘ │
└────────────────────────────────────────────────┘
```

- 构建栈：Gradle 9.3.1 · AGP 9.1.0 · Kotlin 2.4.0 · compileSdk/targetSdk 36 · minSdk 26 · Flutter 3.51
- 通道契约：Dart → 宿主 `openPanel(panel)` / `setMode(mode)`；宿主 → Dart `getMode`

## 构建

> **首次克隆后先跑一次 `flutter pub get`**（在 `flutter/` 目录）：它会把 `.android/` 重新生成出来，
> 而 `android/settings.gradle` 依赖其中的 `include_flutter.groovy` 才能把 Flutter module 接进 Gradle。
> 两个 `local.properties` 不入库，需要填本机路径：`android/local.properties` 的 `sdk.dir`
> 与 `flutter/.android/local.properties` 的 `flutter.sdk`。

```bash
cd android
unset CODEBUDDY_MCP_CONFIG          # Windows 上环境块超限会让 AAPT2 报假错
export JAVA_HOME=<JDK 17>
export ANDROID_HOME=<Android SDK>
./gradlew :app:assembleDebug        # 调试包
./gradlew :app:assembleRelease      # 分发包（debug keystore 签名，非上架包）
```

Flutter 侧单测（5 条，覆盖布局 / 模式联动 / 通道契约）：

```bash
cd flutter && flutter test test/qyra_shell_layout_test.dart
```

启动参数（自动化截图与深链入口）：

```bash
adb shell am start -n com.qyra.ai/.MainActivity -e mode aiqyll -e tab terminal
#   mode  = deepseek | aiqyll
#   tab   = chat | workspace | terminal | sessions
#   panel = settings（打开设置覆盖页）
```

## 目录

| 路径 | 内容 |
|---|---|
| `android/` | Kotlin/Compose 外壳（Gradle 根工程，包名 `com.qyra.ai`） |
| `flutter/lib/qyra/` | **本项目的 UI**（品牌令牌、控制坞、双模式、覆盖页入口） |
| `flutter/lib/`、`flutter/assets/` | 上游 dsh-Go 的 Dart 源码与素材（原样保留） |
| `packages/` | `dsh_client` / `dsh_remote` / `dsh_tavern` / `dartssh2` |
| `开发文档/` | 开发日志、功能日志、开发过程恢复、UI 设计规范 |
| `docs/` | 方案与审查报告、实机截图 |

## 状态

| 能力 | 状态 |
|---|---|
| 顶部导航栏、侧边栏、设置覆盖页、双模式联动、双向通道 | 已完成 |
| 内置 DeepSeek 引擎 | 未接入 |
| Alpine 容器 / 真实终端 / 远程 SSH | 未接管 |
| 平板真机、TalkBack、200% 字号 | 未验证 |

详细台账见 `开发文档/功能日志.md` 与 `开发文档/开发过程恢复.md`。

## 许可

**AGPL-3.0**。本项目合并了两个上游：dsh-Go（AGPL-3.0）与 AiCode / 13-Qyaill（GPL-3.0），
GPL-3.0 → AGPL-3.0 单向兼容。来源与未使用项见 [`NOTICE.md`](NOTICE.md)。
