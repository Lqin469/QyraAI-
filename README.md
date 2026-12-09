# QyraAI

手机与平板上的 AI 开发工作站：**一个对话页 + 一个执行容器**，两种运行模式。

- **内置 DeepSeek 模式** —— 不落地容器，直接与内置引擎对话；
- **AiQyll 模式** —— 交给容器 / 终端 / 远程主机执行。

两种模式共用同一套版式与交互动效，只在「色相 / 文案 / 起步预设」三处区分，切换后状态、配色、预设同时联动。

> 当前版本 **2.7.0**。**内置 DeepSeek 是真链路**（真接口、真流式、真错误码），配好 API Key 即可对话；**会话落在本机**（切走、杀进程都能捞回来）；**「终端」页接的是真实本机 shell**（`/system/bin/sh`，App 自己的 uid，不需要 root）。**Alpine 容器与远程主机仍未接管**，应用内所有对外的状态位都如实写着「部分接管」，没有伪装的运行态。

## 界面

**一行顶栏 + 侧边抽屉**，没有底部 Tab：

- 顶栏一行 52dp，浮在页面上：`[菜单] [DeepSeek | AiQyll 分段] [＋新建]`，切换分段即切换运行模式，配色与预设跟着变；
- 抽屉（手机）/ 常驻侧栏（平板）：顶部四个 Tab 胶囊（对话 · 工作台 · 终端 · 会话）→ 搜索框 → 会话列表 → 底部「模型与参数 / 设置」；
- 底部只有一个玻璃输入容器：状态胶囊（点击进设置）+ 附件条 + 输入框 + 发送键；
- **模式切换在顶栏分段**（设置页里也保留同一开关，两处同一份真值）。

**输入链路（2.3 新增）**：

- 输入框左侧「+」→ 旋转 45° 变「×」，向上弹出毛玻璃菜单：**相册 / 图片**（系统相册多选）、**拍照**、**文件**（本地文档 / 图片 / 代码文件，走系统文件选择器，多选，上限 9 个，单个 ≤20 MB）；
- 选中的附件以 64dp 圆角卡横排在输入框上方，**浅色遮罩 + 右上删除键**；点图片卡进全屏预览（双击 2.4× / 捏合 / 下拉关闭）；
- 发送键空输入时灰底禁用，有文字或附件后渐变高亮并呼吸；草稿自动保存，冷启动恢复；
- 平板（≥720dp）支持从系统文件管理器拖入文件。

**会话（2.6 新增）**：

- 每条对话都会**落在本机**（最多 30 条会话、每条留最近 200 条消息）；切页、切会话、杀进程都能捞回来；
- 抽屉与「会话」页显示真实列表：标题取首句问话前 20 字、副标题是「时间 · N 条」、选中行有模式色描边；
- 点列表直接切回那条对话；行尾 × 删除（有确认，不可撤销）；
- 顶栏 `⊕` 与抽屉「＋ 新对话」是**开新会话**，旧的那条仍留在列表里；
- 消息只存在本机，不上传；**附件不随会话保存**（临时文件），重开只剩文字。

**内置 DeepSeek 链路（2.5 新增）**：

- 在「模型与参数」里填 API Key 后，消息直接打到 DeepSeek 官方接口，**逐字流式**返回（SSE），不是整段跳出；
- 模型可选 `deepseek-chat`（DeepSeek-V3）/ `deepseek-reasoner`（DeepSeek-R1 推理）；Temperature / Top-P / 最大 Token 随每次请求发出；
- 出错不静默：401 密钥无效、402 余额不足、429 太频繁、断网，都直接写进气泡，翻回去还看得见；
- 切模式 / 清空会话 / 退出页面都会**主动断开在途请求**，旧回复不会串进新会话。

**模型与参数面板**（`QyraPanel`）：顶部齿轮、侧栏底部、状态行三处入口；手机半屏玻璃抽屉、平板右侧侧滑。含运行模式单选、模型下拉、Temperature / Top-P 滑块、上下文长度 / 最大 Token、API Key（可切换可见）、自定义 Base URL。API 31+ 用「页面快照 + 模糊」做成 15% 的深色玻璃；抓不到快照自动退化为磨砂填充。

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

Flutter 侧单测（27 条，覆盖布局 / 模式联动 / 通道契约 / 附件菜单 / 文件选择 / 预览 / 拖拽 / 草稿恢复）：

```bash
cd flutter && flutter test test/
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
| `android/.../terminal/` | 真实本机 shell 引擎（进程管理 + 路径规则，纯逻辑层可 JVM 单测） |
| `flutter/lib/qyra/` | **本项目的 UI**（品牌令牌、控制坞、双模式、覆盖页入口） |
| `flutter/lib/`、`flutter/assets/` | 上游 dsh-Go 的 Dart 源码与素材（原样保留） |
| `packages/` | `dsh_client` / `dsh_remote` / `dsh_tavern` / `dartssh2` |
| `开发文档/` | 开发日志、功能日志、开发过程恢复、UI 设计规范 |
| `docs/` | 方案与审查报告、实机截图 |

## 终端

「终端」页跑的是**真实命令**，不是演示输出：

- 引擎：`ProcessBuilder("/system/bin/sh", "-c", <命令>)`，工作目录 `files/terminal/workspace`；
- 权限：App 自己的 uid（`u0_aXXX`），**不需要 root**，能碰到的文件就是 App 私有目录；
- 可用：`ls` / `cat` / `echo` / `grep` / `find` / `df` / `ps` / `mkdir` / `rm` / `cp` / `mv` / `date` / `id` …；
- 不可用：`vi`、`top` 这类全屏程序（**没有 PTY**，没有窗口大小与颜色）；`apt` / `apk` 需要 root；交互式命令会挂在输入上，靠 20 秒超时兜住；
- 支持：命令历史（上一条）、清屏、中断正在跑的命令、`cd`（内建，不会越出 App 私有目录）、退出码提示；
- 切到别的页面再回来，历史与当前目录都还在。

## 状态

| 能力 | 状态 |
|---|---|
| 顶栏一行（菜单 / 模式分段 / 新建）、抽屉三段（Tab / 搜索 / 列表 / 底部入口） | 已完成 |
| 双模式联动（配色 / 文案 / 预设 / 状态四处） | 已完成 |
| 附件菜单（相册 / 拍照 / 文件）、浅色遮罩、删除键、发送键双态 | 已完成 |
| 文件选择（系统 SAF，多选，上限 9，单文件 20 MB） | 已完成（**未真机验证**） |
| 图片全屏预览（双击 / 捏合 / 下拉 / 页码） | 已完成（**未真机验证**） |
| QyraPanel 参数面板 + 本机持久化 | 已完成 |
| 面板真模糊（API 31+ 快照 + RenderEffect） | 部分（抓不到快照时退化为磨砂） |
| 平板拖入文件 | 部分（跨 App 拖放受 ROM 限制，未真机验证） |
| 草稿持久化与冷启动恢复 | 已完成 |
| 内置 DeepSeek 引擎（真实接口 + SSE 流式） | 已完成（**需要自备 API Key**） |
| 会话持久化 + 抽屉 / 会话页真实列表（切换 / 删除） | 已完成（**未真机验证**） |
| 新建会话（不再清空，旧会话留在列表里） | 已完成（**未真机验证**） |
| 终端：真实本机 shell（执行 / 历史 / 中断 / 清屏） | 已完成（**未真机验证**） |
| Alpine 容器 / 远程 SSH | 未接管 |
| 平板真机、TalkBack、200% 字号、对比度取色 | 未验证 |

详细台账见 `开发文档/功能日志.md` 与 `开发文档/开发过程恢复.md`。

## 许可

**AGPL-3.0**。本项目合并了两个上游：dsh-Go（AGPL-3.0）与 AiCode / 13-Qyaill（GPL-3.0），
GPL-3.0 → AGPL-3.0 单向兼容。来源与未使用项见 [`NOTICE.md`](NOTICE.md)。
