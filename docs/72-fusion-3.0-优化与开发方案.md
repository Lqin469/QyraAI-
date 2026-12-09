# 融合版 3.0 · 优化与开发方案

> 日期：2026-12-09　状态：**方案（未开工）**　适用工程：`F:\AIzyqu\AIgzqu\QyraAI`
> 一句话：**沐云杪AI 的 Compose 设计系统当皮肤与骨架，dsh-Go 的动效与渲染当肌肉，dsh-Go ＋ AiQyll 的功能当器官，QyraAI 已跑通的嵌入式壳当血管。**
> 本文只写「怎么合、先做哪一步、坑在哪」。过程流水仍归 `开发文档/开发日志.md`。

---

## 0. 这份文档怎么用

### 0.1 事实边界（读了什么）

| 来源 | 读了 | 用途 |
|---|---|---|
| 6-沐云杪AI | `MuyunMiaoAI/` 全部 `.kt` 文件清单、`core:ui` 的 `Palette.kt` / `Motion.kt` / `Theme.kt` / `AppChrome.kt`、`app/build.gradle.kts`、`libs.versions.toml`、`docs/ui-design-system.md`、`docs/00-overview.md`、`docs/devlog/*` 目录、`feature/settings/BalanceRepository.kt`、`LICENSE`、`AGENTS.md` | UI 底座与模块盘点 |
| dsh-Go | `README.md`、`docs/design/polish-guide.md`、`docs/design/libraries-fx.md`、`docs/design/rendering.md`、`docs/design/roleplay-ui.md`、`docs/guide/zh/13-tavern.md`、`docs/guide/zh/02-models.md`、`docs/testing/oauth-quota.md`、`app/pubspec.yaml`、`app/lib/state/account_state.dart`（头部）、目录树与 docs 全量文件名 | 动效、渲染、酒馆、账号 |
| 13-Qyaill | `AGENTS.md`、`d开发文档/功能日志.md`（前 120 行 + 关键词全量命中）、`ProviderBalanceRunner.kt`、`ProviderBalance.kt`、`ReadOnlyProjectBinder.kt` | 余额、绑定目录、执行链路 |
| QyraAI | `README.md`、`docs/70-rebuild-2.0.md`、`docs/71-ui-2.1.md`、`开发文档/开发过程恢复.md`（1–399 行）、`开发文档/UI设计规范.md` 章节索引、`android/app/build.gradle.kts`、`android/settings.gradle`、`flutter/pubspec.yaml`、`flutter/lib/qyra/` 文件清单、`qyra_brand.dart`、`QyraConfigStore.kt` 摘要、`MainActivity.kt` 通道摘要 | 已开发基线 |

**没读的**（本文不含其结论）：dsh-Go 的 `docs/design/*` 余下 60 余篇、`market/`、`runtime/` 脚本、`site/`；Qyaill 的 711 个 `.kt` 正文（只读了三份关键文件与日志）；沐云杪的 40 余个 `devlog` 正文。

### 0.2 标注规则

- **【待确认】**：需要用户拍板或需要真机/真账号验证，本文不替它下结论。
- **【暂无资料】**：四方都没有的东西。
- 人日一律是**估算**，按「熟悉本工程的一名开发者」计。

### 0.3 三条不许破的规则

1. **能搬就不重写**。dsh-Go 的酒馆、渲染管线、主题推导，AiQyll 的容器、绑定、余额、悬浮球，都是已经过测试的成品；重写等于把它们的坑再踩一遍。
2. **一份真源**。颜色、字号、圆角、动效时长只允许有一个定义处；任何「Compose 写一套、Flutter 再写一套」都会在两周内分叉。
3. **许可证先合规**。三方都是 copyleft（GPL-3.0 ×2 + AGPL-3.0），合并产物**只能是 AGPL-3.0 且必须开源**；dsh-Go 的 Deepy／鲸娘形象**不在** AGPL 授权内，必须换掉（见 §9.4）。

---

## 1. 结论先行

### 1.1 目标形态

一个 App，三个入口层级：

```
┌─ 对话（主位，默认页）── 原生 Compose 外壳 + 内嵌 Flutter 渲染面
│    模式：API Key 直连 ｜ 本机容器 ｜ 远程主机
├─ 酒馆（第二个主位）──── Flutter 整页（dsh_tavern 引擎原样）
└─ 侧区（抽屉）────────── 笔记 · 待办 · 知识库 · 记忆 · 终端 · 工作台 · 设置
```

一句话的用户感知：**「一个能聊天、能养角色、能动手干活、还能记事的 App」，而不是四个 App 拼在一起。**

### 1.2 六个架构决定（后文都围绕这六条）

| 编号 | 决定 | 理由（一句话） | 代价 |
|---|---|---|---|
| **D0** | **以沐云杪工程为基线 fork 新壳**，把 QyraAI 的 Flutter 宿主层与通道移进来；QyraAI 的 `QyraRoot` 停止演进 | 沐云杪已有近 20 条路由、抽屉、双主题、15 个成品页；QyraAI 的壳只有 4 个覆盖页，反向搬是几十个页面的体力活 | 沐云杪的构建栈必须升级（M0） |
| **D1** | **Flutter 只承载不可替代的渲染与引擎**：对话消息渲染、酒馆、着色器特效、DSH 客户端。壳、导航、设置、列表全部原生 Compose | Flutter 与 Compose 不能合进同一棵 UI 树；但酒馆引擎（Dart，191 个测试文件）重写成 Kotlin 等于重做产品 | 双栈调试、包体增加 |
| **D2** | **构建链实际只剩一条**：Flutter 3.47.7 + AGP 9.1.0 + Kotlin 2.4.0 + Gradle 9.3.1（dsh-Go 与 QyraAI 双证；M0 花半天验一次例外）；沐云杪随之升级，Hilt 可能必须改 KSP | 嵌入 Flutter 后，壳被 Flutter 的 gradle 插件钉在 AGP 9（AGP 8.x 实测抛 `Could not create plugin of type 'FlutterPlugin'`） | 沐云杪全模块升级（+5～8 人日），kapt→KSP 是最大单点风险 |
| **D3** | **设计令牌单真源 `muyun_tokens.json`**，Compose 与 Flutter 各自读它，测试断言两边色值/时长一致 | 「两套视觉语言」是 QyraAI 现在最大的观感缺陷（壳是紫青玻璃，Flutter 页是上游雾蓝） | 多一个生成/校验步骤 |
| **D4** | **执行能力分三档，默认最轻**：API Key 直连（默认，零安装）→ 本机容器（可选下载 ~1 GB）→ 远程主机 | dsh-Go 的 1 GB 运行时是首启劝退的主因；QyraAI 的「未接管」是另一个极端 | 容器链路要单独排期 |
| **D5** | **不设底部 Tab**：一个对话主位 + 抽屉分区 + 覆盖页 | 沐云杪与 QyraAI 2.1 的裁决一致，两边的教训都指向这里 | 新用户需要一次引导 |

### 1.3 明确不做（第一版）

- ❌ 插件市场（dsh-Go 的 `market/` 整套）——维护成本远高于收益，先只保留「本地插件开关」。
- ❌ 鲸屿 3D 盒庭、伙伴小屋 Live2D、桌宠跟随桌面——素材不授权且性能风险高，第二版再评估。
- ❌ iOS / 鸿蒙宿主。
- ❌ 网页版（dsh-Go 的 `site/`、`assets/web/`）——用户已明确不采用其网页设计。
- ❌ 桌面端。

### 1.4 明天就能开工的三件事

1. 验 M0 的唯一问题：`Flutter 3.47.7 + AGP 8.9.2` 能否构建（半天）。不能就做沐云杪的升级（D2 / §3.5）。
2. 把 `muyun_tokens.json` 与两端读取器写出来（1 人日），先只接颜色。
3. 用沐云杪壳 + QyraAI 的 Flutter 宿主，让「一个对话页」在沐云杪的顶栏/抽屉下跑起来（3 人日）——这是整个方案的第一个可看成果。

---

## 2. 四源盘点

### 2.1 沐云杪AI —— UI 底座

| 项 | 事实 |
|---|---|
| 许可证 | **GPL-3.0**（`MuyunMiaoAI/LICENSE` 全文 GPLv3） |
| 包名 | `com.memuo.app`，namespace 同名 |
| SDK | compileSdk 36 / minSdk 26 / targetSdk 36 |
| 版本 | `versionName 0.9.13` / `versionCode 41`（**注意：根 `AGENTS.md` 还写着 0.4.0 / v0.6.2，已过期**） |
| 构建栈 | AGP **8.9.2** · Gradle **8.13** · Kotlin **2.1.20** · Hilt **2.56.2（kapt）** · Compose BOM **2026.05.00** |
| ABI | **仅 arm64-v8a**（MNN/LiteRT 的 `.so` 只有 arm64） |
| 模块 | `app` + `core:{ui, db, storage, device, models, search, lan, ingest, ai:{engine, embed, memory, tools}}` + `feature:{chat, notes, settings}` |

**已实现（真功能，非演示）**

| 域 | 内容 |
|---|---|
| 设计系统 | 三层色彩（1 品牌 + 6 模块 + 3 中性）、动效令牌、圆角/投影令牌、16 个组件、全局壁纸（16 套渐变 + 上传裁切）、深浅双主题 |
| 导航 | 顶栏（菜单 / 常规·AI 分段 / 新建）＋ 抽屉 ＋ `NavHost`；页面过渡 **入 300ms / 出 90ms** |
| 笔记 | 列表 / 编辑 / 回收站（Room） |
| 待办 | 清单、勾选、删除线 |
| 知识库 | 文件夹（云端/私密/自建）→ 详情 → 投喂 → 分块入库 |
| 记忆 | 事实 / 偏好 / 待办三类，统计卡、搜索、时间线分组 |
| 云端对话 | `CloudApiClient`：SSE 流式、指数退避重试 ×3、超时配置、错误文案归一（401/402/429） |
| 本地模型 | MNN 推理链、GGUF 导入、运行监控（加载耗时/首 token/token 计数）、LiteRT 路线 |
| 检索 | 嵌入（MNN）+ HybridRetriever + RAG 问答 + 文件索引（需用户显式授权） |
| 设备 | 自检（型号/CPU/内存/存储 + PASS/WARN/FAIL）、Shizuku/libsu 真授权、无线 ADB 引导 |
| 迁移 | NSD 设备发现 + TCP 传输 + QUERY/HAVE 断点续传 + `.part` 续写 |
| 运维 | 崩溃日志、用量统计 `AiUsageStore`、**余额 `BalanceRepository`（`GET /user/balance`，自带剥 `/v1`）** |

**独有优势**：唯一一套「已经写进规范文档、且有禁止事项清单」的 Compose 设计系统；唯一有本地模型 + RAG + 记忆的产品级实现；唯一 targetSdk 36 的现代工程（**代价：与容器互斥，见 §6.6**）。

**短板**：见 §7.1。

### 2.2 dsh-Go —— 动效与能力源

| 项 | 事实 |
|---|---|
| 许可证 | **AGPL-3.0**；`sdk/` 与 `examples/` 为 MIT |
| 版本 | `app/pubspec.yaml` 1.7.0 |
| 规模 | `app/lib` **1,319** 个 Dart、`app/android` **904** 个 Kotlin、4 个 path 包（`dsh_client` / `dsh_remote` / `dsh_tavern` / `dartssh2`）+ PRoot 运行时 |
| 运行时依赖 | Flutter **3.47.7**（工具链脚本）/ Dart `^3.13.4` |
| 构建栈 | AGP **9.1.0** · Kotlin **2.4.0**（`app/android/settings.gradle.kts`） |
| SDK | minSdk **26** / targetSdk **28**（刻意，避开 Android 10+ 对私有目录 exec 的限制） |
| 关键包 | `gpt_markdown 1.4.0`、`webview_flutter 4.14.1`、`xterm 4.0.0`、`sherpa_onnx 1.13.4`（**4 个 ABI 变体**）、`flutter_webrtc 1.6.3`、`sqlite3`、`flutter_secure_storage`、`archive`、`file_picker 13.1.0`、`share_plus` |

**它最强的东西（也正是这次要拿的）**

1. **动效体系**：`AppMotion`（90/160/240/340ms 四档 + 弹簧 + `settle`）＋「灵动档」开关；22 种已落地效果（清单见 §4.6）；系统关动画时全部归零。
2. **渲染管线**：流式 Markdown 尾段修补、KaTeX 公式、表头加粗、56 种代码高亮、Mermaid 全屏预览、`<details>`、GitHub 提示块、产物图片按会话缓存。
3. **主题推导**：OKLCH 六套预设（雾蓝/黛青/暮紫/松石/琥珀/石墨）、自定义色相、跟随壁纸（Android 12 `system_accent1_500`）、对比度守卫（3:1 / 4.5:1）。
4. **酒馆**：SillyTavern 兼容（角色卡 PNG/JSON/CHARX、世界书、预设、正则、人设、快速回复）、三种排版（气泡/小说/视觉小说）、三级渲染（原生 → 沙箱 WebView 岛屿 → 整页画布）、分支树、状态面板、导演、群聊、Live2D、导出 EPUB/TXT/长图。
5. **账号**：DeepSeek PKCE OAuth，由**本机引擎**持有 code exchange 与凭据，回调走 `127.0.0.1:<port>/oauth/callback`，浏览器用 Custom Tab（RFC 8252）。
6. **宿主能力**：PRoot Ubuntu + Node、手机操控（无障碍 / Shizuku）、自更新、分享卡与回放链接、语音（识别/朗读/通话）。

**短板**：见 §7.2。最要命的两条是**品牌素材不授权**与**首启 1 GB 运行时**。

### 2.3 AiQyll（13-Qyaill）—— 执行与运维能力源

| 项 | 事实 |
|---|---|
| 许可证 | **GPL-3.0** |
| 包名 | `applicationId com.qyaill.yzqy`（**永不变**）/ namespace `com.aiqyll` |
| 版本 | 2.22，APK ≈ 23.1 MB |
| SDK | compileSdk 36 / minSdk 26 / **targetSdk 28（刻意锁死）** |
| 构建栈 | Kotlin + Compose + Hilt + DataStore；JDK 17；`-Pandroid.overridePathCheck=true`；源码路径含中文 |
| 规模 | 711 个 Kotlin，`app` + `terminal-emulator` + `terminal-view` |

**它最强的东西**

1. **绑定目录**（`ReadOnlyProjectBinder` + `ProjectBindGuard`）：会话 → 规范化绝对路径；工具参数改写进 `~/workspace/<绑定名>/...`；写越界返回 `PROJECT_BIND_WRITE_OUT_OF_BOUND`，跨目录读放行但记 `ProjectBindGuard cross-dir-read`；绑定会话的规则只从绑定目录读，缺失时内置默认并明说，**不回退别的目录**。
2. **余额**（`ProviderBalanceRunner`）：内置 `GET /user/balance`（Bearer），解析 `is_available` / `balance_infos[0]`（`total_balance`、`granted_balance`、`topped_up_balance`、`currency`）→ 转成 Adaptive Card；含**充值/赠送双行**、**峰谷时段**（Asia/Shanghai 00:30–08:30 谷时半价）、**今日消耗**、**位置切换**（输入框上方 ↔ 侧边栏「设置」上方）。
3. **执行链路**：PRoot Alpine + Termux `terminal-emulator`/`terminal-view`（真 PTY）+ 内置 `libadb.so`（静态 aarch64，`nativeLibraryDir` 可 exec）+ 无线 ADB 配对（`AdbWirelessManager`）。
4. **运维面**：悬浮球/气泡（两窗口一套状态、`placeBubble()` 纯函数算位置与贴合角、**松手不吸附**）、存储精细删除（`StorageDeletionRules` 三档后果文案）、防烧屏三模式、屏幕常亮、睡眠模式、队列/草稿/运行中停止、提示词优化与撤回。
5. **开发直显**（`feature/livedev`）：WebView 实时预览 + 点选唯一性闸门 + 涂画标注 + 显式确认阶段。

**短板**：见 §7.3。核心是**历史命名包袱**（`aicode` / DB 名 / GitHub slug）与**711 个 `.kt` 的功能过载**；targetSdk 28 是约束不是缺点（§6.6）。

### 2.4 QyraAI —— 已跑通的融合壳

| 项 | 事实 |
|---|---|
| 许可证 | **AGPL-3.0**（README 已声明合并 dsh-Go AGPL + AiCode GPL） |
| 包名 | `com.qyra.ai` |
| 版本 | `build.gradle.kts` 已是 **2.8.0 / versionCode 10**（**文档记 2.7.0，滞后一版**） |
| 构建栈 | Gradle **9.3.1** · AGP **9.1.0** · Kotlin **2.4.0** · Compose BOM **2026.01.00** · Flutter 3.51(master) · Dart `^3.14.0-85.0.dev` |
| 已发布包 | `dist/QyraAI-2.7.0-release.apk` 68,031,138 B（debug keystore 签名） |

**已经真跑通的**：Kotlin/Compose 壳 + 嵌入 Flutter（texture 模式、显式 `executeDartEntrypoint`、`EnableImpeller=false` 走 Skia）；双模式（DeepSeek 紫蓝 / AiQyll 青绿）；会话持久化（SharedPreferences，30 会话 × 200 条）；真本机 shell 终端（`/system/bin/sh -c`，无 PTY）；内置 DeepSeek SSE（90s 双段超时、401/402/429 中文化）；`QyraPanel` 参数面板；附件（相册/拍照/文件，9 个 ×20 MB）＋ 图片预览 ＋ 草稿恢复。

**短板**：见 §7.4。最要紧的是**两套视觉语言**与**执行后端大半未接**。

### 2.5 能力矩阵：谁最强就用谁

| 能力域 | 沐云杪 | dsh-Go | AiQyll | QyraAI | **采用** |
|---|---|---|---|---|---|
| Compose 设计系统 | ★★★ | — | ★★ | ★ | **沐云杪** |
| 动效编排 | ★★ | ★★★ | ★★ | ★ | **dsh-Go 编排 + 沐云杪数值** |
| Markdown/流式渲染 | ★ | ★★★ | ★★ | ★ | **dsh-Go** |
| 酒馆角色扮演 | — | ★★★ | — | — | **dsh-Go** |
| 云端 SSE 健壮性 | ★★★ | ★★ | ★★ | ★★ | **沐云杪** |
| 本地模型 / RAG / 记忆 | ★★★ | — | — | — | **沐云杪** |
| DeepSeek 账号 OAuth | — | ★★★ | ★ | — | **dsh-Go（依赖引擎）** |
| 余额 | ★★ | ★★ | ★★★ | — | **AiQyll 语义 + 沐云杪实现** |
| 绑定目录 | — | ★ | ★★★ | — | **AiQyll** |
| 容器 / 真终端 | — | ★★★ | ★★★ | ★ | **AiQyll（Termux）+ dsh-Go（PRoot 打包）** |
| 悬浮球 | — | — | ★★★ | — | **AiQyll** |
| 主题推导 | ★★ | ★★★ | ★ | ★ | **dsh-Go（OKLCH）+ 沐云杪色值** |
| 构建已验证的嵌入壳 | — | — | — | ★★★ | **QyraAI** |

### 2.6 四方短板合并

| # | 问题 | 来自 | 处置章 |
|---|---|---|---|
| 1 | 文档五件缺失（`d开发文档/` 为空） | 沐云杪 | §7.1 / §9.5 |
| 2 | 根 `AGENTS.md` 版本过期一整个大版本 | 沐云杪 | §7.1 |
| 3 | 仅 arm64，模拟器无法跑 | 沐云杪 | §7.1 |
| 4 | AGP 8.9 / Kotlin 2.1 与嵌入 Flutter 要求的 AGP 9 / Kotlin 2.4 不同代 | 沐云杪 | §3.5 |
| 5 | 品牌素材（Deepy/鲸娘）不授权 | dsh-Go | §9.4 |
| 6 | 首启 1 GB 运行时 | dsh-Go | §7.2 / §6.6 |
| 7 | 构建依赖 Flutter master，版本漂移 | dsh-Go + QyraAI | §3.5 |
| 8 | targetSdk 冲突（dsh-Go/AiQyll 锁 28，沐云杪 36） | 三方 | §6.6 / Q7 |
| 9 | 中文路径构建坑（AIDL/编码/单测） | AiQyll | §7.3 / §9.2 |
| 10 | 两套视觉语言 | QyraAI | §4.8 |
| 11 | 执行后端「部分接管」 | QyraAI | §8 M5 |
| 12 | 无 DI / 无 DB，配置层手写 SharedPreferences | QyraAI | §6.5 |
| 13 | 文档滞后（2.7 vs 2.8；§2 的 `qyra-fusion` 已不存在） | QyraAI | §9.5 |
| 14 | 包体（debug 180 MB / release 68 MB） | QyraAI + dsh-Go | §8 M7 |

---

## 3. 架构裁决

### 3.1 三个候选

| 方案 | 做法 | 判决 |
|---|---|---|
| **A. 纯 Compose，把 dsh-Go 的动效与酒馆全部重写成 Kotlin** | 单栈、包小、构建简单 | ❌ 否决。酒馆引擎（`dsh_tavern`，191 个测试文件）+ SillyTavern 兼容 + 整页画布，重写等于重做产品；`gpt_markdown` 的流式能力也没有等价 Kotlin 库 |
| **B. 纯 Flutter，把沐云杪与 AiQyll 的原生能力写成 Platform Channel** | 单一 UI 语言，动效零损耗 | ❌ 否决。AiQyll 的 711 个 `.kt` 里大量是带 Compose UI 的 feature，剥 UI 等于重写（2.0 方案 A 已论证） |
| **C. Compose 主壳（沐云杪）+ 嵌入 Flutter（dsh-Go 渲染/酒馆）+ 原生能力层（AiQyll）** | 三块代码几乎原样保留 | ✅ **采用**，即 QyraAI 现有路线，但**壳的基线换成沐云杪** |

### 3.2 三层架构

```
┌──────────────────────────── Android App（单 Activity）────────────────────────────┐
│ ① 壳层：Kotlin / Compose（沐云杪基线）                                              │
│    MuyunTheme · MuyunColor · MuyunMotion · MuyunRadius · 16 组件                    │
│    MainActivity = 顶栏 + 抽屉 + NavHost + 嵌入宿主                                  │
│    路由：note/* · todo · knowledge/* · memory · chat · tavern · terminal ·          │
│          workspace · settings/* · device-check                                      │
│                                                                                    │
│ ② 嵌入层：FlutterEngine（texture 渲染，唯一一个实例，随 Activity 存活）              │
│    lib/qyra/  = 对话页外壳 + 深链 + 会话/附件/草稿（QyraAI 现有）                    │
│    lib/       = dsh-Go 全量 Dart（渲染 / 酒馆 / dsh_client / 特效）                  │
│                                                                                    │
│ ③ 能力层：Kotlin 原生（AiQyll + 沐云杪 移植）                                        │
│    容器（PRoot）· 终端（Termux + PTY）· 绑定目录守卫 · 余额/用量 · 悬浮球            │
│    存储精细删除 · 无线 ADB · 文件选择/分享 · 权限（Shizuku/libsu）· 本地模型         │
└────────────────────────────────────────────────────────────────────────────────────┘
       ↑ MethodChannel / EventChannel（契约见 §3.6）        ↑ Dart 包（path 依赖）
```

### 3.3 必须留在 Flutter 的资产（不可替代清单）

| 资产 | 为什么不能搬 |
|---|---|
| `gpt_markdown` 渲染管线（`app/lib/ui/chat/render/`） | 流式尾段修补、公式、表格、56 语言高亮、Mermaid；Kotlin 无等价实现 |
| `packages/dsh_tavern` | SillyTavern 兼容引擎，191 个测试文件；重写成本 ≥ 6 人月 |
| `packages/dsh_client` | DSH Web API 的 RPC/mux/事件，是「本机引擎」唯一入口 |
| `app/shaders/*` + `app/lib/ui/fx/` | 液态金属、声纹折射、扭曲波纹；Compose 侧无法复用 GLSL |
| 酒馆整页画布（WebView 岛屿 + `DshTavern` JS channel） | 卡的 HTML/CSS 要在 DOM 里跑 |

**其余全部原生 Compose**——包括输入的附件条、会话列表、设置、余额卡、终端、知识库、记忆。

### 3.4 为什么 UI 底座是 Compose 而不是 Flutter

1. 系统集成（文件选择、分享、通知、悬浮窗、无障碍、Shizuku、容器、ADB）本来就在 Kotlin，用 Compose 不必过通道。
2. 沐云杪的设计系统已经是**规范文档 + 禁止事项 + 组件库**的形态，换成 Flutter 等于把这份规范重写一遍。
3. 大列表（笔记/记忆/知识库/会话）在 Compose 的 `LazyColumn` 上比在 Flutter 长列表上更容易做「复用 + 稳定 key + 局部刷新」。
4. 真机输入法/返回键/分屏/insets 的坑，Kotlin 侧一次踩完；Flutter 页只需处理自己那一块。

### 3.5 构建链：只有一条，代价在沐云杪这边

**事实（三处独立证据，都是读文件读出来的）**

| 工程 | Flutter | AGP | Kotlin | Gradle |
|---|---|---|---|---|
| dsh-Go | **3.47.7**（`tooling/setup-toolchain.sh`） | **9.1.0** | **2.4.0** | 9.x |
| QyraAI（现状） | 3.51(master) | **9.1.0** | **2.4.0** | **9.3.1** |
| 沐云杪（现状） | — | 8.9.2 | 2.1.20 | 8.13 |

两个嵌入 Flutter 的工程**都**落在 AGP 9.1.0 + Kotlin 2.4.0；QyraAI 还留下一条实测记录：AGP 8.x 会抛
`Could not create plugin of type 'FlutterPlugin' … com/android/builder/model/BuildType`
（Flutter 的 `flutter_tools/gradle` 是按 AGP 9 编译的）。

**结论：只要嵌入 Flutter，壳就被钉在 AGP 9.1.0 + Kotlin 2.4.0 + Gradle 9.3.1；沐云杪必须升级。**

**M0 只验一件事**（半天）：`Flutter 3.47.7 + AGP 8.9.2` 是否也能构建。能 → 沐云杪可不动，省 5～8 人日（按现有证据，概率低）；不能 → 走下面的升级清单。

**升级路线（5～8 人日，本方案最大的单点风险）**

| 项 | 从 | 到 | 风险与做法 |
|---|---|---|---|
| Kotlin | 2.1.20 | 2.4.0 | 语言本身兼容；编译器插件 API 有变更，Compose 插件要同步 |
| AGP | 8.9.2 | 9.1.0 | built-in Kotlin、变体 API、`namespace` 行为变更；先只升 `:core:ui` + `:app`，跑通再铺开 |
| Gradle | 8.13 | 9.3.1 | 配置缓存与依赖解析语法变化；先在空构建上验证 |
| Hilt | 2.56.2 | 支持 Kotlin 2.4 的版本【待确认】 | **kapt 可能必须改 KSP**：12 个模块的 `build.gradle.kts` 全要动，`@HiltAndroidApp`/`@Module` 的生成代码路径也会变 |
| Compose BOM | 2026.05.00 | 与 Kotlin 2.4 的 Compose compiler 匹配的版本 | 组件视觉回归（Button/Switch/Slider 的默认值会变） |

**先做最小验证，别一次铺开**：

```bash
# 1) 只升根 + core:ui + app，其余模块暂时 exclude
# 2) 跑一次 :app:assembleDebug，确认 Hilt 能生成代码
# 3) 再逐模块打开，每开一个跑一次
```

> 判断「包是不是用新代码打的」，看 Gradle 的 `UP-TO-DATE`（输入哈希），不要猜时间戳——这是 AiQyll 用一次「包比修复早 7 分钟」的事故换来的经验。

**另有一笔小账**：QyraAI 的 `flutter/pubspec.yaml` 现在要求 Dart `^3.14.0-85.0.dev`（dev 通道）。锁 Flutter 3.47.7 时要降到 `^3.13.4`，`lib/qyra/` 里若用了 3.14 的 API 需逐个替换——预估 1 人日，已含在 M0 里。

### 3.6 通道契约（在 QyraAI 现有基础上扩）

现状（`MainActivity.kt` 第 226–300 行附近）：

| 通道 | 方向 | 现有方法 |
|---|---|---|
| `qyra/host` | Dart → 宿主 | `openPanel` / `setMode` / `getMode` / `pickFiles` / `sessions`（推送 items+activeId）/ `dragState` |
| `qyra/host` | 宿主 → Dart | `mode` / `config` / `openSession` / `newSession` / `deleteSession` / `sessions` 回执 |
| `qyra/appearance` | 宿主 → Dart | `theme {dark}` |

**需要新增（按里程碑）**：

| 通道 | 方法 | 里程碑 |
|---|---|---|
| `qyra/account` | `signIn()` / `signOut()` / `state`（流） | M2 |
| `qyra/balance` | `refresh()` / `state`（金额、构成、峰谷、今日消耗） | M2 |
| `qyra/exec` | `bind(projectPath)` / `unbind()` / `boundRoot` / `run(cmd, cwd)`（流式 stdout/stderr/exit） | M5 |
| `qyra/term` | `open(cols, rows)` / `write(bytes)` / `resize()` / `close()`（PTY 双向） | M5 |
| `qyra/tavern` | `pickCardFile()` / `saveExport(bytes, name)` / `share(bytes)` | M4 |

**铁律**：一个通道只能有一个 handler。`qyra/host` 已被对话页的五条推送占满（源码注释原话），新能力**一律另开通道**，不要往里塞。

---

## 4. 设计系统合并

### 4.1 真源与产物

```
core/ui/theme/Palette.kt ─┐
core/ui/theme/Motion.kt  ─┼─► 手工同步 ─► muyun_tokens.json ─► Flutter ThemeData / AppMotion
core/ui/theme/Theme.kt   ─┘                （放 android/app/src/main/assets/，
                                             Flutter 侧经 rootBundle 读）
```

- **Compose 是真源**（人写 Kotlin 常量）。
- `muyun_tokens.json` 是**派生物**，由一个小脚本从 Kotlin 常量导出（或手写 + 单测比对）。
- Flutter 侧只读 JSON，不写死色值。
- 双向断言：`MuyunTokenParityTest`（Kotlin）与 `test/muyun_parity_test.dart`（Flutter）各读一遍，比对品牌色、背景色、字号阶梯、四档时长。

### 4.2 色彩

**分层照搬沐云杪，推导器借用 dsh-Go。**

| 层 | 令牌 | 亮 | 暗 |
|---|---|---|---|
| 品牌 | `brand` | `#2F6BEA` | `#6D9BFF` |
| 品牌 | `brandPressed` | `#2557C4` | `#5786E8` |
| 品牌 | `brandSoft` | `#EDF3FE` | `#1A2436` |
| 中性 | `neutralBg` | `#F7F5F0` | `#121211` |
| 中性 | `neutralSurface` | `#FFFFFF` | `#1C1C1A` |
| 中性 | `neutralText` | `#1B1B19`（15.7:1） | `#EDEBE6` |
| 中性 | `neutralTextSecondary` | `#565450`（6.8:1） | `#B4B1AA` |
| 中性 | `neutralDisabled` | `#A7A49C` | `#6B6862` |
| 语义 | 成功 / 危险 / 信息 | `#1F9D62` / `#D93B36` / `#0E8FD8` | 同色相提亮 |

**模块色（只做标识，不做导航选中）**

| 模块 | 亮 | 暗 | 用在哪 |
|---|---|---|---|
| 常规 NOTES | `#2F6BEA` | `#6D9BFF` | 与品牌同色 |
| AI 对话 CHAT | `#2F6BEA` | `#6D9BFF` | 与品牌同色 |
| 知识库 | `#0E9F8E` | `#3FD3BE` | 抽屉图标底、知识库徽章 |
| 记忆 | `#C77700` | `#F0A63A` | 记忆类型徽章 |
| 任务 | `#1F9D62` | `#3DDC77` | 待办勾选 |
| 设置 | `#4B5A6B` | `#97A9BC` | 设置类图标底 |

**借用 dsh-Go 的两件东西**（只借算法，不借色值）：

1. **OKLCH 推导**：`AppAccent.derive(seed = #2F6BEA)` 生成浅/深两套色阶 + 中性色染色，供 **Flutter 页**使用；然后 `copyWith` 覆盖 `background/surface/onSurface` 为沐云杪的固定值，保证首屏不跳色。
2. **对比度守卫**：强调对底面 ≥3:1、强调上的文字 ≥4.5:1，超出 sRGB 时只降彩度。沐云杪已有 AA 口径，二者合并为一条断言。

**主题包**：dsh-Go 的六套 OKLCH 预设（雾蓝/黛青/暮紫/松石/琥珀/石墨）**作为「外观 → 主题」的可选项**保留，但**默认是沐云杪的品牌蓝**。沐云杪原有的 16 套渐变壁纸继续保留，两者不冲突（壁纸是底，主题是前景强调色）。

### 4.3 字体与字号

| 令牌 | 值 | 用途 |
|---|---|---|
| `xs` | 11sp | 角标、时间 |
| `sm` | 12sp | 副标题、说明 |
| `base` | 14sp | 正文 |
| `md` | 15sp | 输入框、列表主文 |
| `lg` | 17sp / SemiBold | 页面小标题 |
| `xl` | 20sp / Bold | 页面标题 |
| `xxl` | 32sp / Bold | 空状态大标题 |

数字一律 `tabular`（等宽数字），避免余额/耗时跳动。Flutter 页的 `TextTheme` 由 JSON 生成，**不再用上游的 textTheme 档位**（这是 2.7 之前两页字号不一致的根因）。

### 4.4 间距 / 圆角 / 投影

| 项 | 令牌 |
|---|---|
| 间距 | 4 / 8 / 12 / 16 / 20 / 24 / 32（4 的倍数，禁止魔法数） |
| 圆角 | `sm 10` / `md 12` / `tab 12` / `card 16` / `lg 20` / `pill 22` |
| 投影 | `flat 0` / `card 1` / `raised 3` / `overlay 10`（**禁止 >4dp 的实心黑影**） |
| 触控 | 所有热区 ≥ 40×40dp（主按钮 52、输入行 48、图标键 48） |

### 4.5 动效：数值用沐云杪，编排用 dsh-Go

这是本次合并最重要的一条分工。两家都有一套时长表，**不要混用**：

| 档 | 沐云杪（采用） | dsh-Go（参考） | 用途 |
|---|---|---|---|
| 瞬时 | **90ms** | 90ms | 按压反馈、选中微调 |
| 快速 | **140ms** | 160ms | 颜色/透明度、图标旋转 |
| 标准 | **200ms** | 240ms | 状态切换、展开收起 |
| 慢速 | **280ms** | — | 页面进入、弹窗 |
| 页面 | **300ms** | 340ms（强调） | 转场 |
| 退场 | **90ms（子页）** | — | 必须比入场快（沐云杪 M-036 的教训：底色半透明时同步淡出会叠影） |

曲线：

| 名称 | 值 | 用途 |
|---|---|---|
| `StandardEnter` | `cubic-bezier(0.16, 1, 0.3, 1)` | 进入 |
| `StandardExit` | `cubic-bezier(0.4, 0, 1, 1)` | 退出 |
| `Symmetric` | `cubic-bezier(0.4, 0, 0.2, 1)` | 颜色、无方向过渡 |
| `PressEasing` | `cubic-bezier(0.2, 0, 0, 1)` | 按压下沉 |
| `snappy` 弹簧 | damping 0.82 / stiffness 620 | 跟手元素 |
| `gentle` 弹簧 | damping 0.78 / stiffness 380 | 弹窗、卡片展开 |

**降级**：`ValueAnimator.areAnimatorsEnabled()` 为 false 时全部 0ms（沐云杪已实现）；Flutter 侧用 `MediaQuery.disableAnimations` 对齐。

### 4.6 动效落地清单（22 条）

「落点」标明该效果在新工程里由谁实现：**C** = Compose 重写（照 dsh-Go 的语义，不照抄代码）、**F** = 直接复用 dsh-Go 的 Flutter 实现。

| # | 效果 | dsh-Go 出处 | 新落点 | 验收 |
|---|---|---|---|---|
| 1 | 按压缩 0.97 + 底色压深 | `AppMotion` + `Pressable` | C（沐云杪 `muyunPress` 已有） | 100ms 到位、松手弹簧、不改布局尺寸 |
| 2 | 按压光晕（`AppInkGlow`） | `ui/common` | C | 只在按下时出现，不常驻 |
| 3 | 分段滑块「粘滴」 | `segmented_pill` | C（沐云杪 `MuyunSegmented` 的液态指示器 + 弹簧） | 位移弹簧 ≈200ms，颜色同步过渡 |
| 4 | 页面转场（右入左出） | 路由 | C（沐云杪 NavHost 过渡） | 入 300 / 出 90，无叠影 |
| 5 | 卡片展开成页面（`CardOrigin`） | `FeatureCard` / `OverviewCard` | C | 从卡的位置放大，返回回到原卡 |
| 6 | 新消息从输入框升起（`StreamFadeIn.rise`） | `chat/` | F | 首条从底部升起 8dp + 淡入 |
| 7 | 流式匀速出字 + 停顿时呼吸点 | `MarkdownBody.reveal` | F | 无逐字弹跳、无光标 |
| 8 | 列表跟随「滑过去」而非跳（`_startGlide`） | `_ChatListState` | F | 上翻/按住立即交还 |
| 9 | 思考光球（`ThinkingOrb`） | `fx/` | F（对话内）+ C（工具行） | 一个区域只放一种特效 |
| 10 | 工具运行细圆弧 → 对勾（`QuietArc` / `DrawnCheck`） | `tool_row` | C | 成功画一笔对勾再归于安静 |
| 11 | 数字滚动（`RollingCount`） | `common` | C（余额、用量、耗时） | 变化才滚，首帧不滚 |
| 12 | 发送键飞出 | `composer` | F | 仅发送瞬间，不阻塞输入 |
| 13 | 列表弹性入场 + 错开 ≤30ms | `FadeSlideIn` | C（沐云杪 `staggeredEnter` 50ms，改 30ms） | 只在首次出现播一次 |
| 14 | 主题从手指处揭开（`ThemeRevealHost`） | 主题 | C（壳层交叉淡变；Flutter 页收到 `appearance` 后自行淡入） | 系统关动画时直接切 |
| 15 | 长按抬起（`HoldLift`） | `common` | C | 抬起 2dp + 阴影，不缩尺寸 |
| 16 | 液态金属（欢迎页 / 版本徽章） | shader | F（若欢迎页用 Flutter）或 C（用渐变近似） | **一页只放一处** |
| 17 | 语音光环 / 辉光（`VoiceRing` / `VoiceBeam`） | `speech/` | F | 只在通话/听写页 |
| 18 | 扭曲波纹切模式 | `mode_switch` | F | 切到酒馆/伙伴时一道波纹推上来 |
| 19 | 边缘色带（手机操控） | `EdgeBeam.kt`（原生 AGSL） | C | 截图与注入手势时隐藏 |
| 20 | 抽屉视差（只平移） | `drawer` | C | 不缩放，不改透明度曲线 |
| 21 | 灵动档回弹（位移/缩放） | `AppMotion.fluid` | C（开关默认开、低端机关） | 两档树结构一致、切换不丢状态 |
| 22 | 骨架 / 安静小环 / 空状态 | `polish-guide` §1 | C（沐云杪已有空态，补骨架） | 空/载/错三态都有设计 |

**禁止**（两家规范的交集）：弹跳/回弹曲线（标准档）、循环装饰动画、视差缩放、大面积闪光、动画中改尺寸属性。

### 4.7 材质与玻璃

dsh-Go 的 `GlassSurface` 有三档（真模糊 / 半透明 / 磨砂纸降级）；沐云杪是「1px 描边 + ≤1dp 投影 + 不透明卡」。合并口径：

| 场景 | 材质 | 理由 |
|---|---|---|
| 顶栏、抽屉、设置页 | **不透明**（沐云杪） | 滚动内容多，玻璃会糊 |
| 输入坞 | **半透明 + 真模糊（API 31+）**，低版本磨砂 | 唯一常驻浮层，值得花钱 |
| 覆盖页头部 | 细线 + 半透明 | 与输入坞同族 |
| 弹窗 | 不透明 Surface + 10dp 柔和投影 | 2.5 的教训：玻璃弹窗在小屏上读不清 |
| 终端框 | **写死深色**，不跟主题 | QyraAI 2.7 的 1.1:1 事故 |

**放弃玻璃的 5 处**（性能）：长列表行、消息气泡、代码块、终端、设置分组。这几处一旦上 `BackdropFilter`，滚动必掉帧。

### 4.8 双轨对齐（治「两套视觉语言」）

问题：QyraAI 现在是「壳：紫青玻璃」+「Flutter 页：上游雾蓝」，切换模式还会换色，观感像两个 App。

处置：

1. 品牌色统一为 `#2F6BEA`，`QyraBrand.seed` 从 `#6D5BFF` 改成它（或直接删掉 `QyraBrand`，改读 `muyun_tokens.json`）。
2. Flutter 页的 `ThemeData` 由 tokens 生成；**不允许**再出现硬编码 `Color(0xFF...)`（加 lint/评审红线）。
3. 双模式（DeepSeek / AiQyll）的差异**只保留在「文案 + 预设 + 状态点」三处**，不再换主色——这是 2.1 的老规矩，被 2.5 的「模式色」破了，本次收回。
4. 断言：`test/muyun_parity_test.dart` 读 JSON，比对 `primary == 0xFF2F6BEA`、`scaffoldBackground == 0xFFF7F5F0`、四档时长。

---

## 5. 功能搬运总表

> 「搬法」列：**直搬** = 原样复制 + 改包名/依赖；**适配** = 逻辑保留、接口改写；**重写** = 只在没有可搬代码时使用（本文尽量不用）。
> 人日是**估算**，不含真机回归。

### 5.1 A 组 · 账号与模型

| # | 功能 | 来源 | 落点 | 搬法 | 人日 | 风险 |
|---|---|---|---|---|---|---|
| A1 | API Key 多服务商（增删改、测试连接、模型拉取） | 沐云杪 `feature/settings/Api*` + `CloudConfig` | 壳 · 设置 › 模型 | 直搬 | 2 | 低 |
| A2 | 余额查询（`/user/balance`、剥 `/v1`、30s 节流、错误分类） | 沐云杪 `BalanceRepository` | 壳 · 设置 + 输入框上方/侧边栏 | 直搬 | 1 | 低（已有成品） |
| A3 | 余额明细卡（充值/赠送双行、状态、币种、峰谷时段、今日消耗、位置切换） | AiQyll `ProviderBalanceRunner` + `ProviderBalanceBar` | 同上 | 适配（去掉容器脚本分支，保留内置接口） | 3 | 中：Adaptive Card 渲染层要一起搬 |
| A4 | 模型目录 / 思考深度 / 新对话默认 | dsh-Go `02-models` + 模型面板 | 壳 · 模型选择面板 | 适配（渠道存本地） | 4 | 中：dsh-Go 的渠道存在**引擎**里，本地化要重做存储 |
| A5 | 本地模型（MNN / LiteRT / GGUF 导入 / 运行监控） | 沐云杪 `core:models` + `core:ai:engine` | 壳 · 设置 › 本地模型 | 直搬 | 2 | 中：仅 arm64；模型文件大 |
| A6 | **DeepSeek 账号登录（PKCE OAuth）** | dsh-Go `account_state.dart` + 引擎 | 壳 · 账号页 | **适配（见 §6.1）** | 8 | **高** |
| A7 | 语音识别/朗读（DeepSeek 声音 / 系统 / 本地模型） | dsh-Go `speech/` + 沐云杪 语音 | 可选 | 适配 | 5 | 中：`sherpa_onnx` 4 ABI，包体 +80MB |

### 5.2 B 组 · 对话与渲染

| # | 功能 | 来源 | 落点 | 搬法 | 人日 | 风险 |
|---|---|---|---|---|---|---|
| B1 | SSE 流式对话（退避重试、超时、错误归一） | 沐云杪 `CloudApiClient`（比 QyraAI 的 `qyra_deepseek` 完善） | Flutter 页引擎层 | 适配：把 Kotlin 的 SSE 换成 Dart 等价实现，保留**双段超时 + 退避**参数 | 3 | 中：协议细节要对齐 |
| B2 | Markdown 渲染（公式/表格/代码/提示块/Mermaid/流式修补） | dsh-Go `ui/chat/render/` | Flutter 页 | 直搬 | 0 | 低（原样） |
| B3 | 消息操作（复制/编辑/重新生成/朗读/分叉） | dsh-Go `chat/` | Flutter 页 | 直搬 | 1 | 低 |
| B4 | 会话持久化（列表/切换/删除/标题取首句） | QyraAI `qyra_session_store` + `QyraSessionItem` | 壳 · Room | **适配到 Room**（见 §6.5） | 5 | 中：数据迁移 |
| B5 | 附件（相册/拍照/文件、9 个 ×20 MB、预览、拖入） | QyraAI `input/` + `widgets/` | Flutter 页 + 壳通道 | 直搬 | 2 | 低 |
| B6 | 草稿持久化与冷启动恢复 | QyraAI `qyra_draft_store` | 壳 | 直搬 | 0 | 低 |
| B7 | 分享卡 / 对话回放链接 | dsh-Go `share/` + `services/share-worker` | 可选（第二版） | 适配 | 6 | 中：需要服务端 |

### 5.3 C 组 · 酒馆（最大的一块）

| # | 功能 | 来源 | 落点 | 搬法 | 人日 | 风险 |
|---|---|---|---|---|---|---|
| C1 | 酒馆引擎（角色卡/世界书/预设/正则/人设/快速回复/分支/状态/导演/群聊） | `packages/dsh_tavern` | Flutter 整页 | 直搬（加 path 依赖） | 2 | 中：依赖补齐见 §5.7 |
| C2 | 酒馆 UI（书架/对话/资源库/我的；三种排版；三级渲染） | dsh-Go `ui/tavern/` | Flutter 整页 | 直搬 | 3 | 中：路由与壳的返回键要打通 |
| C3 | 角色卡导入（PNG/JSON/CHARX + 链接 + ST 聊天记录） | dsh-Go tavern import | Flutter + 壳文件选择 | 适配：文件选择走壳通道（SAF） | 3 | 中：MIME/大文件 |
| C4 | 从 DeepSeek 接回对话（导出的 ZIP → 角色） | dsh-Go `tavernImportFromDeepSeek` | Flutter | 直搬 | 1 | 低 |
| C5 | 三种排版 + ST 主题导入 + 卡主题 | dsh-Go `roleplay-ui` §4/§10 | Flutter | 直搬 | 2 | 中：WebView 画布性能 |
| C6 | 导出（EPUB / TXT / 长图）与备份 | dsh-Go + Qyaill backup | Flutter + 壳存储 | 适配 | 3 | 中：SAF 写公共目录 |
| C7 | Live2D 形象 | dsh-Go `companion` | 可选（第二版） | 直搬 | 5 | 高：模型单独下载、素材授权 |

### 5.4 D 组 · 执行链路

| # | 功能 | 来源 | 落点 | 搬法 | 人日 | 风险 |
|---|---|---|---|---|---|---|
| D1 | **绑定目录**（路径改写、越界写拒、跨目录读留痕、规则只读绑定目录） | AiQyll `ReadOnlyProjectBinder` + `ProjectBindGuard` | 壳 · 会话长按 | 适配（见 §6.3） | 5 | 中：双栈校验 |
| D2 | 真终端（PTY、VT 解析、256 色、选中复制） | AiQyll `terminal-emulator` / `terminal-view` | 壳 · 终端页 | 直搬 | 4 | 中：JitPack 依赖、Hilt 版本 |
| D3 | 本机容器（PRoot Alpine、包管理、工作区挂载） | AiQyll `LinuxContainerEngine` | 壳 · 容器服务 | 适配：**targetSdk 降到 28**（rootfs 内 exec，见 §6.6） | 12 | **高** |
| D4 | 容器运行时（Ubuntu + Node + DSH + bridge） | dsh-Go `runtime/` | 壳 · 可选下载 | 适配：做成「按需安装包」 | 10 | **高**：1 GB、首启 |
| D5 | 远程主机（SSH / 隧道 / 主机切换） | dsh-Go `dsh_remote` + `dartssh2`；AiQyll `RemoteSshEngine` | Flutter（Dart 侧） | 直搬 Dart 侧；Kotlin 只留文件 | 8 | 中 |
| D6 | 无线 ADB 配对（`libadb.so`、mDNS、保活） | AiQyll `AdbWirelessManager` | 壳 · 设置 › 权限 | 直搬 | 4 | 中 |
| D7 | 手机操控（无障碍读屏/点击、Shizuku、三档确认） | dsh-Go `phone/` | 壳 | 适配 | 10 | **高**：合规与误操作 |
| D8 | 工具/技能注册与权限（`ToolRegistry`、MCP） | AiQyll | 壳 + Dart | 适配 | 8 | 中 |

### 5.5 E 组 · 运维与工具

| # | 功能 | 来源 | 落点 | 搬法 | 人日 | 风险 |
|---|---|---|---|---|---|---|
| E1 | 悬浮球 / 气泡（两窗口、`placeBubble`、不吸附、跳会话） | AiQyll `overlay` | 壳 | 直搬 + 换肤 | 4 | 中：ROM 差异 |
| E2 | 存储精细删除（三档后果、逐层下钻） | AiQyll `StorageDeletionRules` | 壳 · 设置 › 存储 | 直搬 | 3 | 低 |
| E3 | 备份 / 恢复 / 迁移（含备份快照字段成对维护） | AiQyll + 沐云杪 `StorageMigrator` | 壳 · 设置 › 数据 | 直搬 | 4 | 中：字段漏项 |
| E4 | 局域网迁移（NSD + TCP + 断点续传） | 沐云杪 `core:lan` | 壳 · 设置 › 迁移 | 直搬 | 1 | 低（已有成品） |
| E5 | 用量统计 / Token 统计 / 今日消耗 | 沐云杪 `AiUsageStore` + AiQyll | 壳 · 设置 › 用量 | 适配（两口径分开标注） | 3 | 低 |
| E6 | 防烧屏 / 屏幕常亮 / 睡眠模式 | AiQyll | 壳 · 设置 › 显示 | 直搬 | 2 | 低 |
| E7 | 开发直显（WebView 预览 + 点选 + 涂画） | AiQyll `feature/livedev` | 壳 · 抽屉 | 直搬 | 6 | 中：WebView 内存 |
| E8 | 崩溃日志 + 设备自检 + 权限引导 | 沐云杪 | 壳 · 设置 | 直搬 | 1 | 低 |

### 5.6 F 组 · 沐云杪原生（不搬，直接留）

| 功能 | 处置 |
|---|---|
| 笔记 / 待办 / 回收站 | 保留，路由不动 |
| 知识库（文件夹 → 详情 → 投喂 → 分块） | 保留；对话侧加「引用知识库」入口 |
| 记忆（事实/偏好/待办、统计、搜索、时间线） | 保留；对话侧自动抽取走 `MemoryExtractor` |
| 壁纸（16 套 + 上传裁切）、深浅主题 | 保留，作为「外观」页 |
| 16 个 UI 组件 | 保留，作为全工程唯一组件源 |
| 设备自检 / 权限 / 局域网迁移 | 保留 |

### 5.7 依赖增量（酒馆与特效的真实成本）

QyraAI 现在的 `flutter/pubspec.yaml` 只声明 6 个依赖。接酒馆时**必须**补：

| 依赖 | 为什么要 | 体积影响 |
|---|---|---|
| `flutter_riverpod ^3.4.3` | dsh-Go 全量状态层用它 | 小 |
| `gpt_markdown ^1.4.0` + `val_latex_flutter` + `re_highlight` | 渲染管线 | 小 |
| `webview_flutter ^4.14.1`（+ `_android`） | 酒馆岛屿/整页画布、Mermaid | 中 |
| `sqlite3` + `flutter_secure_storage` | 酒馆/会话存储 | 中 |
| `file_picker ^13.1.0` + `share_plus` + `archive` | 卡导入/导出/分享 | 中 |
| `xterm ^4.0.0` | dsh-Go 自带的终端页（若不用 AiQyll 的 Termux） | 小 |
| `sherpa_onnx 1.13.4`（4 ABI） | 语音识别 | **+80～100 MB** ← 建议只留 arm64，或做独立 flavor |
| `flutter_webrtc ^1.6.3` | DSH Remote P2P | **+30 MB** ← 第二版 |
| `mobile_scanner` | 远程配对扫码 | 小，第二版 |

**结论**：**基础包（对话 + 酒馆）预计 +30～40 MB**；语音与 WebRTC 必须做成可选模块/flavor，否则包体直接翻倍。

---

## 6. 十个关键功能的适配细则

### 6.1 DeepSeek 账号登录（最需要拍板的一项）

**dsh-Go 的真实机制**（`app/lib/state/account_state.dart` 头注释）：

```
signIn() → 引擎在跑?
  → account/startSignIn(callbackOrigin = http://127.0.0.1:<port>)
  → account/watch: initializing → waiting-browser(authorizeUrl) → 开 Custom Tab
  → 用户在 platform.deepseek.com 授权 → 302 到 127.0.0.1:<port>/oauth/callback
  → exchanging → committing → succeeded + credential-stored → profile / 默认模型
```

关键约束（原文三条）：
1. **PKCE、state、code exchange、凭据存储全在引擎侧**，Dart 只做 UI；
2. **只有本机引擎合格**——远程主机的 loopback 手机浏览器到不了；
3. 登录后 `deepseek-account` 路由可用，**不需要 API Key**。

**三条可选路径**

| 路径 | 做法 | 前置 | 人日 | 判决 |
|---|---|---|---|---|
| **P1 先不做，只上 API Key** | 沐云杪已有 `CloudConfig` + 余额；账号登录留占位 | 无 | 0.5（占位） | ✅ 第一版采用 |
| **P2 移植本机引擎，复用引擎 OAuth** | 把 dsh-Go 的 PRoot 运行时与 `account/*` RPC 搬进来，Dart 侧 UI 直搬 | D4 运行时（10 人日） | 8（含 D4 的一部分） | 第二版，与容器一起做 |
| **P3 原生复刻 OAuth** | Kotlin 侧自己实现 PKCE + 浏览器 + 回环回调 | 需要 dsh-Go 引擎用的**同一个 OAuth client id**，且 DeepSeek 是否允许第三方客户端【待确认】 | 5 | ⚠️ 不建议：客户端凭据与授权政策都不在公开文档里，做出来也可能被随时封 |

**结论**：第一版**只做 API Key**（A1/A2 已够用），账号登录等 P2（容器）落地。UI 上保留入口，点击提示「需要安装本机环境」——与 dsh-Go 的原话一致，不假装能用。

### 6.2 酒馆：怎么塞进新工程

**三个前置**

1. `flutter/pubspec.yaml` 加 path 依赖：

```yaml
dependencies:
  dsh_tavern:
    path: ../packages/dsh_tavern
  dsh_client:
    path: ../packages/dsh_client
```

2. 补 §5.7 的传递依赖（**不要一次全加**，按「能编译出酒馆首页」的最小集逐步加，每加一组跑一次 `flutter build apk --debug`）。
3. 壳侧留三个通道：`qyra/tavern.pickCardFile`、`saveExport`、`share`。

**承载方式**：酒馆是**整页 Flutter**，从壳的抽屉「酒馆」进入。返回键走宿主 `BackHandler` → 发 `qyra/host.back` 给 Flutter；Flutter 内部再决定是退到书架还是退回壳。

**不要做的事**：不要把酒馆拆成「原生壳 + 若干 Flutter 片段」。它的舞台、消息、抽屉、分支树是一套状态机，拆开必炸。

**已知坑（dsh-Go 自己记录的）**：
- 所有 WebView 共用一个渲染进程，重前端卡会把它撑崩 → 必须接 `web_view_guard`，崩了重载并提示「画面重新加载了」。
- 两千条对话打开 < 0.5 s、滑动 60 帧是**目标**，不是现状；真机要量。
- 卡片里的 HTML/脚本默认会跑 → 安全开关「网页里不运行卡的脚本 / 网页不联网」默认关闭，建议新工程**默认打开**（更安全，代价是部分卡效果缺失）。

### 6.3 绑定目录：从 AiQyll 搬到新宿主

AiQyll 的语义（`ReadOnlyProjectBinder` 原文）：**只记录 sessionId → 规范化绝对路径，不创建/不切换工作区、不写被绑定目录**。但后来的迭代把它扩展成**可写**（`AgentTool` 把 `path/file/dir/source/target/root/cwd/workdir/destination` 参数改写成 `~/workspace/<绑定名>/...`；写越界返回 `PROJECT_BIND_WRITE_OUT_OF_BOUND`；跨目录读放行并记 `ProjectBindGuard cross-dir-read`）。

**新工程要继承的 5 条**：

1. 绑定关系存**壳**（Room/DataStore），键是会话 id，值是 canonical 绝对路径。
2. 校验三档（AiQyll `ReadOnlyBindValidator`）：有项目标记或五类目录 ≥3 → 过；共享存储/挂载源 → 过；其余 → `NeedsConfirm`，用户确认一次再绑。
3. 工具执行前**改写入根**，不是「拒绝」。拒绝只发生在越界写。
4. 跨目录读**放行但留痕**（日志 + 回复里说明原因）。
5. 系统提示词只从绑定目录读规则；缺失时用内置默认并**明确告知**，不回退别的目录。

**双栈问题**：工具层在 Dart（`dsh_client`），守卫在 Kotlin。**不要两边各写一套规则**——真源放 Kotlin，Dart 通过 `qyra/exec.boundRoot` 取「当前根 + 允许写的前缀」，在 Dart 侧做**二次校验**（双保险，但规则只有一份）。

### 6.4 余额与用量：两个口径，不要混

| 口径 | 来源 | 含义 | 显示位置 |
|---|---|---|---|
| **账户余额** | `GET {base}/user/balance` | 服务商侧真实余额（充值 + 赠送） | 输入框上方余额栏 / 侧边栏「设置」上方（可切换） |
| **今日消耗** | 本地 `AiUsageStore` 累计 | 本机估算，按 token × 单价 | 余额卡展开时右侧「今日已用 ≈¥x.xx」 |
| **上下文占用** | 当前会话 token | 够不够下一轮 | 输入框状态胶囊 |

**必须写清的三件事**（否则用户一定会问「为什么余额和消耗对不上」）：
1. 余额是**账户级**，不是本机消耗的反映；
2. 今日消耗是**估算**，缓存命中/失败重试会偏差；
3. 峰谷时段只影响**计费**，不影响余额数值。

**峰谷**：Asia/Shanghai `00:30–08:30` 谷时半价，其余峰时原价（AiQyll 原文）。这是 DeepSeek 的公开定价规则，但**政策可能变**，文案里加「以官网为准」【待确认：当前是否仍为该时段】。

### 6.5 会话：从 SharedPreferences 升到 Room

QyraAI 现状：`qyra_sessions_v1` 一个 JSON 包，30 会话 × 每会话末 200 条，600ms 防抖写。

**问题**：全量读写、无查询、无迁移、附件不随会话保存。

**处置**：用沐云杪的 `core:db`（Room 2.7.2 + 文件式迁移）建两张表：

```
session(id, title, mode, project_id, created_at, updated_at, pinned, archived)
message(id, session_id, role, content, thinking, attachments_json, created_at, seq)
```

- 标题取首句前 20 个 **runes**（QyraAI 2.6 的坑：`String.length` 会劈开 emoji）。
- 迁移：启动时读一次 `SharedPreferences`，导入 Room，成功后写 `qyra_sessions_migrated=1`，**不删旧键**（回滚副本）。
- 附件随会话：文件复制进 `filesDir/sessions/<id>/`，数据库只存相对名。
- **绝不静默删数据**（AiQyll 2.13 的血债）：删除必须带 `reason` 并落日志。

### 6.6 执行链路：容器与终端

**两件事必须分开**：

| | 终端 | 容器 |
|---|---|---|
| 是什么 | 一个 shell 会话（PTY） | 一个 Linux rootfs（Alpine/Ubuntu） |
| 谁的最强 | AiQyll 的 Termux 组件（真 PTY） | AiQyll 的 PRoot（Alpine）+ dsh-Go 的运行时（Ubuntu+Node+DSH） |
| 新工程方案 | 直搬 `terminal-emulator` / `terminal-view` | PRoot 引擎用 AiQyll 的，rootfs 用 dsh-Go 的（可选下载） |

**targetSdk 是分水岭（这条读了三份 build 文件才确认）**

| 工程 | targetSdk | 依据 |
|---|---|---|
| dsh-Go | **28** | `app/android/app/build.gradle.kts` 原文：「Target 28 like Termux, so the API 29+ exec restriction on app-private files does not apply to binaries inside the rootfs」 |
| AiQyll | **28** | `CLAUDE.md`：「PRoot 需在 App 可写目录执行二进制，Android 10+ 的 W^X / SELinux 禁止该行为，别升」 |
| 沐云杪 | **36** | 没有容器，不需要 exec 私有目录 |

所以：

- **proot 本体**可以打成 `lib*.so` 放 `nativeLibraryDir`（dsh-Go 正是这么做的：`useLegacyPackaging = true` + `keepDebugSymbols` 白名单），但这只解决「启动 proot」。
- **rootfs 里的 shell / node / python** 仍要从 App 私有目录 exec，Android 10+ 的限制照拦——这才是两个上游都锁 28 的真正原因。
- **结论：要容器就得 targetSdk 28。** 这不是 AiQyll 的历史包袱，是 Termux 路线的系统约束；沐云杪的 36 与「容器」互斥，两者只能选一个（见 Q7）。

**取舍**：

| 路线 | 做法 | 代价 |
|---|---|---|
| **单包 28（推荐）** | 全工程 targetSdk 28，容器可用，侧载分发 | 拿不到 29+ 的部分新行为；dsh-Go 自己就写着「not a Play build」 |
| 双包 | 主包 36（只做 API Key + 远程），容器另出 `applicationIdSuffix ".full"` 的 28 包 | 两套 QA、两份签名、用户要装两个 App |

**运行时体积**：dsh-Go 首启要 ~1 GB。新工程改为：
1. 默认**不装**（API Key 直连就能聊天）；
2. 「安装本机环境」是一个显式下载（断点续传 + SHA-256 校验 + 可暂停）；
3. 装完才解锁「本机执行 / 账号登录 / 手机操控」。

### 6.7 悬浮球

照搬 AiQyll 的 `placeBubble()` 纯函数与「两窗口一套状态」架构，**不要**为了「一体化」把球和气泡塞进一个窗口（V1.79 已证伪：球会随气泡高度位移）。

换肤：球用沐云杪的 `brand` 渐变，气泡用 `neutralSurface` + `card` 圆角 + 1dp 描边；**去掉** AiQyll 的发光描边（2.21 已删 `glowBorder`，新工程不要加回）。

### 6.8 壁纸 × 玻璃 × 动效：性能预算

三者叠加是最容易掉帧的组合。预算（中档机，60 fps）：

| 项 | 预算 |
|---|---|
| 壁纸 | 全局一层，静态位图/渐变，**不参与滚动重绘**（放在 `Box` 最底层，不改 alpha） |
| 玻璃 | 常驻最多 **1 处**（输入坞）；覆盖页只在打开瞬间采样一帧快照，滚动时用纯色 |
| 长列表 | `LazyColumn` + 稳定 key + `animateItem()`；**不上** `BackdropFilter` |
| 动效 | 只动 `graphicsLayer` 的 `translation/scale/alpha`；动画中不改 `padding/size` |
| 灵动档 | 默认开；`FrameClock` 防跳帧；低端机/发热按 `Build.VERSION` + 内存自动关 |

**验收**：`adb shell dumpsys gfxinfo <pkg> framestats`，对话页滚动 90 分位 < 16 ms；主题切换整屏重绘 < 2 帧卡顿。

### 6.9 本地模型与云端共存：路由

沐云杪的 `EngineRouter` 已有「本地/云端」切换。新工程把它扩成三档：

| 档 | 引擎 | 何时用 |
|---|---|---|
| 本地 | MNN / LiteRT | 离线、隐私、短问答 |
| 云端直连 | DeepSeek API（Key） | 默认 |
| 容器 | 本机 DSH 引擎 | 需要工具/执行/账号登录 |

**不要**让三档的「消息渲染」走不同管线——统一进 Flutter 页的 Markdown 渲染，只换数据源。

### 6.10 笔记/知识/记忆的入口：不抢对话主位

沐云杪是「笔记 = 主位，AI = 次位」；新工程反过来。处置：

- 顶栏分段从「常规 / AI」改成「对话 / 酒馆」（两个 AI 主位）；
- 笔记 / 待办 / 知识库 / 记忆 **全部进抽屉**，各自保留原路由；
- 对话页的输入框上方加一个「引用」胶囊，可选「知识库片段 / 记忆 / 当前笔记」，把沐云杪的 RAG 接进对话，而不是让用户跳页。

---

## 7. 缺点清除表

### 7.1 沐云杪AI

| # | 缺点 | 证据 | 处置 | 验收 |
|---|---|---|---|---|
| 1 | `d开发文档/` 为空，五件文档缺失 | 目录实测为空 | 迁入后立即补 `开发日志/功能日志/UI设计规范/开发过程恢复/使用教程` | 五件齐、恢复文档有已读标记 |
| 2 | 根 `AGENTS.md` 版本过期（0.4.0/0.6.2 vs 实际 0.9.13） | 文件 vs `build.gradle.kts` | 更正为 0.9.13，并加「版本以 build.gradle.kts 为准」 | 版本三处一致 |
| 3 | 仅 arm64，模拟器跑不了 | `abiFilters += "arm64-v8a"` | 补 x86_64（MNN/LiteRT 需对应 `.so`），或明确「仅真机」 | 模拟器可启动（或文档明示） |
| 4 | AGP 8.9.2 / Kotlin 2.1.20 与嵌入 Flutter 要求的 AGP 9.1 / Kotlin 2.4 不同代 | `libs.versions.toml` vs dsh-Go 的 `app/android/settings.gradle.kts` | **必须升级**（§3.5）：先 `:core:ui` + `:app` 最小验证，再逐模块打开 | 全模块 `assembleDebug` 通过 |
| 5 | kapt（非 KSP），且 Kotlin 2.4 下 Hilt 可能要换注解处理器 | `alias(libs.plugins.kapt)` | 升级时同步评估 kapt→KSP；Hilt 版本【待确认】 | 生成代码路径正确、构建时间有记录 |
| 6 | 无酒馆/无远程/无分享卡 | 能力矩阵 | 由 dsh-Go 补（C/D 组） | 功能可用 |
| 7 | targetSdk 36 与「容器」互斥 | 两个上游都锁 28（§6.6） | 合并时必须二选一（Q7）；不能既留 36 又承诺容器 | 选定后写进构建文档 |
| 8 | 正式版/测试版版本收敛问题（AGENTS 待办：测试版积压 9 包） | 根 AGENTS.md | 新工程从 3.0.0 起，产物只留 1 测试 + 5 正式 | 产物目录合规 |

### 7.2 dsh-Go

| # | 缺点 | 证据 | 处置 | 验收 |
|---|---|---|---|---|
| 1 | **品牌素材不授权**（Deepy/鲸娘不在 AGPL 内） | README「名称与素材另有限制」+ `ASSETS.md` | **全部替换**：新吉祥物自绘（或不用），图标用沐云杪的「云笺星」 | 包内无 `assets/pets/deepy*`、`whale-girl*` |
| 2 | 首启 ~1 GB 运行时 | README「预留约 1 GB」 | 改为可选下载（§6.6） | 默认安装 < 120 MB |
| 3 | Flutter 版本漂移（QyraAI 用本机 3.51(master)，dsh-Go 工具链锁 3.47.7） | 两处版本记录不一致 | 锁 **3.47.7 stable**，与 AGP 9.1 / Kotlin 2.4 成套（§3.5） | 三台机器构建结果一致 |
| 4 | 手机操控风险 | README 风险提示 | 默认关 + 三档确认 + 不可逆操作二次确认 | 默认状态下不申请无障碍 |
| 5 | WebView 画布撑崩渲染进程 | `roleplay-ui` §3 | 接 `web_view_guard`，崩溃重载 + 提示 | 崩溃可恢复 |
| 6 | 大量英文文档/内部术语 | `docs/` 多为英文 + 术语表 | 用户可见文案走沐云杪的文案规范（短、确定、无内部术语） | 走查 20 条文案 |
| 7 | 包体（含 4 ABI 语音、WebRTC） | `pubspec.yaml` | 只留 arm64；语音/WebRTC 做 flavor | 基础包 < 110 MB |

### 7.3 AiQyll

| # | 缺点 | 证据 | 处置 | 验收 |
|---|---|---|---|---|
| 1 | targetSdk 28（与 dsh-Go 相同，**不是缺点而是系统约束**） | `CLAUDE.md` + dsh-Go 的 build 注释 | 沿用 28，并在构建文档写明「为 rootfs 内 exec」；若坚持 36 走 Q7 的双包方案 | 文档写清，团队不再反复问 |
| 2 | 中文路径构建坑（AIDL/编码/单测） | `AGENTS.md` 多条 | 新工程放 ASCII 路径，或 CI 走 Linux；本地用 junction | 构建一次通过 |
| 3 | Hilt/KSP 与 Kotlin 2.4 冲突 | QyraAI `70-rebuild` 风险表 | 无天然规避：新工程就是 Kotlin 2.4，Hilt 必须选兼容版本、可能改 KSP（§3.5） | 编译通过、生成代码对 |
| 4 | 历史命名包袱（`aicode` / DB 名 / GitHub slug） | `AGENTS.md`「不要改」清单 | 新工程用新包名/新 DB，不带旧契约 | 无 `aicode` 残留 |
| 5 | 711 个 `.kt`、功能过载 | 源码规模 | **只搬需要的 8 个模块**（绑定/余额/容器/终端/悬浮球/存储/ADB/直显） | 模块清单评审 |
| 6 | 会话曾静默删除 | 2.13 修复记录 | 继承「删除必带 reason 并落日志」 | 日志可追溯 |
| 7 | 真机验证缺口 | 各版本「未验证」条目 | 每个里程碑带真机清单（§8） | 清单逐条签收 |

### 7.4 QyraAI

| # | 缺点 | 证据 | 处置 | 验收 |
|---|---|---|---|---|
| 1 | **两套视觉语言**（壳紫 / Flutter 雾蓝） | `qyra_brand.dart` seed `#6D5BFF` vs 上游 `mist` | §4.8：tokens 单一真源 | 切页无跳色 |
| 2 | 执行后端大半未接（容器/远程） | `开发过程恢复`「部分接管」 | §8 M5 | 三条链路真跑 |
| 3 | 无 DI / 无 DB | `QyraConfigStore` 只用 SharedPreferences | 引入 Hilt + Room（沐云杪已有） | 会话/配置落库 |
| 4 | debug 180 MB / release 68 MB | `70-rebuild` 风险表 + `dist` | R8 + abi split + 按需 Flutter 依赖 | release < 110 MB |
| 5 | `EnableImpeller=false` 走 Skia，真机未验 | `AndroidManifest` | M8 真机验 Impeller + texture；失败改 `FlutterFragment` | 首帧正常 |
| 6 | 文档滞后（2.7 vs 2.8；§2 的 `qyra-fusion` 已不存在） | `build.gradle.kts` vs README | 本轮统一改到 3.0 基线，删失效章节 | 文档/代码一致 |
| 7 | Kotlin 单测少（只有终端 6 条） | `src/test/` | 每个搬入模块带 1～3 条纯逻辑测试 | 单测 ≥ 40 条 |
| 8 | `QyraChatShell` 单文件 153 KB | 文件大小 | 按「空态/消息/输入坞/会话/附件」拆分 | 单文件 < 40 KB |

---

## 8. 里程碑

> 人日为估算；「并行线」指两人可同时推进。总工期约 **120～140 人日**（单人 ≈ 6 个月，双线 ≈ 3 个月）。

### M0 · 构建链定案（8 人日）

| 项 | 内容 |
|---|---|
| 范围 | ① 验 `Flutter 3.47.7 + AGP 8.9.2` 能否构建（半天）；② 不能则把沐云杪升到 AGP 9.1.0 / Kotlin 2.4.0 / Gradle 9.3.1（先 `:core:ui` + `:app`，再逐模块）；③ 定下新工程根目录 |
| 交付 | 一条可复现的构建命令 + `docs/构建链.md`（含最终版本表与踩坑） |
| 验收 | 全模块 `assembleDebug` 通过；`flutter test` 通过；`flutter analyze` 无 error |
| 回滚 | 保留 QyraAI 2.8.0 与沐云杪 0.9.13 的完整备份，不动原目录 |

### M1 · 设计系统落地（8 人日）

| 项 | 内容 |
|---|---|
| 范围 | `muyun_tokens.json` + 两端读取；品牌色统一；动效令牌 1–5、11、13、15、20、21 落地；拆 `QyraChatShell` |
| 交付 | 壳与 Flutter 页同色同字号；`muyun_parity_test` 绿 |
| 验收 | 切页无跳色；关系统动画后无中间态 |
| 风险 | Flutter ThemeData 覆盖不全会露出上游色 |

### M2 · 账号与模型（12 人日）

| 项 | 内容 |
|---|---|
| 范围 | A1–A5；A6 只做入口占位；`qyra/account`、`qyra/balance` 通道 |
| 交付 | 设置 › 模型可用；余额卡（输入框上方/侧边栏可切）；余额明细含峰谷/今日消耗 |
| 验收 | 真 Key 查一次真余额；401/402/429 文案正确 |
| 风险 | Adaptive Card 渲染层随 A3 一起搬 |

### M3 · 对话与渲染（10 人日）

| 项 | 内容 |
|---|---|
| 范围 | B1–B6；会话迁 Room |
| 交付 | 流式对话、Markdown 全量、会话列表/切换/删除、附件、草稿 |
| 验收 | 长回复 3000 行首排 < 2 s；滚动 90 分位 < 16 ms |
| 风险 | Room 迁移脚本写错会丢会话（先备份） |

### M4 · 酒馆（25 人日）

| 项 | 内容 |
|---|---|
| 范围 | C1–C6 |
| 交付 | 酒馆整页可进；卡导入；三种排版；分支/状态/导演/群聊；导出 |
| 验收 | 导入 3 张不同来源的卡（PNG/JSON/CHARX）都能开；2000 条对话打开 < 0.5 s（目标） |
| 风险 | **最大的一块**；依赖补齐会连环报错，按最小集逐步加 |

### M5 · 执行链路（30 人日）

| 项 | 内容 |
|---|---|
| 范围 | D1–D8；容器与运行时拆成「引擎 + 可选包」 |
| 交付 | 绑定目录可用；终端有 PTY；容器可装可跑；远程可连；ADB 可配对 |
| 验收 | `pwd` 落在绑定根；越界写被拒；容器内 `node -v` 有输出；SSH 连一台真机 |
| 风险 | **最高风险段**：PRoot + exec + SELinux；先在 1 台真机打通再铺开 |

### M6 · 运维面（18 人日）

| 项 | 内容 |
|---|---|
| 范围 | E1–E8 |
| 交付 | 悬浮球、存储删除、备份恢复、用量、防烧屏、直显、崩溃日志 |
| 验收 | 悬浮球四方向翻转正确；删除有二次确认与后果文案；备份→恢复→数据完整 |
| 风险 | 悬浮窗在国产 ROM 的权限差异 |

### M7 · 性能与包体（10 人日）

| 项 | 内容 |
|---|---|
| 范围 | R8、abi split、Flutter 依赖裁剪、玻璃降级、启动耗时 |
| 交付 | release 包 + 性能报告 |
| 验收 | 冷启动 < 2 s（中档机）；release < 110 MB；无 ANR |
| 风险 | R8 可能削掉反射用的类（Hilt/Room/SQLite） |

### M8 · 真机验收与发版（10 人日）

| 项 | 内容 |
|---|---|
| 范围 | Impeller + texture 真机验证；平板/横屏；TalkBack；200% 字号；对比度；三档执行链路各跑一遍 |
| 交付 | 正式包 + `使用教程.md` + 验收清单签收 |
| 验收 | 清单逐条通过；签名与上一版一致（可覆盖安装） |
| 风险 | Impeller 失败需改 `FlutterFragment` 承载（+3 人日） |

---

## 9. 工程规范

### 9.1 目录

```
<新工程根>/
├── android/                     壳（Gradle 根）
│   ├── app/src/main/java/<pkg>/   MainActivity / theme / ui / feature / capability
│   └── app/src/main/assets/muyun_tokens.json
├── flutter/                     Flutter module（包名沿用 dsh_app）
│   ├── lib/qyra/                本项目 UI（入口 main.dart）
│   ├── lib/                     dsh-Go 全量 Dart（原样，不改）
│   └── test/                    parity / layout / 通道契约
├── packages/                    dsh_client / dsh_remote / dsh_tavern / dartssh2
├── docs/                        方案与审查（70-*/71-*/72-*）
├── 开发文档/                     五件套
└── dist/                        发布产物
```

**红线**：`flutter/lib/` 下的上游文件**不修改**；所有改动进 `flutter/lib/qyra/`。这样上游升级时可以整目录替换。

### 9.2 构建（Windows，照抄）

```bash
cd <工程根>/android
unset CODEBUDDY_MCP_CONFIG                       # 必须：环境块超限会让 AAPT2 报假错
export JAVA_HOME="C:/Users/admin/.jdks/jbr-17.0.14"
export ANDROID_HOME="D:/agsdk"
./gradlew :app:assembleDebug                     # 调试
./gradlew :app:assembleRelease                   # 分发（先换正式 keystore，见 §9.4）
```

```bash
cd <工程根>/flutter
flutter pub get && flutter test test/ && flutter analyze lib/qyra test
```

**已知的构建雷（来自两个上游）**：

| 雷 | 现象 | 处置 |
|---|---|---|
| 环境块超限 | AAPT2 报假错 | `unset CODEBUDDY_MCP_CONFIG` |
| 中文路径 + AIDL | `MalformedInputException: Input length = 1` | 工程放 ASCII 路径；或 `-x :app:compileUniversalReleaseAidl` |
| Flutter 插件仓库注入 | `repository 'maven' was added by plugin` | settings 用 `PREFER_SETTINGS` |
| 缺 plugin loader | `Unresolved reference: compileSdkVersion` | settings 声明 `dev.flutter.flutter-plugin-loader 1.0.0` |
| 并发 Gradle | `classes.jar` 被占用 / KSP 目录损坏 | 错开构建；删 `build/kspCaches` + `build/generated/ksp` 后重跑，**不要 clean** |
| 引擎不起 Dart | 界面全白但日志正常 | 显式 `executeDartEntrypoint` + `hasRenderedFirstFrame()` 才是「跑起来了」 |

### 9.3 版本与产物

- 版本规则沿用 QY 规范：小更新 +0.01、新增模块 +0.1、架构重构 +1；`versionCode` 每次 +1。
- 版本号同步「清单 / 开发日志 / 功能日志 / README」四处，**以日志为准**。
- 产物：`dist/<应用名>-<版本>-release.apk`；测试包只留 1 个，正式包最多 5 个。

### 9.4 许可证合规（必须做）

| 上游 | 许可证 | 合并后果 |
|---|---|---|
| 沐云杪AI | GPL-3.0 | 可与 AGPL-3.0 合并（GPLv3 §13），整体升为 AGPL-3.0 |
| dsh-Go | AGPL-3.0 | **整体必须 AGPL-3.0 且提供源码** |
| AiQyll | GPL-3.0 | 同上 |

**必做四件**：

1. 仓库根放 `LICENSE`（AGPL-3.0 全文）；
2. `NOTICE.md` 列明三源、版本、取用范围（QyraAI 已有，需更新到 3.0）；
3. 「关于」页写明「本项目基于 dsh-Go / 沐云杪AI / AiQyll，均以 copyleft 许可发布」；
4. **删除所有不属于授权范围的素材**（dsh-Go 的品牌名、Deepy、鲸娘、`assets/pets/*`、`assets/star/*`、`assets/islands/*`）；替换为自绘或沐云杪的图标。

> dsh-Go README 另有一条**协作请求**（非许可证限制）：改造前联系原作者、fork 标注主仓库与作者。建议照做，成本为零。

### 9.5 文档

- 收尾五件套：`开发日志.md`（新增/问题/已修复/未修复）、`功能日志.md`（清单表 + 版本记录，最新在上）、`UI设计规范.md`（开头写「UI 统一提示词」）、`开发过程恢复.md`（含已读标记四项）、`使用教程.md`（大白话）。
- 本方案落地后，`开发过程恢复.md` 的「下一步」必须重写——现在那节还写着 N1～N6 与已不存在的 `qyra-fusion`。

---

## 10. 风险登记册

| # | 风险 | 概率 | 影响 | 缓解 |
|---|---|---|---|---|
| R1 | 沐云杪升到 Kotlin 2.4 时 Hilt/kapt 连锁失败 | 高 | M0 超期 5～8 人日 | 最小模块先验；准备一条 KSP 迁移分支 |
| R1b | `Flutter 3.47.7 + AGP 8.9.2` 意外可构建，团队据此不升级，后续加酒馆依赖时再炸 | 中 | 返工 | 无论验证结果如何，M0 结束就**锁死版本表**并写进 `构建链.md` |
| R2 | 酒馆依赖补齐连环报错 | 高 | M4 超期 | 最小集逐步加，每加一组构建一次 |
| R3 | targetSdk 28 下仍有 ROM 拦 rootfs 内 exec | 中 | M5 阻塞 | 先在 1 台真机验证；永远保留「远程主机」作为无容器退路 |
| R4 | Impeller + texture 组合失效 | 中 | 对话页可能白屏 | 保留 `FlutterFragment` 备选 |
| R5 | 版权/素材被投诉 | 低 | 下架 | §9.4 全量替换素材 |
| R6 | 两套 UI 再次分叉 | 高 | 观感退化 | tokens 单真源 + parity 测试进 CI |
| R7 | 会话数据迁移丢数据 | 中 | 用户投诉 | 迁移前备份；旧键不删 |
| R8 | 包体失控（语音/WebRTC） | 高 | 下载转化下降 | flavor 拆分，基础包 < 110 MB |
| R9 | 悬浮窗/无障碍在国产 ROM 不可用 | 中 | 功能残缺 | 降级提示 + 引导页；不阻塞主链路 |
| R10 | 文档再次滞后 | 高 | 交接成本 | 版本号四处同步写入验收清单 |

---

## 11. 待确认（要用户拍板）

| # | 问题 | 选项 | 建议 |
|---|---|---|---|
| Q1 | 新工程的**应用名 / 包名** | 沿用 `com.qyra.ai`（已有数据）／新包名（干净但用户要重装） | 沿用 `com.qyra.ai`，只改 `applicationName`；一旦发布不可再改 |
| Q2 | 构建链：升沐云杪，还是赌 AGP 8 能配 Flutter | 升（确定可行，+5～8 人日）／先验 AGP 8.9.2（可能省，也可能白跑半天） | 先花半天验，验不过是预期结果，直接升级 |
| Q3 | 第一版是否要「本机容器」 | 要（D3/D4，+22 人日）／不要（只做 API Key + 远程） | 先不做，M5 再排；否则首版 3 个月下不来 |
| Q4 | 是否要语音（识别/朗读） | 要（+80 MB 或独立包）／不要 | 独立 flavor，不塞基础包 |
| Q5 | 吉祥物/品牌形象 | 自绘／用沐云杪的「云笺星」／纯几何 | 用「云笺星」，沿用已有设计规范 |
| Q6 | 酒馆是否第一版上线 | 是（+25 人日）／否 | **是**，这是与普通 AI 客户端的核心差异 |
| Q7 | **targetSdk 选 28 还是双包** | 单包 28（容器可用、侧载分发）／主包 36 + 容器包 28（两套 QA、两个安装包） | **单包 28**：两个上游都这么做，侧载本来就是发行方式 |
| Q8 | DeepSeek 账号登录何时做 | 第一版／跟容器一起／不做 | 跟容器一起（P2） |

---

## 附录 A · `muyun_tokens.json` 草案

```json
{
  "version": "3.0.0",
  "color": {
    "brand":        { "light": "#2F6BEA", "dark": "#6D9BFF" },
    "brandPressed": { "light": "#2557C4", "dark": "#5786E8" },
    "brandSoft":    { "light": "#EDF3FE", "dark": "#1A2436" },
    "bg":           { "light": "#F7F5F0", "dark": "#121211" },
    "surface":      { "light": "#FFFFFF", "dark": "#1C1C1A" },
    "text":         { "light": "#1B1B19", "dark": "#EDEBE6" },
    "textSecondary":{ "light": "#565450", "dark": "#B4B1AA" },
    "textDisabled": { "light": "#A7A49C", "dark": "#6B6862" },
    "border":       { "light": "#E9E6DE", "dark": "#2B2A27" },
    "success": "#1F9D62",
    "danger":  "#D93B36",
    "info":    "#0E8FD8",
    "module": {
      "notes":    { "light": "#2F6BEA", "soft": "#EDF3FE", "dark": "#6D9BFF", "darkSoft": "#1A2436" },
      "chat":     { "light": "#2F6BEA", "soft": "#EDF3FE", "dark": "#6D9BFF", "darkSoft": "#1A2436" },
      "knowledge":{ "light": "#0E9F8E", "soft": "#E6F6F3", "dark": "#3FD3BE", "darkSoft": "#0E2A26" },
      "memory":   { "light": "#C77700", "soft": "#FDF2E3", "dark": "#F0A63A", "darkSoft": "#2E2109" },
      "task":     { "light": "#1F9D62", "soft": "#E9F7F0", "dark": "#3DDC77", "darkSoft": "#0F2A1B" },
      "settings": { "light": "#4B5A6B", "soft": "#EEF1F5", "dark": "#97A9BC", "darkSoft": "#1B222A" }
    }
  },
  "type": { "xs": 11, "sm": 12, "base": 14, "md": 15, "lg": 17, "xl": 20, "xxl": 32 },
  "radius": { "sm": 10, "md": 12, "tab": 12, "card": 16, "lg": 20, "pill": 22 },
  "elevation": { "flat": 0, "card": 1, "raised": 3, "overlay": 10 },
  "motion": {
    "instant": 90, "fast": 140, "base": 200, "slow": 280, "page": 300, "exitFast": 90,
    "enter":  [0.16, 1.0, 0.3, 1.0],
    "exit":   [0.4, 0.0, 1.0, 1.0],
    "sym":    [0.4, 0.0, 0.2, 1.0],
    "press":  [0.2, 0.0, 0.0, 1.0],
    "springSnappy": { "damping": 0.82, "stiffness": 620 },
    "springGentle": { "damping": 0.78, "stiffness": 380 },
    "pressScale": 0.97, "pressScaleSoft": 0.985, "overlayAlpha": 0.06
  },
  "layout": { "touchMin": 40, "buttonPrimary": 52, "rowHeight": 48, "topBar": 48, "tabletBreakpoint": 720, "maxContentWidth": 860 }
}
```

**校验规则**（两端同一套）：

1. `brand` 对 `bg` 的对比度 ≥ 3:1；`brand` 上的白字 ≥ 4.5:1；
2. `text` 对 `bg` ≥ 15:1；`textSecondary` 对 `bg` ≥ 4.5:1；
3. 所有 `motion` 时长在 90–300ms 之间；`exitFast ≤ instant + 10`；
4. `radius` 单调递增；`layout.touchMin ≥ 40`。

---

## 附录 B · 关键文件索引

> 下表路径省略前缀 `F:\AIzyqu\`，可直接拼出绝对路径。

| 用途 | 路径 |
|---|---|
| 沐云杪色彩 | `AIgzqu\6-沐云杪AI\f源码\ai备忘录\MuyunMiaoAI\core\ui\src\main\java\com\memuo\core\ui\theme\Palette.kt` |
| 沐云杪动效/圆角/投影 | 同目录 `Motion.kt` |
| 沐云杪主题与字号 | 同目录 `Theme.kt` |
| 沐云杪设计规范 | `AIgzqu\6-沐云杪AI\f源码\ai备忘录\MuyunMiaoAI\docs\ui-design-system.md` |
| 沐云杪余额 | `AIgzqu\6-沐云杪AI\f源码\ai备忘录\MuyunMiaoAI\feature\settings\src\main\java\com\memuo\feature\settings\BalanceRepository.kt` |
| 沐云杪模块清单 | `AIgzqu\6-沐云杪AI\f源码\ai备忘录\MuyunMiaoAI\settings.gradle.kts` |
| dsh-Go 打磨规范（动效/文案） | `github项目源码\dsh-Go\docs\design\polish-guide.md` |
| dsh-Go 特效映射 | `github项目源码\dsh-Go\docs\design\libraries-fx.md` |
| dsh-Go 渲染管线 | `github项目源码\dsh-Go\docs\design\rendering.md` |
| dsh-Go 酒馆界面 | `github项目源码\dsh-Go\docs\design\roleplay-ui.md` |
| dsh-Go 酒馆使用 | `github项目源码\dsh-Go\docs\guide\zh\13-tavern.md` |
| dsh-Go 账号登录 | `github项目源码\dsh-Go\app\lib\state\account_state.dart` |
| dsh-Go 依赖清单 | `github项目源码\dsh-Go\app\pubspec.yaml` |
| AiQyll 余额语义 | `AIgzqu\13-Qyaill\f源码\13-Qyaill源码工作树\app\src\main\java\com\aiqyll\feature\settings\domain\service\ProviderBalanceRunner.kt` |
| AiQyll 绑定目录 | `AIgzqu\13-Qyaill\f源码\13-Qyaill源码工作树\app\src\main\java\com\aiqyll\feature\agent\domain\bind\ReadOnlyProjectBinder.kt` |
| QyraAI 架构裁决 | `AIgzqu\QyraAI\docs\70-rebuild-2.0.md` |
| QyraAI UI 审查 | `AIgzqu\QyraAI\docs\71-ui-2.1.md` |
| QyraAI 恢复文档 | `AIgzqu\QyraAI\开发文档\开发过程恢复.md` |
| QyraAI 通道与壳 | `AIgzqu\QyraAI\android\app\src\main\java\com\qyra\ai\MainActivity.kt`、同目录 `ui\QyraRoot.kt` |
| QyraAI Flutter UI | `AIgzqu\QyraAI\flutter\lib\qyra\`（`shell\qyra_chat_shell.dart` 153 KB，建议优先拆） |
