# 20 · 架构（QyraAI 融合方案）

> 事实来源：`docs/00-recon.md`（唯一事实源）、`docs/10-analysis.md`（分析结论）、`docs/11-prd.md`（PRD）。
> 交付形态（既定，不推翻）：**零第三方依赖 Node 22 ESM 内核服务 + 原生 HTML/CSS/JS 控制台**，应用目录 `QyraAI/qyra-fusion/`。
> 标注约定：**「推断」** = 基于事实的推理；**【未验证】** = 事实源未证实。
> 本文不复制 `dsh-Go` / `13-Qyaill` 任何源码，只落地契约、规则、状态机、错误码（PRD 2.1）。

---

## 1. 架构总览

### 1.1 三层边界

```
┌───────────────────────────────────────────────────────────────┐
│  壳（Shell）—— 本期只交付"Web 控制台"这一种壳                  │
│  Flutter 壳（未来） / Kotlin-Compose 壳（未来） / Web 控制台   │
│  职责：渲染、收集用户决策、上报宿主事实（存储根/设备能力/环境） │
└──────────────────────────▲────────────────────────────────────┘
                           │  只消费契约：HTTP + SSE
                           │  ▲ 壳不得要求内核改语义
┌──────────────────────────┴────────────────────────────────────┐
│  契约层（Contract）—— 唯一跨进程边界                            │
│  POST /v1/rpc   ·   GET /v1/events (SSE)   ·   GET /v1/capabilities │
│  {type:"client-request",rpcId,method,payload:{args}}           │
│  {type:"server-response",rpcId,result:{ok,value|error}}        │
│  帧词汇 open / item / end / cancel / error + 单调 seq          │
└──────────────────────────▲────────────────────────────────────┘
                           │  纯函数/服务调用（进程内）
┌──────────────────────────┴────────────────────────────────────┐
│  内核（Kernel）—— 本期交付物                                    │
│  会话真值 · 事件日志 · 工具注册表 · 模式与审批 · 路径闸门       │
│  产物存储 · 工作区 · 预览状态机 · 主机抽象 · 插件桥 · 审计      │
└──────────────────────────▲────────────────────────────────────┘
                           │  适配器接口（可插拔）
┌──────────────────────────┴────────────────────────────────────┐
│  引擎（Engine）—— 本期为确定性模拟执行器，未来替换为真实 DSH    │
│  startTurn / cancelTurn / resolveToolCall / probe              │
└───────────────────────────────────────────────────────────────┘
```

**三条硬边界**（继承 `10-analysis.md` K.2）：

| 边界 | 约束 | 可判定检查 |
|---|---|---|
| 许可边界 | 内核不 import 任一方源码；零品牌素材 | `src/` 内无第三方 import；`public/` 无 PNG/字体资产 |
| 框架边界 | 内核不含 Flutter/Dart/Kotlin 符号 | `grep -r "aiqyll\|dsh-go\|flutter\|kotlin" src/` 仅出现在注释 |
| 可回退边界 | 只写 `QyraAI/`；删目录即复原 | AC8 时间戳/哈希核对 |

### 1.2 分层数据流（Mermaid）

```mermaid
flowchart TB
  subgraph SHELL["壳（消费者，只读契约）"]
    WEB["Web 控制台<br/>public/index.html + app.js"]
    FLT["Flutter 壳（未来）<br/>改造 dsh app/lib/state"]
    KTC["Kotlin/Compose 壳（未来）<br/>改造 Aiqyll feature/agent"]
  end

  subgraph CONTRACT["契约层（唯一跨进程边界）"]
    RPC["POST /v1/rpc<br/>rpcId 关联 · 业务错 200+ok:false"]
    SSE["GET /v1/events<br/>text/event-stream · Last-Event-ID"]
    CAP["GET /v1/capabilities<br/>tools / views / hosts / features"]
    RAW["GET /v1/artifacts/:id/raw<br/>GET /preview/:sid/*<br/>GET /v1/plugins/:pid/*"]
  end

  subgraph KERNEL["内核（单一真值所在）"]
    DISP["rpc.mjs 分发器"]
    SESS["sessions + repos<br/>会话/消息投影"]
    BUS["core/bus.mjs<br/>seq 分配 · 环形缓冲 · 续传"]
    TOOLS["tools.mjs<br/>注册表 + 内置工具"]
    POLICY["policy.mjs<br/>DENY→PLAN→ASK→AUTO"]
    GATE["pathGate.mjs<br/>9 参数名 · cwd 强制"]
    WS["workspace.mjs<br/>根 · 绑定 · 锁"]
    ART["artifacts.mjs<br/>命名/去重/标签/索引"]
    PRV["preview.mjs<br/>phase 状态机 + 双次确认监听"]
    HOST["hosts.mjs<br/>连接状态机 · degraded 写禁"]
    PLG["plugins.mjs<br/>contributions/views/invoke"]
    AUD["audit.mjs<br/>判定与调用审计 JSONL"]
  end

  subgraph ENGINE["引擎适配器（可插拔）"]
    ADP["engine/adapter.mjs<br/>startTurn/cancelTurn/resolveToolCall"]
    MOCK["engine/mock.mjs<br/>确定性脚本化回合"]
  end

  subgraph DISK["持久化（JSON + JSONL，原子写）"]
    D1["dataRoot/sessions/&lt;sid&gt;/<br/>session.json · events.jsonl · messages.jsonl"]
    D2["dataRoot/artifactRoot/&lt;project&gt;/"]
    D3["dataRoot/hosts.json · audit/*.jsonl · plugins/"]
  end

  WEB -->|HTTP| RPC
  WEB -->|EventSource| SSE
  WEB -->|HTTP| CAP
  WEB -->|iframe/img| RAW
  FLT -.->|改造后同样只调这三条| RPC
  KTC -.->|改造后同样只调这三条| RPC

  RPC --> DISP
  DISP --> SESS
  DISP --> TOOLS
  DISP --> PRV
  DISP --> ART
  DISP --> HOST
  DISP --> PLG
  SSE --> BUS
  CAP --> TOOLS
  CAP --> PLG
  CAP --> HOST
  RAW --> ART
  RAW --> PRV

  TOOLS --> POLICY
  POLICY --> GATE
  GATE --> WS
  POLICY --> AUD
  TOOLS --> AUD
  TOOLS --> ART
  TOOLS --> PRV
  ART --> BUS
  PRV --> BUS
  HOST --> BUS
  PLG --> BUS
  SESS --> BUS
  SESS --> D1
  ART --> D2
  HOST --> D3
  AUD --> D3
  PRV -->|轮询工作区文件| WS

  TOOLS -->|工具调用请求| ADP
  ADP -->|工具执行结果| TOOLS
  ADP --> MOCK
  MOCK --> ADP
  SESS -->|执行上下文（只读）| ADP
```

**箭头方向铁律**：`壳 → 契约 → 内核 → 引擎`，反向只有一条且是**数据**（引擎经适配器回调返回工具调用请求，由内核决定执行与审批，引擎无权直接碰文件）。内核**永不**主动探测宿主能力，宿主事实由 RPC 上报（`env.report` / `host.upsert`）。

---

## 2. 模块划分（`src/` 共 19 个文件）

> 粒度原则：**每个文件一个可测关注点**，不拆到"一个函数一个文件"；19 个文件覆盖 PRD 全部 P0 能力。
> 新增导出符号必须落在下表已列文件内，**不允许**新增第 20 个 `src/` 文件（避免碎片化）。

| # | 文件 | 职责 | 导出符号 | 依赖 |
|---|---|---|---|---|
| 1 | `src/config.mjs` | 启动参数解析、默认值、端口探测、监听地址安全门、数据根解析 | `DEFAULTS`, `parseArgs(argv)`, `resolveConfig(argv)`, `pickPort(base, tries)` | — |
| 2 | `src/core/errors.mjs` | 四类错误码清单、`AppError`、业务/传输分流、中文文案与处置建议 | `CODES`, `AppError`, `fail(code, message, extra)`, `toRpcError(e)`, `toHttpStatus(e)`, `describe(code)` | — |
| 3 | `src/core/bus.mjs` | 事件总线：每会话单调 `seq` 分配、环形缓冲、订阅/退订、`Last-Event-ID` 回放、SSE 帧编码 | `EventBus`（`append`/`subscribe`/`snapshot`/`replay`/`encode`/`closeSession`） | errors |
| 4 | `src/store/atomic.mjs` | 原子写（tmp+rename+fsync）、JSON/JSONL 读写、撕裂尾行截断、进程内串行队列 | `writeJsonAtomic`, `readJson`, `appendJsonl`, `readJsonl`, `truncateTornTail`, `ensureDir`, `serialQueue` | — |
| 5 | `src/store/repos.mjs` | 会话/消息投影/主机/产物索引/插件注册表 五类仓库 | `SessionRepo`, `MessageProjection`, `HostRepo`, `ArtifactIndex`, `PluginRepo`, `openRepos(dataRoot)` | atomic, errors |
| 6 | `src/kernel/rpc.mjs` | `POST /v1/rpc` 分发：请求包校验、`rpcId` 原样回传、方法表、未知方法 `biz.unknown_method` | `METHODS`, `createDispatcher(ctx)`, `invoke(ctx, body)` | errors, 各服务 |
| 7 | `src/kernel/workspace.mjs` | 工作区根、会话绑定目录、容器路径↔宿主路径、越界判定（含符号链接）、会话排他锁 | `WorkspaceService`（`resolveRoot`/`bind`/`toAbs`/`toContainer`/`isInside`/`lock`） | errors, config |
| 8 | `src/kernel/tools.mjs` | 工具注册表（描述符校验、保序、查重）+ 内置工具集 | `CAPABILITIES`, `ToolRegistry`, `validateDescriptor`, `createBuiltinTools(ctx)` | policy, pathGate, workspace, artifacts, preview |
| 9 | `src/kernel/policy.mjs` | 模式决策表（纯函数）+ 审批引擎（pending 表、前缀记忆、超时） | `READ_CAPABILITIES`, `classify`, `decide`, `ApprovalEngine`, `MODE_ORDER` | errors, bus, audit |
| 10 | `src/kernel/pathGate.mjs` | 9 路径参数名闸门、容器路径归一、越界码、命令 `cwd` 强制 | `PATH_ARG_KEYS`, `normalizePath`, `guardArgs`, `guardCommand` | errors, workspace |
| 11 | `src/kernel/artifacts.mjs` | 产物落盘：项目名校验、重名 `_1/_2`、类型标签、索引、`artifact.created`、归档 | `PROJECT_NAME_RULES`, `validateProjectName`, `typeLabelOf`, `ArtifactStore` | repos, bus, errors |
| 12 | `src/kernel/preview.mjs` | 预览状态机（`phase` 合法边表）、`mode` 事件、双次确认轮询、合并刷新 | `LEGAL_EDGES`, `PreviewController`, `FileWatcher` | bus, errors, workspace |
| 13 | `src/kernel/hosts.mjs` | 主机记录、authority 派生 ID、连接状态机、`degraded` 写禁、探测 | `HostService`, `deriveHostId`, `TRANSITIONS`, `assertWritable` | repos, errors, bus |
| 14 | `src/kernel/plugins.mjs` | 插件桥：`contributions`/`views` 声明、`invoke` 分发、视图资源沙盒解析 | `PluginBridge`（`register`/`list`/`invoke`/`resolveAsset`） | repos, errors, policy |
| 15 | `src/kernel/audit.mjs` | 审计日志：判定/审批/调用/产物/阶段/主机/插件 七类条目，按日 JSONL | `AuditLog`（`record`/`list`/`rotate`） | atomic |
| 16 | `src/engine/adapter.mjs` | 引擎适配器接口定义、注册表、按名装配 | `EngineAdapter`, `registerEngine`, `createEngine` | — |
| 17 | `src/engine/mock.mjs` | 确定性模拟执行器：固定脚本化回合（含工具调用/审批/产物/预览事件） | `MockEngine`, `SCRIPT_A`, `SCRIPT_B` | adapter |
| 18 | `src/http/server.mjs` | `node:http` 建服、路由表、静态资源、产物 raw、预览绑定目录、CSP、优雅关闭 | `createServer(ctx)`, `routeTable` | 全部服务, sse |
| 19 | `src/http/sse.mjs` | SSE 端点：`Last-Event-ID` 解析、心跳、背压、连接生命周期 | `mountSse` | bus |

**`src/` 以外的交付文件**：

| 文件 | 作用 |
|---|---|
| `package.json` | `{"type":"module","bin":{"qyra":"bin/qyra.mjs"},"scripts":{"start":"node bin/qyra.mjs","test":"node --test"}}`，**无 dependencies/devDependencies** |
| `bin/qyra.mjs` | 入口：`parseArgs` → `resolveConfig` → 装配 → `listen` → 打印 `qyra listening on http://127.0.0.1:4317` |
| `public/index.html` | 三栏骨架（左会话/中对话/右预览+产物） |
| `public/styles.css` | 中性视觉 token（无第三方字体/图片） |
| `public/app.js` | 控制台装配与事件分派 |
| `public/js/sse-client.js` | SSE 客户端（Last-Event-ID、`open` 快照覆盖、`seq` 去重投影、重连）—— **纯函数，可单测** |
| `public/js/render.js` | 渲染纯函数（决策→卡片文案、错误码→中文、类型标签→图标位、降级禁用态） |
| `test/*.test.mjs` | 9 个测试文件：`contract` / `policy` / `pathGate` / `tools` / `artifacts` / `preview` / `console` / `e2e` / `ac8`（见 `30-plan.md` §3） |
| `README.md` | 启动方式、离线自测、目录说明、**本期边界声明**（PRD 6.1） |
| `docs/contract.md` | 契约文档：路由、方法、34 个错误码、5 种帧、13 种 item、工具描述符字段、CSP、限额（PRD P0-8） |

### 2.1 关键模块不变量

| 模块 | 不变量（可写测试） |
|---|---|
| `bus.mjs` | 同一会话 `seq` 严格 +1 且持久化；重启后从 `events.jsonl` 最大 `seq` 继续；`replay(from)` 严格返回 `seq > from` |
| `policy.mjs` | `decide()` 是纯函数（同输入同输出）；判定顺序恒为 `DENY→PLAN→ASK→AUTO`；`AUTO` 下含 `CONTROL_DEVICE` 恒 `ASK` |
| `pathGate.mjs` | 任何被接受的路径 `realpath` 后必须 `isInside(root)`；`EXECUTE_COMMANDS` 无豁免 |
| `preview.mjs` | 非法 `phase` 迁移后 `phase` 值不变（先校验后赋值）；一次 debounce 窗口最多 1 个 `preview.refresh` |
| `artifacts.mjs` | 落盘后 `artifact.created` 的 `seq` 一定大于该文件 `rename` 完成时刻的事件；索引可由目录树重建 |
| `repos.mjs` | 所有写入走 `writeJsonAtomic`；JSONL 只追加，不原地改 |

---

## 3. 接口契约

### 3.1 HTTP 表面

| 方法 | 路径 | 用途 | 说明 |
|---|---|---|---|
| `GET` | `/v1/health` | 健康与上游可达性 | `{ok:true, value:{kernel, contract, uptimeMs, engine:{kind,ready}, hosts:{ready,degraded,disconnected}}}` |
| `GET` | `/v1/capabilities` | 能力探测（四段） | 见 3.3 |
| `POST` | `/v1/rpc` | 全部业务方法 | 见 3.2 |
| `GET` | `/v1/events?sessionId=` | SSE 事件流 | 见 3.4 |
| `GET` | `/v1/artifacts/:id/raw` | 产物取件（`?download=1` 强制附件） | 文本/图片/PDF `inline`，其余 `attachment` |
| `GET` | `/preview/:sessionId/*` | 预览（会话绑定目录内文件） | CSP 见 3.6 |
| `GET` | `/v1/plugins` | 插件声明快照 | `{ok:true, value:{contributions, views}}` |
| `GET` | `/v1/plugins/:pluginId/:viewId/*` | 插件视图资源 | 限插件声明根，CSP 见 3.6 |
| `GET` | `/` `/assets/*` | Web 控制台静态资源 | `public/` |
| `*` | 其他 | — | `404` + `{error:{code:"route-not-found",message}}` |

### 3.2 RPC 方法表

信封（不可改）：

```json
// 请求
{ "type":"client-request", "rpcId":"r-7f3a", "method":"tool.invoke",
  "payload": { "args": { "sessionId":"s_1", "toolName":"fs.write", "args":{ "path":"demo/index.html", "content":"…" } } } }
// 成功（HTTP 200）
{ "type":"server-response", "rpcId":"r-7f3a", "result": { "ok": true, "value": { } } }
// 业务失败（HTTP 200）
{ "type":"server-response", "rpcId":"r-7f3a", "result": { "ok": false,
  "error": { "code":"policy.approval_required", "message":"该工具需要你的许可", "pendingId":"p_9" } } }
```

| method | `args` 字段 | `result.value` 字段 | 可能 `error.code` |
|---|---|---|---|
| `session.create` | `title?`, `hostId?`, `boundRel?` | `session` | `biz.invalid_args`, `biz.unknown_host` |
| `session.list` | `hostId?`, `status?` | `{sessions:[SessionLite]}` | `biz.unknown_host` |
| `session.get` | `sessionId`, `tail?`(默认 200) | `{session, messages[], pending[], preview, artifacts[]}` | `biz.not_found` |
| `session.delete` | `sessionId` | `{deleted:true}` | `biz.not_found` |
| `session.export` | `sessionId` | `{bundle:{session, events[], artifacts[]}}` | `biz.not_found` |
| `prompt.send` | `sessionId`, `text`, `mode?` | `{turnId, acceptedSeq}` ★**受理即返回** | `biz.not_found`, `biz.degraded_write_forbidden`, `biz.engine_unavailable`, `biz.invalid_args` |
| `mode.set` | `sessionId`, `mode` | `{mode}` | `biz.invalid_mode`, `biz.not_found` |
| `tool.list` | `sessionId?` | `{tools:[ToolDescriptor]}` | — |
| `tool.invoke` | `sessionId`, `toolName`, `args`, `turnId?` | `{status:"ok"\|"approval_required", result?, decision, pendingId?}` | 全部 `policy.*`, `biz.unknown_tool`, `biz.invalid_args`, `biz.degraded_write_forbidden` |
| `approval.list` | `sessionId` | `{pending:[PendingApproval]}` | `biz.not_found` |
| `approval.respond` | `sessionId`, `pendingId`, `decision`(`allow_once`\|`allow_prefix`\|`deny`) | `{pendingId, decision, resumed, executed?}` | `perm.approval_not_found`, `policy.approval_timeout`, `biz.invalid_args` |
| `approval.revokePrefix` | `prefix` | `{revoked:bool}` | `perm.approval_not_found` |
| `approval.listPrefixes` | — | `{prefixes:[string]}` | — |
| `preview.get` | `sessionId` | `{preview:PreviewState}` | `biz.not_found` |
| `preview.open` | `sessionId`, `path`(相对绑定目录) | `{preview}` | `policy.write_out_of_bounds`, `biz.not_found` |
| `preview.setPhase` | `sessionId`, `phase` | `{preview}` | `policy.invalid_phase_transition`, `biz.invalid_args` |
| `preview.setMode` | `sessionId`, `mode` | `{preview}` | `biz.invalid_mode` |
| `artifact.list` | `project?`, `sessionId?` | `{root, artifacts:[Artifact]}` | — |
| `artifact.save` | `project`, `fileName`, `contentBase64?`\|`text?`, `sessionId?` | `{artifact}` | `biz.invalid_project_name`, `biz.artifact_too_large`, `perm.storage_denied` |
| `artifact.archive` | `artifactId`, `targetProject` | `{artifact}` | `biz.not_found`, `perm.storage_denied` |
| `host.list` | — | `{hosts:[Host]}` | — |
| `host.upsert` | `label`, `baseUrl`, `token?`, `kind` | `{host}` | `biz.invalid_args`, `biz.host_id_immutable` |
| `host.select` | `hostId` | `{host, state}` | `biz.unknown_host`, `transport.upstream_unreachable` |
| `env.report` | `sessionId?`, `facts`(root/shizuku/adb/storage 等) | `{accepted:true, injectedAt}` | `biz.invalid_args` |
| `plugin.register` | `pluginId`, `contributions[]`, `views[]` | `{plugin}` | `biz.invalid_plugin` |
| `plugin.invoke` | `pluginId`, `viewId`, `action`, `args?` | `{result}` | `biz.unknown_view`, `biz.invalid_plugin` |
| `audit.list` | `sessionId?`, `kind?`, `limit?` | `{entries:[AuditEntry]}` | — |

**传输层规则**（`10-analysis.md` E.1 事实沿用）：

| 场景 | HTTP | 响应体 |
|---|---|---|
| 业务失败（含未知方法 / 未知工具 / 策略拒绝） | `200` | `{type:"server-response", rpcId, result:{ok:false, error}}` |
| 请求包畸形（非 JSON / 缺 `method`） | `400` | `{error:{code:"transport.bad_request"}}` |
| 未知路由 | `404` | `{error:{code:"route-not-found"}}` |
| 非回环监听但未配 token | 拒绝启动 | stderr `transport.token_required` |
| 载荷过大（`>8MB`） | `413` | `{error:{code:"transport.payload_too_large"}}` |

### 3.3 `GET /v1/capabilities`（四段 + 信封）

```json
{
  "ok": true,
  "value": {
    "envelope": { "contract": "qyra-contract/1", "kernel": "qyra-fusion/0.1.0", "generatedAt": "2026-12-07T12:00:00.000Z" },
    "tools": [
      { "name": "fs.write",
        "description": "写入工作区文件",
        "parameters": { "path": {"type":"STRING","required":true,"description":"工作区内相对路径"},
                        "content": {"type":"STRING","required":true,"description":"文本内容"} },
        "permissionPolicy": "ASK",
        "capabilities": ["WRITE_WORKSPACE"] }
    ],
    "views": [
      { "viewId": "demo.hello", "pluginId": "demo", "title": "示例视图卡",
        "entry": "index.html", "capabilities": [], "requiresApproval": false }
    ],
    "hosts": [
      { "id": "h_local", "label": "本机", "kind": "local", "state": "ready",
        "baseUrl": "http://127.0.0.1:4317", "authority": "127.0.0.1:4317",
        "capabilities": { "storageRoot": null, "deviceControl": false, "envFacts": false } }
    ],
    "features": {
      "modes": ["DENY", "PLAN", "ASK", "AUTO"],
      "events": { "transport": "sse", "frames": ["open","item","end","cancel","error"], "resume": "Last-Event-ID", "heartbeatMs": 15000 },
      "preview": { "phases": ["IDLE","GENERATING_UI","AWAITING_CONFIRM","DEVELOPING_BACKEND"],
                   "modes": ["INTERACT","PICK","DRAW"],
                   "refresh": { "strategy": "double-confirm", "pollMs": 250, "debounceMs": 150 } },
      "approval": { "patterns": true, "timeoutMs": 120000, "rememberable": true },
      "limits": { "maxRpcBytes": 8388608, "maxArtifactBytes": 268435456, "eventBuffer": 2000 }
    }
  }
}
```

**四段语义**：`tools`=可调用能力；`views`=可渲染视图；`hosts`=可寻址执行位置与连接状态；`features`=协议/状态机/限额。`envelope` 只做版本协商，**不参与**能力判定。

**能力词表口径说明**：`00-recon.md` B.3 记为"15 值"；实测 `AgentTool.kt` 枚举为 **14 项**——recon 把 `READ_WORKSPACE` 与 `WRITE_WORKSPACE` 并写为 `READ/WRITE_WORKSPACE` 计作一项时少算一次、并写时多算一次，两种数法都源自同一份枚举。实现以**枚举实有 14 项**为准（逐项列于 `kernel/tools.mjs` 的 `CAPABILITIES` 常量），语义与 PRD"15 值词表子集"不冲突（子集关系成立）。

### 3.4 事件帧与 `seq` 语义

```
id: 41
event: item
data: {"seq":41,"sessionId":"s_1","turnId":"t_3","type":"tool.result","payload":{...}}

event: open
retry: 2000
data: {"sessionId":"s_1","resumeFrom":41,"snapshot":{...}}
```

| 帧 | 是否持久化 | 带 `id:` | 触发时机 | `payload` 关键字段 |
|---|---|---|---|---|
| `open` | 否（瞬时） | **不带** | 每次建立/重建连接的第一帧（等价 dsh `ready`） | `sessionId`, `resumeFrom`, `snapshot{session,messages[],pending[],preview,artifacts[],mode}` |
| `item` | 是 | `seq` | 任意增量 | `seq`, `type`, `payload` |
| `end` | 是 | `seq` | 一个回合/一次调用结束 | `turnId`, `reason`(`done`\|`denied`\|`error`) |
| `cancel` | 是 | `seq` | 回合被取消 | `turnId`, `reason` |
| `error` | 是 | `seq` | 回合级错误（非致命） | `code`, `message`, `retryable` |

`item.type` 闭集（新增类型必须登记到 `capabilities.features.events`）：

| type | payload |
|---|---|
| `message.created` | `messageId`, `role`, `text`, `at` |
| `message.delta` | `messageId`, `chunk`, `revision` |
| `message.completed` | `messageId`, `revision`, `usage?` |
| `tool.call` | `ToolCallRecord`（`decision` 已填） |
| `tool.result` | `callId`, `status`, `summary`, `errorCode?`, `durationMs` |
| `approval.requested` | `PendingApproval`（`argsPreview` 已脱敏） |
| `approval.resolved` | `pendingId`, `decision`, `by`(`user`\|`timeout`) |
| `artifact.created` | `Artifact` |
| `preview.phase` | `from`, `to`, `reason` |
| `preview.mode` | `from`, `to` |
| `preview.refresh` | `path`, `entry`, `reason`(`watcher`\|`manual`), `merged`(合并的写次数) |
| `host.state` | `hostId`, `from`, `to`, `detail?` |
| `plugin.view` | `viewId`, `pluginId`, `data` |

**`seq` 语义（三条硬规则）**：

1. **每会话单调、无空洞、从 1 开始**；由 `bus.append()` 在同一临界区内分配，落 `events.jsonl` 后再投递（先持久化后投递）。
2. **`Last-Event-ID: N` ⇒ 只重放 `seq > N`**。内存环形缓冲（2000）覆盖近期；`N` 早于缓冲下界时回落到 `events.jsonl` 顺序扫描。
3. **`open` 帧不带 `id:`**，因此不会推进客户端的 `Last-Event-ID`；客户端"已确认"的唯一含义就是它回传的 `Last-Event-ID`，服务端不做二次去重（幂等的 ADD-only 投影）。

### 3.5 插件桥形状

```json
// GET /v1/plugins
{ "ok": true, "value": {
  "contributions": [
    { "pluginId":"demo", "contributionId":"demo.hello", "kind":"view",
      "title":"示例视图卡", "capabilities":[], "permissions":["read:session"] } ],
  "views": [
    { "viewId":"demo.hello", "pluginId":"demo", "title":"示例视图卡",
      "entry":"index.html", "capabilities":[] } ] } }

// POST /v1/rpc  plugin.invoke
{ "method":"plugin.invoke",
  "payload":{ "args": { "pluginId":"demo", "viewId":"demo.hello",
                        "action":"render", "args":{"sessionId":"s_1"} } } }
→ { "ok":true, "value":{ "result":{ "html":"…", "items":[] } } }
```

| 规则 | 内容 |
|---|---|
| 声明先于调用 | 未在 `views` 声明的 `viewId` 调 `plugin.invoke` → `biz.unknown_view` |
| 能力受限 | 插件 `capabilities` 必须 ⊆ `CAPABILITIES` 词表；含写能力时 `requiresApproval=true` 并在控制台显示 |
| 资源隔离 | 视图资源只从 `dataRoot/plugins/<pluginId>/<viewId>/` 读取，禁止 `..` |
| 无网络 | 视图 CSP 禁一切远程（`10-analysis.md` J6） |

### 3.6 静态资源与预览路径

| 路径 | 根 | CSP / 头 |
|---|---|---|
| `/` `/assets/*` | `public/` | `default-src 'self'; connect-src 'self'` |
| `/preview/:sessionId/*` | 会话绑定目录（`workspace/<boundRel>`） | `default-src 'self' data: blob:; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'`（Q4 默认禁远程） |
| `/v1/plugins/:pid/:vid/*` | `dataRoot/plugins/<pid>/<vid>/` | 同上但 `script-src 'self'`（**不允许** inline，插件自己的 js 文件） |
| `/v1/artifacts/:id/raw` | 产物索引项 `path`（必须仍在产物根内） | `Content-Disposition` 按 `typeLabel`；`X-Content-Type-Options: nosniff` |

**预览刷新与 iframe 协作**：控制台 iframe `src` 带 `?v=<seq>`；收到 `preview.refresh` 后只改 `src`，不改 DOM 结构（避免丢滚动位置）【推断，需真机验证 WebView 行为】。

### 3.7 模式决策表（12 组，AC2 的断言依据）

工具按能力分为三类（`classify()`）：

| 类 | 判定条件（能力集合） |
|---|---|
| `READ` | 能力集合 ⊆ `{READ_WORKSPACE, NETWORK_READ, READ_AGENT_CONFIG, READ_DEVICE_SCREEN, USER_INTERACTION}` |
| `WRITE` | 含 `WRITE_WORKSPACE` / `EXECUTE_COMMANDS` / `NETWORK_WRITE` / `MODIFY_AGENT_CONFIG` / `MODIFY_CONTAINER_ENV` / `MODIFY_SESSION_STATE` / `MODIFY_TODO_STATE` / `EXTERNAL_TOOL`，且不含 `CONTROL_DEVICE` |
| `DEVICE` | 含 `CONTROL_DEVICE`（无论还含什么） |

`decide(mode, permissionPolicy, capabilities)` 的判定顺序与结果（**唯一实现依据**）：

| # | mode | 工具类 | `permissionPolicy` | `decision` | `code` | 说明 |
|---|---|---|---|---|---|---|
| 1 | `DENY` | READ | 任意 | `ALLOW` | — | 只读放行（PRD P0-2 "拒绝一切非 READ"） |
| 2 | `DENY` | WRITE | 任意 | `DENY` | `policy.denied_by_mode` | — |
| 3 | `DENY` | DEVICE | 任意 | `DENY` | `policy.denied_by_mode` | — |
| 4 | `PLAN` | READ | 任意 | `ALLOW` | — | `READ_DEVICE_SCREEN` 也属 READ 集，故放行 |
| 5 | `PLAN` | WRITE | 任意 | `DENY` | `policy.denied_by_plan` | 不出弹层，工具卡标"已被 PLAN 拦截" |
| 6 | `PLAN` | DEVICE | 任意 | `DENY` | `policy.denied_by_plan` | — |
| 7 | `ASK` | READ | 任意 | `ALLOW` | — | 只读不打扰用户 |
| 8 | `ASK` | WRITE | `AUTO_APPROVE` | `ASK` | `policy.approval_required` | ① `ASK` 模式全量询问，不吃工具自述的 `AUTO_APPROVE` |
| 9 | `ASK` | WRITE | `ASK` | `ASK` | `policy.approval_required` | — |
| 10 | `ASK` | DEVICE | 任意 | `ASK` | `policy.approval_required` | 弹层加危险警示条 |
| 11 | `AUTO` | READ | 任意 | `ALLOW` | — | — |
| 12 | `AUTO` | WRITE | `AUTO_APPROVE` | `ALLOW` | — | **全表唯一"自动放行写入"的格子** |
| 13 | `AUTO` | WRITE | `ASK` | `ASK` | `policy.approval_required` | — |
| 14 | `AUTO` | DEVICE | 任意 | `ASK` | `policy.approval_required` | ② 强制降级（D15）：**不因工具自述 `AUTO_APPROVE` 而放行** |

> 上表把"策略差异"展开成行后共 14 行，压缩回 **(mode × 工具类) = 4 × 3 = 12 个格子**后与 PRD 4.1-P0-2 的 12 组一一对应：
> `ASK×WRITE` 与 `AUTO×DEVICE` 两格内部对两种 `permissionPolicy` 给出同结果（均为 `ASK`），故各占 2 行但只有 1 个结论。
> 测试实现建议：直接表驱动 `[{mode, cls, policy, expectDecision, expectCode}]` 14 行，再断言去重后的 12 个格子全覆盖。
> 审批通过后统一 `decision=ALLOW`、`code` 清空，`pendingId` 保留在 `ToolCallRecord` 里可追溯。



---

## 4. 数据模型

### 4.1 磁盘布局

```
<dataRoot>/                          # 默认 ./.data（--data）
├─ kernel.json                       # {contract, kernel, createdAt, schema:1}
├─ hosts.json                        # Host[]（0600）
├─ sessions.index.json               # SessionLite[]（派生缓存，可重建）
├─ sessions/<sessionId>/
│  ├─ session.json                   # Session 快照（含 lastSeq，原子写）
│  ├─ events.jsonl                   # ★ 唯一真值：全部持久帧
│  ├─ messages.jsonl                 # 派生投影（可重建）
│  └─ approvals.json                 # 前缀记忆（pending 不持久化）
├─ audit/<YYYY-MM-DD>.jsonl          # 审计
├─ plugins/<pluginId>/<viewId>/…      # 视图资源
└─ artifacts/                        # 产物根（--artifacts-root 可覆盖；宿主上报优先）
   ├─ index.json                     # 派生缓存，可重建
   ├─ <project>/…                    # 产物直放项目层
   └─ <project>/source/…             # 源码单独放 source/
```

**原子写策略**（`store/atomic.mjs`）：

| 操作 | 策略 |
|---|---|
| JSON（`session.json`/`hosts.json`/`index.json`/`approvals.json`） | 同目录写 `<name>.<pid>.<rand>.tmp` → `fsync` → `fs.rename`（同分区原子）→ 目录 `fsync`（尽力） |
| JSONL 追加 | `open(O_APPEND)` + 单行 `write` + 进程内 `serialQueue` 串行；**永不**重写已有行 |
| 撕裂恢复 | 启动时 `truncateTornTail`：若末行无 `\n` 或 `JSON.parse` 失败 → 截断该行；`seq` 以文件中最后合法行重建 |
| 派生缓存失真 | 若 `session.json.lastSeq` ≠ `events.jsonl` 最大 `seq`，以 `events.jsonl` 为准重建 `messages.jsonl` 与 `sessions.index.json` |
| 并发 | 单进程；同一 `sessionId` 的追加走会话级串行队列；跨会话并行 |

### 4.2 实体字段

**Session**（`sessions/<id>/session.json`）

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | string | `s_` + 12 位 base36 时钟序 |
| `hostId` | string | 默认 `h_local` |
| `title` | string | 默认取首条用户消息前 40 字 |
| `status` | enum | `idle` / `running` / `error` / `deleted` |
| `mode` | enum | `DENY` / `PLAN` / `ASK` / `AUTO`，默认 `ASK` |
| `workspace` | object | `{root, boundRel}` |
| `preview` | object | 见 PreviewState（快照副本，真值同源） |
| `lastSeq` | number | 最后持久帧 `seq` |
| `createdAt` / `updatedAt` | ISO8601 UTC | — |
| `engine` | object | `{kind:"mock"\|"dsh", turnId?, ready}` |

**Message**（`messages.jsonl` 派生；真值为 `events.jsonl` 的 `message.*`）

`{messageId, sessionId, role:"user"|"assistant"|"tool"|"system", text, revision, turnId, createdAt, completedAt?, usage?}`

**ToolCallRecord**（随 `tool.call` / `tool.result` 事件）

```json
{ "callId":"c_18", "sessionId":"s_1", "turnId":"t_3", "toolName":"fs.write",
  "capabilities":["WRITE_WORKSPACE"], "permissionPolicy":"ASK",
  "mode":"ASK", "decision":"ASK", "decisionCode":"policy.approval_required",
  "pendingId":"p_9", "argsPreview":{"path":"demo/index.html","bytes":4201},
  "argsRedacted":true, "startedAt":"…", "endedAt":"…", "durationMs":12,
  "status":"ok", "errorCode":null, "sideEffects":{"pathsTouched":["demo/index.html"],"bytesWritten":4201} }
```

**PendingApproval**（内存 + 事件；重启即 `expired`）

```json
{ "id":"p_9", "sessionId":"s_1", "callId":"c_18", "toolName":"fs.write",
  "capabilities":["WRITE_WORKSPACE"], "mode":"ASK",
  "title":"需要你的许可", "summary":"写入 demo/index.html（4.1 KB）",
  "argsPreview":{"path":"demo/index.html","bytes":4201},
  "rememberablePatterns":["fs.write:demo/*"], "rememberDisabledReason":null,
  "createdAt":"…", "expiresAt":"…+120s", "status":"pending" }
```

> `args` 原文**只存在内存**（`argsPreview` 6 键上限、字符串截断 200 字符）；不落盘、不进审计、不进 SSE。

**Artifact**

```json
{ "id":"a_31", "project":"demo", "fileName":"index_1.html", "extension":"html",
  "mime":"text/html", "typeLabel":"文件", "sizeBytes":4201, "lastModified":"…",
  "path":"<artifactRoot>/demo/index_1.html",
  "uri":"/v1/artifacts/a_31/raw", "sha256":"…", "sessionId":"s_1",
  "source":"tool|engine|user", "seq":31 }
```

**Host**

```json
{ "id":"h_9f1c2a3b4d5e", "label":"主机A", "kind":"remote",
  "baseUrl":"http://10.0.0.8:3080", "authority":"10.0.0.8:3080",
  "tokenPresent":true, "state":"degraded", "lastProbeAt":"…",
  "capabilities":{"storageRoot":"/sdcard/Aiqyll","deviceControl":false,"envFacts":true} }
```

> `id = "h_" + sha256(authority).hex.slice(0,12)`；`local` 固定 `h_local`。`token` 只落 `hosts.json`（0600），**永不出现在** `capabilities` / SSE / 审计中。

**PreviewState**

```json
{ "sessionId":"s_1", "phase":"AWAITING_CONFIRM", "mode":"INTERACT",
  "entry":"demo/index.html", "project":"demo",
  "refresh":{"strategy":"double-confirm","pollMs":250,"debounceMs":150},
  "baseline":{"mtimeMs":1733568000000,"sizeBytes":4201},
  "lastRefreshSeq":33, "updatedAt":"…" }
```

**AuditEntry**（`audit/<date>.jsonl`）

```json
{ "ts":"…", "seq":41, "sessionId":"s_1", "kind":"decision",
  "toolName":"fs.write", "mode":"ASK", "decision":"ASK",
  "code":"policy.approval_required", "pendingId":"p_9", "durationMs":1,
  "paths":["demo/index.html"], "meta":{"callId":"c_18"} }
```

`kind` 闭集：`decision` / `invoke` / `approval` / `artifact` / `phase` / `mode` / `host` / `plugin` / `env`。

### 4.3 类结构（Mermaid `classDiagram`）

```mermaid
classDiagram
  class EventBus {
    -logs: Map~string, Frame[]~
    -subs: Map~string, SubscriberSet~
    -lastSeq: Map~string, number~
    +append(sessionId, frame) Frame
    +subscribe(sessionId, fromSeq, cb) unsubscribe
    +snapshot(sessionId) Snapshot
    +replay(sessionId, fromSeq) Frame[]
    +encode(frame) string
    +closeSession(sessionId) void
  }
  class SessionRepo {
    +create(input) Session
    +get(id) Session
    +list(filter) SessionLite[]
    +patch(id, fields) Session
    +remove(id) void
    +load() void
  }
  class MessageProjection {
    +apply(frame) void
    +list(sessionId, tail) Message[]
    +rebuild(sessionId, frames) void
  }
  class ArtifactIndex {
    +add(artifact) void
    +get(id) Artifact
    +list(filter) Artifact[]
    +rebuild() void
  }
  class HostRepo {
    +upsert(host) Host
    +get(id) Host
    +list() Host[]
    +remove(id) void
  }
  class PluginRepo {
    +register(plugin) void
    +list() Plugin[]
    +find(viewId) PluginView
  }
  class Dispatcher {
    -methods: Map~string, Handler~
    +invoke(ctx, body) RpcResponse
    +listMethods() string[]
  }
  class ToolRegistry {
    -order: string[]
    -tools: Map~string, Tool~
    +register(descriptor, handler) void
    +get(name) Tool
    +list() ToolDescriptor[]
  }
  class Tool {
    +name: string
    +description: string
    +parameters: object
    +permissionPolicy: string
    +capabilities: string[]
    +execute(args, ctx) Promise~ToolResult~
  }
  class PolicyEngine {
    +classify(capabilities) string
    +decide(mode, policy, capabilities) Verdict
    +evaluate(tool, args, mode) Verdict
  }
  class ApprovalEngine {
    -pending: Map~string, Pending~
    -prefixes: Set~string~
    +request(pending) Pending
    +respond(sessionId, pendingId, decision) Resolution
    +expire(now) Pending[]
    +remember(prefix) void
    +revoke(prefix) boolean
  }
  class PathGate {
    +PATH_ARG_KEYS: string[]
    +normalize(raw, ws, bound) string
    +guardArgs(args, caps, ws) GuardResult
    +guardCommand(args, ws) GuardResult
  }
  class WorkspaceService {
    -locks: Map~string, Promise~
    +resolveRoot(config) string
    +bind(sessionId, rel) string
    +toAbs(p, ws, bound) string
    +toContainer(abs, ws) string
    +isInside(root, p) boolean
    +lock(sessionId) release
  }
  class ArtifactStore {
    +validateProjectName(raw) string
    +typeLabelOf(fileName) string
    +save(input) Artifact
    +archive(id, project) Artifact
    +list(filter) Artifact[]
    +get(id) Artifact
  }
  class PreviewController {
    +LEGAL_EDGES: Map~string, string[]~
    +get(sessionId) PreviewState
    +setPhase(sessionId, to, reason) PreviewState
    +setMode(sessionId, mode) PreviewState
    +open(sessionId, relPath) PreviewState
    +watch(sessionId) void
    +unwatch(sessionId) void
  }
  class FileWatcher {
    -baseline: Map~string, Stat~
    -timer: number
    +tick() RefreshDecision
    +stop() void
  }
  class HostService {
    +deriveHostId(baseUrl, kind) string
    +upsert(input) Host
    +select(id) Host
    +probe(id) HostState
    +transition(id, to) Host
    +assertWritable(id) void
  }
  class PluginBridge {
    +register(input) Plugin
    +list() Contributions
    +invoke(pluginId, viewId, action, args) object
    +resolveAsset(pluginId, viewId, rel) string
  }
  class AuditLog {
    +record(entry) void
    +list(query) AuditEntry[]
    +rotate(now) void
  }
  class EngineAdapter {
    <<interface>>
    +kind: string
    +probe(host) ProbeResult
    +startTurn(input) string
    +cancelTurn(sessionId, turnId) void
    +resolveToolCall(sessionId, callId, result) void
  }
  class MockEngine {
    +kind = "mock"
    +scripts: Map~string, Step[]~
    +startTurn(input) string
    +cancelTurn(sessionId, turnId) void
    +resolveToolCall(sessionId, callId, result) void
  }
  class HttpServer {
    +createServer(ctx) Server
    +routeTable: Route[]
    +listen(port, host) string
    +close() Promise~void~
  }
  class SseChannel {
    +mountSse(req, res, ctx) void
    +heartbeatMs: number
    +write(frame) boolean
    +close() void
  }

  HttpServer --> Dispatcher : POST /v1/rpc
  HttpServer --> SseChannel : GET /v1/events
  HttpServer --> ArtifactStore : /v1/artifacts/:id/raw
  HttpServer --> PreviewController : /preview/:sid/*
  HttpServer --> PluginBridge : /v1/plugins
  SseChannel --> EventBus : subscribe / replay
  Dispatcher --> SessionRepo
  Dispatcher --> ToolRegistry
  Dispatcher --> ApprovalEngine
  Dispatcher --> PreviewController
  Dispatcher --> ArtifactStore
  Dispatcher --> HostService
  Dispatcher --> PluginBridge
  Dispatcher --> AuditLog

  ToolRegistry o-- Tool
  Tool ..> PolicyEngine : 先判
  Tool ..> PathGate : 再校验
  PolicyEngine --> ApprovalEngine : ASK 时挂起
  PolicyEngine --> AuditLog : 每判定一条
  PathGate --> WorkspaceService : 根与绑定
  ArtifactStore --> ArtifactIndex
  ArtifactStore --> EventBus : artifact.created
  PreviewController --> FileWatcher
  PreviewController --> EventBus : preview.*
  PreviewController --> WorkspaceService : 绑定目录
  HostService --> HostRepo
  HostService --> EventBus : host.state
  PluginBridge --> PluginRepo
  SessionRepo --> MessageProjection : rebuild
  SessionRepo --> EventBus : 事件源
  ToolRegistry --> EngineAdapter : 引擎发起工具调用
  EngineAdapter <|-- MockEngine
  EventBus ..> SessionRepo : 持久化后投递
```

---

## 5. 数据流

### 5.1 一次 prompt（工具调用 → ASK 审批 → 产物落盘 → 预览刷新）

```mermaid
sequenceDiagram
  autonumber
  actor U as 用户
  participant C as Web 控制台
  participant H as http/server.mjs
  participant D as kernel/rpc.mjs
  participant S as SessionRepo
  participant B as core/bus.mjs
  participant E as engine/mock.mjs
  participant T as kernel/tools.mjs
  participant P as kernel/policy.mjs
  participant A as ApprovalEngine
  participant G as kernel/pathGate.mjs
  participant W as kernel/workspace.mjs
  participant F as kernel/artifacts.mjs
  participant V as kernel/preview.mjs
  participant AU as kernel/audit.mjs

  U->>C: 输入「把首页按钮改成主色」
  C->>H: POST /v1/rpc (rpcId=r1, method=prompt.send, sessionId=s1)
  H->>D: invoke(body)
  D->>S: get(s1) 校验存在与 host 可写
  S-->>D: Session(mode=ASK, lastSeq=40)
  D->>B: append(message.created role=user)
  B-->>D: seq=41（先落 events.jsonl 再投递）
  B-->>C: SSE item seq=41 message.created
  D->>E: startTurn(session, prompt, tools)
  E-->>D: turnId=t3（立即受理）
  D-->>H: ok=true, value=(turnId=t3, acceptedSeq=41)
  H-->>C: 200 server-response rpcId=r1

  E->>B: append(message.delta ×3, revision=1)
  B-->>C: SSE item seq=42..44（流式增量）
  E->>B: append(message.completed)
  E-->>D: 回调 toolRequest（toolName=fs.write）

  Note over D,T: ① 策略判定（纯函数，最先跑）
  D->>T: get("fs.write")
  T-->>D: Tool(capabilities=[WRITE_WORKSPACE], permissionPolicy=ASK)
  D->>P: decide(mode=ASK, policy=ASK, caps)
  P-->>D: verdict=ASK, code=policy.approval_required
  P->>AU: record(kind=decision, toolName, mode, decision, code)
  D->>B: append(tool.call, decision=ASK)
  D->>A: request(pendingId=p9, rememberablePatterns)
  A-->>D: p9
  D->>B: append(approval.requested p9 + argsPreview 脱敏)
  B-->>C: SSE item approval.requested → 弹层出现
  Note over D,W,F: 未获批准前：不执行、不碰文件（AC3 零副作用）

  U->>C: 点「允许一次」
  C->>H: POST /v1/rpc (rpcId=r2, method=approval.respond, s1/p9/allow_once)
  H->>D: invoke(body)
  D->>A: respond(s1, p9, allow_once)
  A-->>D: resolved=true（args 从内存取回）
  D->>B: append(approval.resolved)
  B-->>C: SSE item approval.resolved
  D->>AU: record(kind=approval, decision=allow_once)

  Note over D,G: ② 路径闸门（审批通过后才解引用路径）
  D->>G: guardArgs(path=demo/index.html, caps, ws)
  G->>W: toAbs("demo/index.html")
  W-->>G: <ws>/demo/index.html
  G->>W: isInside(root, abs)
  W-->>G: true
  G-->>D: ok=true, absPath, containerPath=/root/workspace/demo/index.html
  D->>T: execute(args, absPath)

  T->>F: save(project=demo, fileName=index.html, text)
  F->>F: 项目名校验 → 重名 _1 → typeLabel
  F-->>T: Artifact(a31, path, uri)
  F->>B: append(artifact.created a31)
  B-->>C: SSE item artifact.created（产物卡即时出现）
  T->>AU: record(kind=invoke, status=ok, pathsTouched, bytesWritten)

  Note over V: ③ 预览监听（文件已变）
  V->>V: tick(): 首次读到 (mtime,size)=A → 记为候选
  V->>V: tick(): 第二次仍为 A → 判定稳定 → 置 debounce
  V->>B: append(preview.refresh, path, merged=1)
  B-->>C: SSE item preview.refresh
  C->>H: GET /preview/s1/demo/index.html?v=51
  H-->>C: HTML + CSP
  V->>AU: record(kind=phase/preview)

  E->>B: append(message.delta 总结) + append(end turnId=t3)
  B-->>C: SSE item + end
  D->>S: patch(s1, lastSeq=53, updatedAt)
```

**关键次序（写进实现注释）**：`策略判定 → 审计 → 挂起/放行 → 路径闸门 → 执行 → 产物事件 → 预览事件 → end`。策略判定**永不**在路径闸门之后（否则"越界"会盖掉"需要审批"，用户看到的码会漂移）。

### 5.2 断线后 `Last-Event-ID` 续传（不重复投递）

```mermaid
sequenceDiagram
  autonumber
  participant C as Web 控制台
  participant N as http/server.mjs
  participant S as http/sse.mjs
  participant B as core/bus.mjs
  participant L as sessions/s1/events.jsonl

  Note over C: 已收到 seq 41..48，EventSource 自动记录 Last-Event-ID=48
  C--xN: 网络中断（内核继续 append seq 49..55）
  N->>B: append(...) → seq 49..55 落盘

  Note over C: EventSource 触发重连（retry:2000）
  C->>S: GET /v1/events?sessionId=s1<br/>Last-Event-ID: 48
  S->>S: 解析 48 → fromSeq = 49
  S->>B: snapshot(s1)
  B-->>S: session + messages(尾部200) + pending + preview + artifacts
  S-->>C: event: open（不带 id:，携带 resumeFrom=48）
  Note over C: 用快照覆盖本地状态，不做增量猜测

  alt 49 在内存环形缓冲内
    S->>B: replay(s1, 49)
    B-->>S: [seq49..55]
  else 49 早于缓冲下界（长时间离线）
    S->>L: 顺序扫描 seq > 48
    L-->>S: [seq49..55]
  end
  S-->>C: event: item, id:49 … id:55（严格 > 48，绝不重发 41..48）
  S->>S: 之后转入实时订阅（fromSeq=55）
  S-->>C: event: item, id:56 …（实时）

  Note over S: 心跳每 15s 发注释行 ping，不占 seq
```

**不重复投递的三道保证**：① 服务端 `replay` 严格 `seq > fromSeq`；② `open` 帧不带 `id:`，不推进客户端游标；③ 客户端投影是「以 `seq` 为键的 ADD-only map」，即使重发也幂等（双保险，非依赖）。

---

## 6. 保留 / 改造 / 移除 / 新增 四象限

### 6.1 保留（契约/规则/状态机原样搬进内核，不改语义）

| # | 来源模块 | 保留内容 | 落点 |
|---|---|---|---|
| R1 | dsh `DshMux` | 帧词汇 `open/item/end/cancel` + 首帧 `ready` 语义 | `core/bus.mjs`、`http/sse.mjs` |
| R2 | dsh `DshRpc` | `rpcId` 关联 + 业务错 `200 + result.ok:false` | `kernel/rpc.mjs` |
| R3 | dsh 桥 `/dsh-go/v1/*` | 统一错误体 `{error:{code,message}}` + 未知路由 `route-not-found` | `core/errors.mjs`、`http/server.mjs` |
| R4 | Aiqyll `ToolCapability` | 能力值词表（`READ_DEVICE_SCREEN`/`CONTROL_DEVICE` 区分是 PLAN 拦截的关键） | `kernel/tools.mjs` |
| R5 | Aiqyll `ToolPermissionPolicyEngine` | 判定顺序与模式矩阵（决策表） | `kernel/policy.mjs` |
| R6 | Aiqyll `PendingToolPermission` | 字段集 + `rememberablePatterns` + `rememberDisabledReason` | `kernel/policy.mjs` |
| R7 | Aiqyll `ProjectNameValidator` | 非空/≤64/禁 `/\:*?"<>|`/禁 `..`/不以 `.` 起止 + 中文原因 | `kernel/artifacts.mjs` |
| R8 | Aiqyll `StorageFileType` | 类型标签规则（APK/AAB/JAR/ZIP/TXT/PDF/图片/文件） | `kernel/artifacts.mjs` |
| R9 | Aiqyll `AiqyllStorageManager.uniqueTarget` | 重名 `a.apk → a_1.apk → a_2.apk` 不覆盖 | `kernel/artifacts.mjs` |
| R10 | Aiqyll `LiveDevPhase` | 四阶段语义 + 「直接改 UI 不改变阶段」的判定 | `kernel/preview.mjs` |
| R11 | Aiqyll `LiveDevMode` | `INTERACT/PICK/DRAW` = **事件归属**而非视图开关 | `kernel/preview.mjs` |
| R12 | Aiqyll `LiveDevFileWatcher` | 双次确认（连续两次同 `(mtime,size)` 才刷新） | `kernel/preview.mjs` |
| R13 | dsh `DshConnection` | authority 派生稳定 ID（改为 sha256 前 12 hex，不搬 cookie 语义） | `kernel/hosts.mjs` |

### 6.2 改造（语义保留，载体/形状改变）

| # | 来源模块 | 改造成什么 | 为什么 | 落点 |
|---|---|---|---|---|
| C1 | dsh `DshMux`（WS `/api/remote.mux`） | **SSE 世代**：`GET /v1/events` + `Last-Event-ID` | 零依赖（`node:http` 原生）、浏览器 `EventSource` 开箱、单向推送足够 | `http/sse.mjs` |
| C2 | dsh `DshRpc`（`POST /api/<ns>/<method>`） | 单入口 `POST /v1/rpc` + 方法表，命名空间折叠进 `method` 前缀 | 少一条路由表、能力探测只报一份、便于统一审计 | `kernel/rpc.mjs` |
| C3 | dsh `ChatTranscript` reducer | `EventBus` 投影（快照 + 连续 seq + assistant revision） | 刷新不丢字、不重复 | `core/bus.mjs`、`store/repos.mjs` |
| C4 | Aiqyll `AgentTool`（`suspend`/`Flow`） | 描述符（JSON Schema）+ `async execute`；流式改为 `emit(type,payload)` 回调 | Kotlin 协程/Flow 在 JS 无对应物；回调足以覆盖进度事件 | `kernel/tools.mjs` |
| C5 | Aiqyll `ProjectBindGuard` | 独立 `pathGate.mjs`：保留 9 参数名重写 + 越界码；**取消 `EXECUTE_COMMANDS` 例外**，改为 `cwd` 强制 + `argv[]` 白名单 | 例外是已知安全口子（`10-analysis.md` J11） | `kernel/pathGate.mjs` |
| C6 | Aiqyll `AiqyllStorageManager`（Android FS + 权限降级） | Node `fs/promises`；根由 `host.upsert.capabilities.storageRoot` 上报，缺省 `dataRoot/artifacts` | 内核不假设 Android；不硬编码 `/storage/emulated/0`（J10） | `kernel/artifacts.mjs` |
| C7 | Aiqyll `EnvironmentSource` | `env.report` RPC（壳上报事实，内核不探测） | 内核无 Android API | `kernel/rpc.mjs`、`sessions` |
| C8 | dsh 桥 `contributions`/`views`/`invoke` | `plugin.register`/`plugin.invoke` + `GET /v1/plugins` | 沿用"先声明再调用"形状，减少路由数 | `kernel/plugins.mjs` |
| C9 | dsh `SafetyGate`（Kotlin 最终门） | 降级为「策略未覆盖能力的兜底判定 + 审计」；本期无原生能力，故只保留规则位 | 避免同一次调用问两次（I6/J4） | `kernel/policy.mjs` |
| C10 | dsh 三档确认 | 折为 `ASK` + `rememberablePatterns` 前缀记忆 | 一套审批模型，避免两套语义并存 | `kernel/policy.mjs` |

### 6.3 移除（本期不做）

| # | 模块 | 理由 | 演进位 |
|---|---|---|---|
| X1 | dsh Flutter UI（`app/lib/ui/*` 40 子目录、`ui_config/ui.json`、l10n 71 组） | 框架不可合并；本期 Web 控制台中立化 | 第 7 节壳侧映射 |
| X2 | dsh Riverpod `state/*`（123 文件） | 与内核真值重复；改为"壳只持投影" | 同上 |
| X3 | dsh `packages/dsh_remote`（Relay/WebRTC/Noise IK） | 本期只做 host 抽象；Node 侧无零依赖替代【未验证】 | `hosts.mjs` 的 `kind/state` 已留位 |
| X4 | dsh `runtime/`（PRoot Ubuntu + Node 24 + pins 补丁链） | 不做第二个 rootfs（PRD 1.3-3） | 无 |
| X5 | dsh 桌宠/酒馆/市场/论坛/分享 Worker | 生态类，超本期（PRD 4.3） | `plugin.*` 保留注册形状 |
| X6 | Aiqyll Compose UI（`core/theme`/`SettingsRow`/`AdaptiveModalBottomSheet`） | 框架不可合并；token 体系不可混用（I8） | 第 7 节 |
| X7 | Aiqyll Hilt/KSP DI、Room、DataStore | 内核无 DI 容器、无 ORM | `store/repos.mjs` 替代 |
| X8 | Aiqyll `terminal-emulator`/`terminal-view`、PRoot Alpine | 终端是独立产品面，不构成整合点 | 无 |
| X9 | Aiqyll `deviceaccess`/`screen` 实现（11 动作 + 快照签名重定位） | 真机能力，本期只保留能力词表与审批语义 | P2 由壳代理 |
| X10 | 双方品牌素材（Deepy/鲸娘/Logo/图标/字体） | 授权范围外（I2/J1） | 自持中性视觉 |

### 6.4 新增（两项目都没有，融合必需）

| # | 新增能力 | 解决的真实缺口 | 落点 |
|---|---|---|---|
| N1 | **SSE 续传**（`seq` 单调 + `Last-Event-ID` + 环形缓冲/JSONL 回落） | dsh 用 WS 世代，Web 壳无等价物；刷新/断线必丢字 | `core/bus.mjs`、`http/sse.mjs` |
| N2 | **命令执行 `cwd` 强制 + `argv[]` 白名单 + 审计** | Aiqyll `EXECUTE_COMMANDS` 例外 = 越界写盘（J11） | `pathGate.mjs`、`tools.mjs` |
| N3 | **审计日志七类条目（JSONL 按日）** | 双方都只有散点日志，无"这条判定为什么" | `kernel/audit.mjs` |
| N4 | **引擎适配器 + 确定性模拟执行器** | dsh 强依赖真实引擎，Aiqyll 强依赖 Kotlin 循环；离线不可测 | `engine/adapter.mjs`、`engine/mock.mjs` |
| N5 | **主机连接状态机 + `degraded` 写禁** | dsh 有状态但绑 Riverpod；Aiqyll 只有 SSH 后端 | `kernel/hosts.mjs` |
| N6 | **插件视图沙盒（目录隔离 + CSP 禁远程）** | dsh 视图卡交给插件自由发挥（J6） | `plugins.mjs`、`http/server.mjs` |
| N7 | **四类错误码 + 中文文案与处置建议**（可重试/需授权/需决策） | 双方错误语义混用（I10） | `core/errors.mjs` |
| N8 | **回环默认 + 非回环强制 token 的启动门** | dsh 明文放行默认值被继承会拖库（J9） | `config.mjs` |
| N9 | **中立化三栏 Web 控制台** | 两套 UI 无法合并，但信息架构可借 | `public/*` |

---

## 7. 壳侧映射（只写映射，不实现）

> 原则：**内核语义不变，壳只做"上报事实 + 渲染 + 收集决策"**。两个壳的改造点列到文件级，供后续实施。

### 7.1 Flutter 壳（改造 dsh-Go）

| 目标能力 | 现有落点 | 需要新增 | 需要替换/删除 | 必须由壳上报 |
|---|---|---|---|---|
| 连接与会话 | `app/lib/state/connection_state`、`hosts_state`、`sessions_state`；`packages/dsh_client` 的 `DshConnection/DshCarrier` | `QyraCarrier`（`POST /v1/rpc` + `GET /v1/events`），复用 `DshRpc` 的信封形状 | `DshMux`（WS）→ SSE 客户端；`launch-token → cookie` 改为 `Authorization: Bearer <token>`（内核不实现 cookie 语义） | `host.baseUrl`、`token`、`kind` |
| 聊天投影 | `packages/dsh_client` 的 `ChatTranscript`；`app/lib/state/chat_state`（autoDispose.family） | 投影键改为"以 `seq` 为键的 ADD-only map"；`open` 帧快照覆盖 | 删除"客户端持真值"的分支（真值在内核） | — |
| 工具与审批 | `app/lib/ui/chat` 工具卡；Kotlin `PhonePlugin` + `SafetyGate` | 工具描述符直接取 `capabilities.tools`；审批弹层读 `approval.requested` 的 `argsPreview/rememberablePatterns` | `SafetyGate` 降级为"策略未覆盖能力"兜底 | `deviceControl` 能力位、审批 UI 语言 |
| 产物 | 桥 `files upload+complete` / `media` | 改为消费 `artifact.created`；卡片"打开"走 `/v1/artifacts/:id/raw` | `share_code`/`share_hosted`（本期不做） | `storageRoot`（公共目录真实路径）、`storageWritable` |
| 预览 | 官方 WebView 兜底 + `/dsh-go/v1/views` | 订阅 `preview.phase`/`preview.mode`/`preview.refresh`；`PICK`/`DRAW` 结果经 `prompt.send` 回传 | 插件卡自由渲染改为"声明式 view + 沙盒 URL" | 触摸归属是否可用（`PICK` 需要注入脚本能力） |
| 环境自述 | 无 | `env.report`（root/Shizuku/ADB/共享存储状态） | — | **必报**：`root`、`shizuku`、`adb`、`storage`、`sdk` |
| 远程 | `packages/dsh_remote` | 保留分层，后续把 `RemoteTunnelCarrier` 作为 `baseUrl` 的一种 | 本期不接 | `authority` |

### 7.2 Kotlin/Compose 壳（改造 Aiqyll）

| 目标能力 | 现有落点 | 需要新增 | 需要替换/删除 | 必须由壳上报 |
|---|---|---|---|---|
| 注入 | `di/AgentModule.kt`（Hilt） | 新增 `QyraKernelClient`（OkHttp + `EventSource` 等价实现）作为 `@Singleton` | `ToolRegistry` 的本地装配改为"从 `capabilities.tools` 取描述，执行委托内核" | 内核端口、token |
| 工具 | `feature/agent/domain/tool/*` | 保留 `AgentTool` 作为"壳侧代理工具"：`execute` 只发 `tool.invoke` | `ProjectBindGuard`（内核闸门唯一化，避免双闸门双错误码） | `deviceControl`（`screen` 工具是否可用） |
| 审批 | `feature/agent/domain/permission/ToolPermissionPolicyEngine` | 改为渲染 `approval.requested`；"始终允许"发 `approval.respond{allow_prefix}` | 本地 `PendingToolPermission` 状态机（真值在内核） | — |
| 产物 | `feature/aistorage/*` | 保留 `uriOf`/FileProvider（仅用于"打开"）；索引读 `artifact.list` | `listProjects`/`listProjectArtifacts` 的目录扫描（改为读索引，避免双源） | `storageRoot`（`/storage/emulated/0/Aiqyll` 或降级路径） |
| 预览 | `feature/livedev/*` | `LiveDevViewModel` 订阅 `preview.*`；`LiveDevBrush` 坐标与内核 `mode=DRAW` 对齐 | `LiveDevFileWatcher`（轮询移到内核，避免双监听双刷新） | `webview` 是否允许远程资源（Q4） |
| 设备控制 | `feature/deviceaccess` + `feature/screen` | 注册为"宿主代理工具"：内核只出描述 + 审批，执行在壳 | `ScreenAccessService` 直连模型的路径 | `shizuku`/`adb`/`a11y` 状态 |
| 会话 | `core/db`（Room `aicode_agent_db`） | 改为本地**投影缓存**（可选） | 会话真值写入（真值在内核） | — |
| UI | `feature/screen/*` Compose | 三栏信息架构（会话/对话/预览） | 业务状态直接读仓库的写法（改为读投影） | — |

**两条壳侧共性约束**（必须写进未来实施文档）：
1. **壳不得自行持久化"真值"**：Room/DataStore 只能存投影缓存与环境偏好，重启后以 `session.get` 的快照为准。
2. **壳不得跳过 `approval`**：原生通道（无障碍/Shizuku/ADB）执行前必须已有对应的 `approval.resolved(allow_*)`，否则内核记 `policy.denied_by_mode` 并审计。

---

## 8. 关键取舍与风险缓释

| # | 取舍 | 选定 | 放弃的代价 | 缓释手段 | 回退路径 |
|---|---|---|---|---|---|
| A1 | **SSE vs WebSocket** | SSE（单向 + `Last-Event-ID` 原生续传） | 无双向通道：`PICK`/`DRAW` 等高频交互只能走 `POST`；无法服务端主动"等一个回话" | 交互频率低（点选一次=一次 RPC）；SSE 自带断线重连与游标，比自研 WS 重连可靠 | 传输层藏在 `http/sse.mjs` 后；改 WS 只需换 `mountSse`，`bus`/`seq` 语义不变 |
| A2 | **JSON 文件 + JSONL vs SQLite** | JSON 快照 + JSONL 追加 | 无查询能力（`session.list` 需全量扫描索引）、无事务、并发仅单进程 | 索引是派生缓存可重建；单机单用户量级（会话数百、事件数万）足够；`node:sqlite` 在 22 为实验性【未验证】，不引入 | `store/repos.mjs` 是唯一读写口，换 SQLite 只改这一个文件 |
| A3 | **模拟引擎 vs 真实引擎** | 本期只交付 `MockEngine`（确定性脚本），真实 DSH 只留适配器 | 验收不覆盖真实模型的非确定性；"能跑通"≠"接得上" | 适配器 `startTurn/cancelTurn/resolveToolCall` 与 dsh 信封一一对应（`10-analysis.md` E.1）；`capabilities.features` 报 `engine.kind` 让壳能识别降级 | 新增 `engine/dsh.mjs` 实现同一接口，`config.engine` 切换 |
| A4 | **内核持真值 vs 引擎持真值** | 内核持真值（PRD Q1）：`events.jsonl` 唯一真值，引擎会话仅执行上下文 | 引擎侧若也持久化会产生双写不一致（J2）；需引擎支持"外部持有会话"【推断，真实 DSH 是否允许未验证】 | 契约层禁止引擎回写会话；`seq` 单调 + 快照 + 空洞检测；对照真实引擎时若不允许，则退化为"引擎持真值 + 内核只存投影"（只影响 `sessions`，不动其它模块） | 契约不变，改 `store/repos.mjs` 的写入方 |
| A5 | **轮询监听 vs `fs.watch`** | 轮询（250ms）+ 双次确认 | 有延迟（≈250–400ms）与 CPU 开销；大目录不适用 | 只监听**当前预览入口文件**（单文件轮询，成本 O(1)）；双次确认消除半写；`debounceMs=150` 合并抖动 | `config.UNWATCH` 关闭；升级为 `fs.watch` + 同样的双次确认判定 |
| A6 | **零依赖 vs 生态** | 零依赖（npm 外网 502 是硬约束） | 无 Express/Zod/ajv/ws/pino：路由、校验、日志、SSE 全部手写 | 手写量集中在 `http/server.mjs`（路由表 <120 行）与 `core/errors.mjs`（码表）；用 `node:test` 覆盖而非框架保证 | 网络恢复后可按接口替换，不改语义 |
| A7 | **单进程 vs 多进程** | 单进程 + 会话级串行队列 | 无水平扩展；工作区锁只是进程内锁 | 会话级 `serialQueue` 保证同会话事件有序；`workspace.lock(sessionId)` 防同会话并发写 | 多进程需改用文件锁（`O_EXCL`），落点仅 `atomic.mjs` |
| A8 | **预览 iframe 安全 vs 体验** | CSP 默认禁远程、禁 `frame-src`；允许 inline script | 生成页面里 CDN/远程图片不显示（体验下降） | 控制台提示"预览已禁用远程资源"；需要时由 `host.upsert.capabilities` 显式开启并追加 CSP 白名单（Q4 预留） | 改 CSP 字符串（`http/server.mjs` 一处） |
| A9 | **明文回环 vs 鉴权** | 默认绑 `127.0.0.1`，**非回环必须** `--token` 否则拒绝启动 | 局域网调试需要额外配置 | 启动时打印实际 URL 与"仅本机可访问"提示；token 不写日志（`errors.mjs` 统一脱敏） | `--token` 与 `Authorization` 头已就绪 |
| A10 | **审批双问 vs 单问** | 单问（策略引擎唯一判定口），`SafetyGate` 降级为兜底审计 | 丢失"原生最终门"的强约束感 | 写进契约：**任何执行点前必须已有 `approval.resolved`**；审计留痕可追溯（N3） | 需要时在 `policy.decide` 后追加一层 `hostGate` 钩子 |

**残余风险（本期无法消除，必须写进交接）**：

| 风险 | 现状 | 影响范围 |
|---|---|---|
| 真实 DSH 是否允许"外部持有会话"【未验证】 | 契约假设允许 | 只影响 A4 回退路径 |
| WebView CSP 在国产 ROM 的实际表现【未验证】 | 只在浏览器验证 | 只影响 Flutter/Kotlin 壳 |
| `targetSdk 28` 的 legacy 存储假设（J10） | 内核不硬编码路径，已规避 | 升 30+ 时只需壳侧改 `storageRoot` |
| 许可组合分发（AGPL + GPL）需法务意见 | 内核零源码复制、零素材 | 对外分发前必须复核（推断） |

---

## 9. 与 PRD 的差异表

> PRD 4.1 已声明"契约形状为建议值，架构师若调整必须显式列出，验收以语义为准"（Q5）。以下为**全部**差异，无未列改动。

| # | PRD 原值 | 本文取值 | 类型 | 理由 |
|---|---|---|---|---|
| D1 | 未定义（P0-6 只提"顶部模式切换"） | 新增 RPC `mode.set{sessionId, mode}` | 新增方法 | 控制台必须能改模式，PRD 有 UI 无接口 |
| D2 | 未定义 PLAN/DENY 拒绝码 | `policy.denied_by_plan`、`policy.denied_by_mode` | 新增错误码 | PRD 只要求"拦截"，但审计（P0-2 ④）与 UI 需要可区分；仍属 `policy.*` 第四类 |
| D3 | 四类码名（`transport.*/biz.*/perm.*/policy.*`） | 实例化 34 个具体码（见附录 A） | 细化 | PRD 只给分类，实现需要可断言的具体码 |
| D4 | `id:` 为单调 `seq` | `open` 帧**不带** `id:`；`item/end/cancel/error` 带 | 细化 | 否则 `open` 会推进客户端 `Last-Event-ID`，导致重连丢事件 |
| D5 | P0-1 方法表 | 增补 `mode.set`、`preview.get`/`preview.open`、`approval.list`/`approval.revokePrefix`/`approval.listPrefixes`、`session.export`、`artifact.save`/`artifact.archive`、`host.select`、`env.report`、`plugin.register`/`plugin.invoke`、`audit.list` | 新增方法 | 分别对应 P0-4 落盘入口、P0-5 预览读、P1-3 前缀撤销、P1-2 导出、P1-4 归档、P0-7 切主机、P1-6 环境上报、P1-1 插件桥、P0-2 ④ 审计可查 |
| D6 | "工作区文件哈希不变"（AC3） | 明确零副作用包括：不 `open`、不 `rename`、不派生 `source/` 目录 | 细化 | AC3 需要可判定，必须钉死"副作用"边界 |
| D7 | P0-3 "命令执行类工具不享受豁免：必须绑定 cwd" | 追加：`shell.exec` 只接受 `argv[]`，**不接受 shell 字符串** | 强化 | 无法静态判定的命令字符串等价于绕过闸门（J11）；`argv` 形态可做程序白名单与审计 |
| D8 | P0-2 "工具描述符缺失即注册失败" | 追加：含路径参数名但未声明 `READ_WORKSPACE`/`WRITE_WORKSPACE` → `biz.invalid_tool_descriptor` | 新增校验 | 防止"藏一个 `path` 参数绕过闸门" |
| D9 | P0-5 非法迁移"5 条" | 明确 5 条为：`IDLE→AWAITING_CONFIRM`、`IDLE→DEVELOPING_BACKEND`、`GENERATING_UI→DEVELOPING_BACKEND`、`DEVELOPING_BACKEND→GENERATING_UI`、`DEVELOPING_BACKEND→AWAITING_CONFIRM`；自迁移 `X→X` 视为幂等成功 | 细化 | AC6 需要可枚举断言 |
| D10 | P0-7 `id` 由 authority 派生 | `id = "h_" + sha256(authority).hex.slice(0,12)`；`local` 固定 `h_local`；`baseUrl` 变更 → `biz.host_id_immutable` | 细化 | 可判定、可测试、避免 host 身份漂移 |
| D11 | 路由（PRD Q5 给的形状） | 保留 `/v1/health`、`/v1/capabilities`、`/v1/rpc`、`/v1/events`；新增 `/v1/artifacts/:id/raw`、`/preview/:sid/*`、`/v1/plugins`、`/v1/plugins/:pid/:vid/*` | 新增路由 | P0-6 "产物卡可打开文件"、P0-5 预览渲染、P1-1 视图卡必须有取件与渲染入口 |
| D12 | `GET /v1/capabilities` 四段 | 四段不变（`tools/views/hosts/features`），另加 `envelope`（`contract`/`kernel`/`generatedAt`） | 增补 | 版本协商与 J7 协议漂移检测；`envelope` 不参与能力判定 |
| D13 | `prompt.send` 语义未定 | 明确"受理即返回"`{turnId, acceptedSeq}`，结果全部走 SSE | 细化 | 与 dsh `DshRpc` 受理语义一致；否则 SSE 与 HTTP 会出现两种时序 |
| D14 | P0-4 产物索引项字段 | 追加 `sha256`、`source`、`seq`、`id` | 增补 | AC5 需要"内容一致"可断言（哈希）；`id` 是取件路由的键 |
| D15 | `AUTO` 下 `CONTROL_DEVICE` 强制 ASK（Q2=是） | 保持，且明确：即使 `permissionPolicy=AUTO_APPROVE` 也强制 ASK | 细化 | 安全底线不受工具自述影响 |

---

## 附录 A · 错误码全表（四类，34 个）

| 类 | 码 | 中文文案 | 处置 | 可重试 |
|---|---|---|---|---|
| transport | `transport.bad_request` | 请求格式不合法 | 修请求 | 否 |
| transport | `transport.payload_too_large` | 请求体超过上限（8MB） | 减小载荷 | 否 |
| transport | `transport.upstream_unreachable` | 无法连接主机 | 检查网络/主机 | 是 |
| transport | `transport.timeout` | 主机响应超时 | 重试 | 是 |
| transport | `transport.stream_closed` | 事件流已断开 | 自动重连 | 是 |
| transport | `transport.token_required` | 非本机监听必须配置访问令牌 | 配置 `--token` | 否 |
| transport | `transport.port_unavailable` | 端口被占用且无可用备用端口 | 换端口 | 是 |
| biz | `biz.unknown_method` | 未知方法 | 查契约 | 否 |
| biz | `biz.invalid_args` | 参数不合法 | 修参数 | 否 |
| biz | `biz.not_found` | 目标不存在 | 刷新 | 否 |
| biz | `biz.unknown_tool` | 工具未注册 | 刷新能力清单 | 否 |
| biz | `biz.duplicate_tool` | 同名工具已注册，后注册不生效 | 改名 | 否 |
| biz | `biz.invalid_tool_descriptor` | 工具描述符不完整 | 补齐字段 | 否 |
| biz | `biz.invalid_project_name` | 项目名不合法：<原因> | 改名 | 否 |
| biz | `biz.artifact_too_large` | 产物超过单文件上限（256MB） | 分包 | 否 |
| biz | `biz.invalid_mode` | 模式不合法（应为 DENY/PLAN/ASK/AUTO） | 修参数 | 否 |
| biz | `biz.unknown_host` | 主机未注册 | 先 `host.upsert` | 否 |
| biz | `biz.host_id_immutable` | 主机标识由地址派生，不可修改 | 用新地址 | 否 |
| biz | `biz.degraded_write_forbidden` | 主机降级中，禁止写入类操作 | 恢复主机 | 是 |
| biz | `biz.engine_unavailable` | 引擎不可用 | 稍后重试 | 是 |
| biz | `biz.invalid_plugin` | 插件声明不合法 | 修声明 | 否 |
| biz | `biz.unknown_view` | 视图未声明 | 先注册 | 否 |
| biz | `biz.internal` | 内核内部错误 | 重试/报障 | 是 |
| perm | `perm.approval_not_found` | 审批请求不存在或已处理 | 刷新 | 否 |
| perm | `perm.storage_denied` | 宿主未授予存储权限 | 授权 | 否 |
| perm | `perm.host_not_authorized` | 主机凭据无效 | 重新配置 | 否 |
| perm | `perm.device_control_unavailable` | 宿主未提供设备控制能力 | 宿主开启 | 否 |
| policy | `policy.approval_required` | 该工具需要你的许可 | 用户决策 | 否 |
| policy | `policy.approval_timeout` | 审批超时（120s） | 重发调用 | 是 |
| policy | `policy.denied_by_user` | 你拒绝了本次调用 | — | 否 |
| policy | `policy.denied_by_plan` | PLAN 模式下禁止写入/执行/设备控制 | 切到 ASK | 否 |
| policy | `policy.denied_by_mode` | DENY 模式下仅允许只读 | 切模式 | 否 |
| policy | `policy.write_out_of_bounds` | 路径越界：<路径> 不在工作区内 | 改路径 | 否 |
| policy | `policy.invalid_phase_transition` | 预览阶段不可从 <from> 迁移到 <to> | — | 否 |

> 计数：transport 7 + biz 16 + perm 4 + policy 7 = 34；附录用于实现，不改变"四类"约束（无第五类）。`route-not-found` 为路由层固定字面量（沿用 dsh 桥事实），归 `transport` 语义但不占码位。
