# QyraAI

手机与平板上的 AI 开发工作站：**一个对话页 + 一个执行环境**，两种工作方式。

- **内置 DeepSeek 模式** —— 只管对话：问、写、审、改，模型与推理走内置引擎；
- **AiQyll 模式**（默认）—— 对话之上再给你一个**能跑命令的本机终端**，边聊边动手。

**两种模式共用同一把密钥、同一个模型、同一条 SSE 流**，差别只在 AiQyll 额外提供本机终端与文件操作。切换只改「色相 / 文案 / 起步预设」三处，状态、配色、预设同时联动。

> 当前版本 **2.9.1**。**设置页是两级菜单**：一级按分组列入口，点进去才是具体设置（结构照 AiQyll，但只保留 QyraAI 真能落地的项）。**会话落在本机**，可重命名、置顶、按时间分组、按标题与正文搜索、批量删除；**「终端」页接的是真实本机 shell**（`/system/bin/sh`，App 自己的 uid，不需要 root）。**远程主机（SSH / 隧道）与 Alpine 容器仍未接入** —— 应用里不再写「部分接管」这类完成度声明，能做到的事直接写，做不到的不占位。

## 界面

**一行顶栏 + 侧边抽屉**，没有底部 Tab：

- 顶栏一行 52dp，浮在页面上：`[菜单] [DeepSeek | AiQyll 分段] [＋新建]`，切换分段即切换工作方式，配色与预设跟着变；
- 抽屉（手机）/ 常驻侧栏（平板）：顶部四个 Tab 胶囊（对话 · 工作台 · 终端 · 会话）→ 搜索框 → 会话列表 → 底部「设置」；
- 底部只有一个玻璃输入容器：状态胶囊（点击进设置）+ 附件条 + 输入框 + 发送键。

**设置页（2.9.1 重排为两级菜单）**：

一级是分组菜单，点进条目才是具体设置 —— 骨架照 AiQyll（通用设置 / AI 配置 / 数据与诊断 / 权限与后台 / 帮助与关于），但**只保留 QyraAI 有真实能力的入口**，没有对应能力的一律不摆（MCP / 子代理 / 容器 / 远程 / 局域网 / 悬浮窗 / 日志 / 使用统计）。

- **通用设置**：主题外观（跟随系统 / 深 / 浅，即时生效）、终端设置（命令超时 10–120 秒，改完对下一条命令生效）；
- **AI 配置**：AI 供应商（API Key 默认掩码可切明文、Base URL、`测试连接并拉取模型` 打 `GET {base}/models`、模型下拉）、默认模型、模型与参数（温度 / Top-P / 单次输出上限 / 上下文长度，松手即存）、技能（内置三条 + 自建，可启停、可插入输入框）、提示词（纯自建的常用片段，一点插入）；
- **数据与诊断**：账户余额（`GET {base}/user/balance` 的**账户余额**，不是本机消耗 —— 两个数字对不上是正常的）、存储（终端工作区与缓存占用，可分别清空，**不碰聊天记录**）、备份与还原（文本文件导出 / 导入，默认**不含** API Key）；
- **权限与后台**：应用权限（如实列出只申请了 INTERNET / ACCESS_NETWORK_STATE，可跳系统设置）；
- **帮助与关于**：使用手册、开源与来源、关于；
- 这一屏**没有保存按钮** —— 改完就落盘（密钥字段 500ms 防抖），不会出现"改了没点保存"；
- 密钥**明文存在应用私有目录**，设置页里写明了这一点，没有藏着。

**会话管理（2.8 补齐）**：

- **长按**任意会话 → 底部面板：重命名 / 置顶 / 多选 / 删除（行尾不再挂 ×）；
- **六档时间分组**：置顶 · 今天 · 昨天 · 7 天内 · 30 天内 · 更早（按日历日切，空组不出现）；
- **搜索标题和内容**：命中处变色，正文命中时行副标题换成带上下文的片段；
- **多选批量删除**：全选 / 清空 / 删除，删前二次确认。

**附件**：

- 输入框左侧「+」→ 旋转 45° 变「×」，向上弹出毛玻璃菜单：**相册 / 图片**（系统相册多选）、**拍照**、**文件**（本地文档 / 图片 / 代码文件，走系统文件选择器，多选，上限 9 个，单个 ≤20 MB）；
- 选中的附件以 64dp 圆角卡横排在输入框上方，**浅色遮罩 + 右上删除键**；点图片卡进全屏预览（双击 2.4× / 捏合 / 下拉关闭）；
- 发送键空输入时灰底禁用，有文字或附件后渐变高亮并呼吸；草稿自动保存，冷启动恢复；
- 平板（≥720dp）支持从系统文件管理器拖入文件。

**会话持久化（2.6 起）**：

- 每条对话都会**落在本机**（最多 30 条会话、每条留最近 200 条消息）；切页、切会话、杀进程都能捞回来；
- 标题取首句问话前 20 字，副标题是「时间 · N 条」；
- 顶栏 ⊕ 与抽屉「＋ 新对话」是**开新会话**，旧的那条仍留在列表里；
- 消息只存在本机，不上传；**附件不随会话保存**（临时文件），重开只剩文字。

**对话链路**：

- 消息直接打到 OpenAI 兼容接口，**逐字流式**返回（SSE），不是整段跳出；
- 模型可用内置两款，也可由 `GET /models` 自动发现；Temperature / Top-P / 最大 Token 随每次请求发出；
- 出错不静默：401 密钥无效、402 余额不足、429 太频繁、断网，都直接写进气泡，翻回去还看得见；
- 切模式 / 清空会话 / 退出页面都会**主动断开在途请求**，旧回复不会串进新会话。

**模型与参数面板**（`QyraPanel`）：侧栏底部入口；手机半屏玻璃抽屉、平板右侧侧滑。含 Temperature / Top-P 滑块、上下文长度 / 最大 Token。API 31+ 用「页面快照 + 模糊」做成 15% 的深色玻璃；抓不到快照自动退化为磨砂填充。**密钥与模型选择不在这里**，在设置页（2.8 起）。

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
- 2.8 起扩容：宿主 → Dart `mode` / `clearSession` / `newSession` / `openSession` / `deleteSession` / `renameSession(id,title)` / `setSessionPinned(id,pinned)` / `deleteSessions(ids)` / `insertText(text)`；Dart → 宿主 `cleared` / `sessions{items,activeId}`（每条含 `pinned` 与 `excerpt`）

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

Flutter 侧单测（49 条，覆盖布局 / 模式联动 / 通道契约 / 附件菜单 / 文件选择 / 预览 / 拖拽 / 草稿恢复 / 会话存储）：

```bash
cd flutter && flutter test test/
```

Kotlin 侧单测（44 条，覆盖终端路径规则与分行 / 会话时间分组与搜索 / 模型表解析 / 技能编码）：

```bash
cd android && ./gradlew :app:testDebugUnitTest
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
| `android/.../ui/config/` | 配置 / 模型表 / 模型拉取 / 技能包（全部可 JVM 单测） |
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
| **两种模式共用一条链路**（同一密钥 / 同一模型 / 同一条 SSE） | 已完成 |
| **设置页即配置中心**（Key / Base URL / 测试连接并拉模型 / 模型下拉） | 已完成（**未用真密钥跑通拉取**） |
| **本地技能包**（内置三条 + 自建，可启停、可插入输入框） | 已完成（是提示词模板，**不是插件运行时**） |
| **账户余额**（抽屉一行 + 设置页卡片，`GET {base}/user/balance`） | 已完成（**未用真密钥验证**；第三方端点通常没有此接口） |
| **会话管理**（长按面板 / 六档分组 / 置顶 / 标题+正文搜索 / 批量删除 / 重命名） | 已完成（**未真机验证**） |
| 附件菜单（相册 / 拍照 / 文件）、浅色遮罩、删除键、发送键双态 | 已完成 |
| 文件选择（系统 SAF，多选，上限 9，单文件 20 MB） | 已完成（**未真机验证**） |
| 图片全屏预览（双击 / 捏合 / 下拉 / 页码） | 已完成（**未真机验证**） |
| QyraPanel 参数面板 + 本机持久化 | 已完成 |
| 面板真模糊（API 31+ 快照 + RenderEffect） | 部分（抓不到快照时退化为磨砂） |
| 平板拖入文件 | 部分（跨 App 拖放受 ROM 限制，未真机验证） |
| 草稿持久化与冷启动恢复 | 已完成 |
| 流式对话（OpenAI 兼容接口 + SSE） | 已完成（**需要自备 API Key**） |
| 会话持久化 + 抽屉 / 会话页真实列表 | 已完成（**未真机验证**） |
| 终端：真实本机 shell（执行 / 历史 / 中断 / 清屏） | 已完成（**未真机验证**） |
| Alpine 容器 / 远程 SSH | 未接入 |
| 平板真机、TalkBack、200% 字号、对比度取色 | 未验证 |

详细台账见 `开发文档/功能日志.md` 与 `开发文档/开发过程恢复.md`。

## 许可

**AGPL-3.0**。本项目合并了两个上游：dsh-Go（AGPL-3.0）与 AiCode / 13-Qyaill（GPL-3.0），
GPL-3.0 → AGPL-3.0 单向兼容。来源与未使用项见 [`NOTICE.md`](NOTICE.md)。
