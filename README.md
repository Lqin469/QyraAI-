# QyraAI

把 **Agent 引擎连接** 与 **手机端开发闭环** 缝成一条链的 AI Coding 工作台：
一个会话面板管住所有主机，每次工具调用有据可查、可审批，每份产物有确定路径，预览即可确认。

本仓库是同名方案的落地实现，包含两个可运行形态：

| 形态 | 目录 | 说明 |
|---|---|---|
| 内核 + Web 控制台（零依赖） | `qyra-fusion/` | Node 22 ESM，无任何第三方依赖；`node bin/qyra.mjs --demo` 起服务 |
| Android APK | `android/` + `dist/` | Kotlin 内核 + WebView 控制台，进程内 HTTP/SSE，单 Activity，无 AndroidX |

两者共用**同一套契约**：27 个 RPC 方法、34 个错误码（transport/biz/perm/policy）、
5 类事件帧（`open/item/end/cancel/error`）、13 种 item、9 个内置工具。

## 快速开始

### 桌面（内核 + 控制台）

```bash
cd qyra-fusion
node bin/qyra.mjs --port 4317 --data ./.data --demo
# 打开 http://127.0.0.1:4317
node --test        # 155 条用例
```

### Android

```bash
cd android
export JAVA_HOME=/path/to/jdk17
./gradlew :app:testDebugUnitTest    # 16 条 JVM 用例（真起服务）
./gradlew :app:assembleRelease
adb install -r ../dist/QyraAI-1.0.0-release.apk
```

## 文档

| 文档 | 内容 |
|---|---|
| `docs/00-recon.md` | 两个上游项目（dsh-Go / 13-Qyaill）的实测事实 |
| `docs/10-analysis.md` | 分析结论：目标、功能、目录、依赖、接口、数据流、可复用模块、互补/冲突/风险 |
| `docs/11-prd.md` | 产品定位、需求池 P0/P1/P2、界面与验收标准 |
| `docs/20-architecture.md` | 融合方案：分层、模块、契约、数据模型、保留/改造/移除/新增、双壳映射 |
| `docs/30-plan.md` | 实施计划：4 阶段 / 5 任务 / AC 断言清单 |
| `docs/40-dev-summary.md` | 内核开发结果与偏差清单 |
| `docs/50-qa-report.md` | 独立 QA 报告（缺陷、修复确认、残余风险） |
| `docs/60-android-apk.md` | APK 形态、代码对照、验证记录、未验证项 |

## 设计要点

1. **协议层借 dsh-Go**：`rpcId` 关联、业务错 `200 + ok:false`、`open/item/end/cancel` 帧词汇、`seq` 单调 + `Last-Event-ID` 续传（`open` 帧不带 `id:`）。
2. **契约层借 Aiqyll**：工具能力词表与审批矩阵、9 个路径参数名闸门（命令无豁免）、产物命名/类型标签、预览阶段机与双次确认监听。
3. **会话真值在内核**：`events.jsonl` 是唯一真相，壳只持投影。
4. **安全底线**：`AUTO` 下 `CONTROL_DEVICE` 恒降级 `ASK`；`shell.exec` 只收 `argv[]`。

## 许可

AGPL-3.0（见 `LICENSE`）。本仓库为独立实现，未复制 dsh-Go（AGPL）与 13-Qyaill（GPL）的任何源码或素材，
仅沿用其契约形状与状态机语义；对外分发前仍需法务复核许可组合。
