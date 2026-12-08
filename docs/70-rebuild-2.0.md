# 2.0 重建方案与搬运映射（2026-12-08）

> 本文只记「为什么这么拆」和「每个上游目录现在到哪一步」。过程流水见 `开发文档/开发日志.md` D-10。

## 1. 三个候选架构与裁决

| 方案 | 做法 | 结论 |
|---|---|---|
| A. Flutter 主壳 + Kotlin 能力通道 | 以 dsh-Go 的 Flutter 工程为主，把 AiCode 的容器/终端剥成 Kotlin 服务经 MethodChannel 提供 | ❌ 放弃：AiCode 711 个 `.kt` 里大量是带 UI 的 feature 层，剥 UI 等于重写 |
| B. 两套独立 App 共用后端 | 各出各的包 | ❌ 放弃：不是「一个新应用」，用户明确要合并 |
| **C. Kotlin/Compose 主壳 + 嵌入 Flutter 引擎** | 壳管导航/工作台/终端/设置/系统接口；dsh-Go 的 Dart UI 作为 Flutter module 嵌入对话等重动效页 | ✅ **采用**：两边代码几乎原样保留，唯一代价是构建链要对齐（见 §3） |

Flutter(Dart) 与 Kotlin/Compose 不能合并进同一个 UI 框架，所以「直接搬两边代码」只有 C 这条真实解。

## 2. 上游搬运映射（截至 2.0.0）

| 上游路径 | 内容 | 本轮状态 |
|---|---|---|
| `dsh-Go/app/lib`（1,319 Dart） | 完整 DSH 客户端 UI/状态层 | ✅ 已全量复制到 `flutter/lib/`；**只有 `lib/qyra/` 新 UI 参与编译**，`lib/main.dart` 保留未启动 |
| `dsh-Go/app/assets`（12 MB） | 字体、图标字形、宠物/岛屿/分享等素材 | ✅ 复制；**页面未引用任何成品图**（仅字体） |
| `dsh-Go/app/shaders` | 液态金属、声纹折射等 fragment shader | ✅ 复制，未接入 |
| `dsh-Go/packages/dsh_client` | 纯 Dart 的 DSH Web API 客户端（RPC/mux/事件） | ✅ 复制为 path 依赖，待接引擎 |
| `dsh-Go/packages/dsh_remote` | SSH / Noise IK / WebRTC 中继 | ✅ 复制，未接 |
| `dsh-Go/packages/dsh_tavern` | SillyTavern 兼容引擎（191 测试文件） | ✅ 复制，未接 |
| `dsh-Go/packages/dartssh2` | vendored 4.1.0 + 压缩补丁 | ✅ 复制，未接 |
| `dsh-Go/app/android`（904 Kotlin） | PRoot 运行时、无障碍/Shizuku 手机操控、自更新、宠物、媒体 | ❌ **未搬**（下一步 N1） |
| `dsh-Go/runtime` | PRoot Ubuntu + Node + dsh-go-bridge + patches | ❌ 未搬（与 N1 一起） |
| `dsh-Go/site`、`docs-site`、`assets/web` | 官网与嵌入式网页版 | ⛔ **明确不搬**（用户要求不采用其网页设计） |
| `dsh-Go/app/ohos` | 鸿蒙 ArkTS 宿主 | ⛔ 不搬（只做 Android 手机/平板） |
| `13-Qyaill`（711 Kotlin） | Compose + Hilt/KSP + Alpine 容器 + Termux 终端 | ⚠️ **只做了技术勘察，代码未并入**：其 Hilt 2.56.1 / KSP 2.2.21 与本轮 Kotlin 2.4.0 冲突，需先升版本（下一步 N3） |
| `13-Qyaill/terminal-emulator`、`terminal-view` | Termux 终端组件（JitPack） | ⚠️ 未并入；`android/settings.gradle` 已加 JitPack 仓库备用 |

## 3. 构建链为什么是这个组合

| 约束 | 事实 | 后果 |
|---|---|---|
| Flutter 3.51(master) 的 `flutter_tools/gradle` 按 **AGP 9** 编译 | 用 AGP 8.x 会抛 `Could not create plugin of type 'FlutterPlugin' … com/android/builder/model/BuildType` | 壳必须 AGP **9.1.0** |
| AGP 9 需要 Gradle ≥ 9.1 | 本机 Flutter 模板给的是 9.3.1 | wrapper 定 **Gradle 9.3.1** |
| loader 把 Kotlin 插件塞进根 classpath | 根脚本里再写 version 会报 `already on the classpath with an unknown version` | 版本一律写进 `settings.gradle` 的 `plugins{}`，根 `build.gradle.kts` 删除 |
| 插件子工程的 `flutter.compileSdkVersion` | 没有 `dev.flutter.flutter-plugin-loader` 就解析不到 | settings 必须声明 loader 1.0.0 |
| 插件注入仓库 | `FAIL_ON_PROJECT_REPOS` 直接抛异常 | 用 `PREFER_SETTINGS` + settings 显式列仓库 |

这套值取自 **dsh-Go 自己的 `app/android`**（同版本 Flutter 已验证可构建），不是猜的。

## 4. 运行期嵌入的三个关键点（都踩过）

1. **入口必须显式执行**：本版 `FlutterEngine(context)` 不自动跑 Dart 入口。不调 `executeDartEntrypoint` 的现象是「引擎日志正常、VM service 在跑、界面全空白、连一条 Dart 打印都没有」。
2. **渲染必须用 texture 模式**：`FlutterView(context)` 默认 surface 走独立 SurfaceView 图层，会被 Compose 铺在下面的不透明页面底色盖住。
3. **Impeller 与 texture 的组合未验证**：当前 manifest 显式 `EnableImpeller=false` 走 Skia（模拟器实测可出帧）。真机验证 Impeller 后再删这项。

## 5. 风险清单

| 风险 | 影响 | 缓解 |
|---|---|---|
| Flutter 停用 Impeller opt-out | 未来版本强制 Impeller 时，texture 嵌入可能失效 | 提前在真机验证 Impeller + texture；失败则改用 `FlutterFragment` 承载对话页 |
| Kotlin 2.4 与 AiCode 的 Hilt/KSP 不兼容 | 终端/容器模块搬不进来 | 搬之前先升 Hilt 与 KSP 到 Kotlin 2.4 对应版本，单独提一个里程碑 |
| debug APK 180 MB | 装包与传输成本高 | 出 release 时开 R8 + 只留 arm64，预计降到 30–40 MB |
| dsh-Go 的 Dart 层与壳的通道契约未定 | 后续接引擎会返工 | 先定 MethodChannel/EventChannel 的最小契约（runtime 状态、终端输入输出、权限申请三组） |
