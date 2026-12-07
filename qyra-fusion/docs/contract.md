# QyraAI 融合内核 · 契约（`qyra-contract/1`）

> 本文件是 `GET /v1/capabilities` 的**人类可读镜像**。两者必须逐项一致：
> 方法名、错误码、帧名、item 类型、限额。改契约 = 同时改本文件与实现。

## 0. 本期边界（先读这里）

本内核**不产出** APK / AAB / iOS / 鸿蒙 编译物，不复制 `dsh-Go` 与 `13-Qyaill` 源码，
不打包第二个 rootfs，不做插件市场 / 分享链接 / 论坛 / 桌宠 / 酒馆，不做多人协作与云端同步。
引擎只有确定性模拟执行器（`engine.kind = "mock"`）；`CONTROL_DEVICE` 只做**描述 + 审批 + 审计**，
执行委托给壳（Flutter / Kotlin）。

## 1. HTTP 表面

| 方法 | 路径 | 用途 | 说明 |
|---|---|---|---|
| `GET` | `/v1/health` | 健康与上游可达性 | `{ok:true,value:{kernel,contract,uptimeMs,engine:{kind,ready},hosts:{ready,degraded,disconnected}}}` |
| `GET` | `/v1/capabilities` | 能力探测（四段 + `envelope`） | 见 §3 |
| `POST` | `/v1/rpc` | 全部业务方法 | 见 §2 |
| `GET` | `/v1/events?sessionId=` | SSE 事件流 | 见 §4 |
| `GET` | `/v1/artifacts/:id/raw` | 产物取件（`?download=1` 强制附件） | 文本/图片/PDF `inline`，其余 `attachment` |
| `GET` | `/preview/:sessionId/*` | 预览（会话绑定目录内文件） | CSP 见 §6 |
| `GET` | `/v1/plugins` | 插件声明快照 | `{ok:true,value:{contributions,views}}` |
| `GET` | `/v1/plugins/:pluginId/:viewId/*` | 插件视图资源 | 限插件声明根，CSP 见 §6 |
| `GET` | `/` `/app.js` `/styles.css` `/js/*` | Web 控制台静态资源 | 根为 `public/`（CSP 同 §6） |
| `*` | 其他 | — | `404` + `{error:{code:"route-not-found",message}}` |

## 2. RPC 方法表（27 个）

信封（不可改）：

```json
// 请求
{ "type":"client-request", "rpcId":"r-7f3a", "method":"tool.invoke",
  "payload": { "args": { "sessionId":"s_1", "toolName":"fs.write",
             "args":{ "path":"demo/index.html", "content":"…" } } } }

// 成功（HTTP 200）
{ "type":"server-response", "rpcId":"r-7f3a", "result": { "ok": true, "value": { } } }

// 业务失败（HTTP 200）
{ "type":"server-response", "rpcId":"r-7f3a",
  "result": { "ok": false, "error": { "code":"policy.approval_required",
             "message":"该工具需要你的许可", "pendingId":"p_9" } } }
```

| method | `args` 字段 | `result.value` | 可能 `error.code` |
|---|---|---|---|
| `session.create` | `title?`, `hostId?`, `boundRel?`, `mode?` | `{session, mode}` | `biz.invalid_args`, `biz.unknown_host`, `biz.invalid_mode` |
| `session.list` | `hostId?`, `status?` | `{sessions:[SessionLite]}` | `biz.unknown_host` |
| `session.get` | `sessionId`, `tail?`(默认 200) | `{session, messages[], pending[], preview, artifacts[], mode}` | `biz.not_found` |
| `session.delete` | `sessionId` | `{deleted:true}` | `biz.not_found` |
| `session.export` | `sessionId` | `{bundle:{session, events[], artifacts[]}}` | `biz.not_found` |
| `prompt.send` | `sessionId`, `text`, `mode?` | `{turnId, acceptedSeq}` ★**受理即返回** | `biz.not_found`, `biz.degraded_write_forbidden`, `biz.engine_unavailable`, `biz.invalid_args`, `biz.invalid_mode` |
| `mode.set` | `sessionId`, `mode` | `{mode}` | `biz.invalid_mode`, `biz.not_found` |
| `tool.list` | `sessionId?` | `{tools:[ToolDescriptor]}` | — |
| `tool.invoke` | `sessionId`, `toolName`, `args`, `turnId?` | `{status:"ok"\|"approval_required"\|"error", callId, decision, pendingId?, result?}` | 全部 `policy.*`, `biz.unknown_tool`, `biz.invalid_args`, `biz.degraded_write_forbidden` |
| `approval.list` | `sessionId` | `{pending:[PendingApproval]}` | `biz.not_found` |
| `approval.respond` | `sessionId`, `pendingId`, `decision`(`allow_once`\|`allow_prefix`\|`deny`) | `{pendingId, decision, resumed, executed?}` ★`executed` 只在**成功路径**出现（`{status:'ok', value}`）；批准后执行失败时改为 `ok:false` + `error.extra.executed = {status:'failed', errorCode}`，且该 `callId` 必有 1 条 `tool.result(status:"failed")` 帧 | `perm.approval_not_found`, `policy.approval_timeout`, `biz.invalid_args`；**执行期失败**（批准后才暴露）：`policy.write_out_of_bounds`、`biz.invalid_args`、`biz.not_found`、`perm.*`、`biz.degraded_write_forbidden` |
| `approval.revokePrefix` | `prefix` | `{revoked:bool}` | `perm.approval_not_found` |
| `approval.listPrefixes` | — | `{prefixes:[string]}` | — |
| `preview.get` | `sessionId` | `{preview:PreviewState}` | `biz.not_found` |
| `preview.open` | `sessionId`, `path`(相对绑定目录) | `{preview}` | `policy.write_out_of_bounds`, `biz.not_found` |
| `preview.setPhase` | `sessionId`, `phase`, `reason?` | `{preview}` | `policy.invalid_phase_transition`, `biz.invalid_args` |
| `preview.setMode` | `sessionId`, `mode` | `{preview}` | `biz.invalid_mode` |
| `artifact.list` | `project?`, `sessionId?` | `{root, artifacts:[Artifact]}` | — |
| `artifact.save` | `project`, `fileName`, `contentBase64?`\|`text?`, `sessionId?` | `{artifact}` | `biz.invalid_project_name`, `biz.artifact_too_large`, `perm.storage_denied`, `biz.invalid_args` |
| `artifact.archive` | `artifactId`, `targetProject` | `{artifact}` | `biz.not_found`, `biz.invalid_project_name`, `perm.storage_denied` |
| `host.list` | — | `{hosts:[Host]}` | — |
| `host.upsert` | `label`, `baseUrl?`, `token?`, `kind`, `id?`, `capabilities?` | `{host}` | `biz.invalid_args`, `biz.host_id_immutable`。**内置 `h_local` 幂等**：重复 upsert 不改标签/类型 |
| `host.select` | `hostId` | `{host, state}` | `biz.unknown_host`（不可达**降级不抛**，返回 `state:"degraded"`） |
| `env.report` | `sessionId?`, `facts` | `{accepted:true, injectedAt}` | `biz.invalid_args` |
| `plugin.register` | `pluginId`, `contributions[]`, `views[]` | `{plugin}` | `biz.invalid_plugin` |
| `plugin.invoke` | `pluginId`, `viewId`, `action`, `args?` | `{result}` | `biz.unknown_view`, `biz.invalid_plugin` |
| `audit.list` | `sessionId?`, `kind?`, `limit?` | `{entries:[AuditEntry]}` | — |

> 计数：`session.*` 5 + `prompt.send` 1 + `mode.set` 1 + `tool.*` 2 + `approval.*` 4 +
> `preview.*` 4 + `artifact.*` 3 + `host.*` 3 + `env.report` 1 + `plugin.*` 2 + `audit.list` 1
> = **27 个方法**。以 `Object.keys(METHODS)` 为准，`test/contract.test.mjs` 有逐项漂移断言。

### 2.1 传输层规则

| 场景 | HTTP | 响应体 |
|---|---|---|
| 业务失败（含未知方法 / 未知工具 / 策略拒绝） | `200` | `{type:"server-response", rpcId, result:{ok:false, error}}` |
| 请求包畸形（非 JSON / 缺 `method`） | `400` | `{error:{code:"transport.bad_request"}}` |
| 未知路由 | `404` | `{error:{code:"route-not-found"}}` |
| 非回环监听但未配 token | 拒绝启动 | stderr `transport.token_required` |
| 载荷过大（`>8MB`） | `413` | `{error:{code:"transport.payload_too_large"}}` |
| 资源路由（`/preview/*`、`/v1/plugins/*`、`/v1/artifacts/*`）文件缺失 | `404` | `{error:{code:"biz.not_found"\|"biz.unknown_view"}}` |

## 3. `GET /v1/capabilities`（四段 + `envelope`）

`envelope` 只做版本协商，**不参与**能力判定。

```json
{ "ok": true, "value": {
  "envelope": { "contract": "qyra-contract/1", "kernel": "qyra-fusion/0.1.0",
                "generatedAt": "2026-12-07T12:00:00.000Z" },
  "tools": [ … ToolDescriptor … ],
  "views": [ { "viewId":"demo.hello", "pluginId":"demo", "title":"示例视图卡",
               "entry":"index.html", "capabilities":[], "requiresApproval":false } ],
  "hosts": [ { "id":"h_local", "label":"本机", "kind":"local", "state":"ready",
               "baseUrl":null, "authority":"127.0.0.1",
               "capabilities":{ "storageRoot":null, "deviceControl":false, "envFacts":false } } ],
  "features": {
    "modes": ["DENY","PLAN","ASK","AUTO"],
    "capabilities": [ 14 项能力词表 ],
    "itemTypes": [ 13 种 item ],
    "events": { "transport":"sse", "frames":["open","item","end","cancel","error"],
                "resume":"Last-Event-ID", "heartbeatMs":15000 },
    "preview": { "phases":["IDLE","GENERATING_UI","AWAITING_CONFIRM","DEVELOPING_BACKEND"],
                 "modes":["INTERACT","PICK","DRAW"],
                 "edges":[ { "from":"IDLE", "to":["GENERATING_UI"] }, … ],
                 "refresh":{ "strategy":"double-confirm", "pollMs":250, "debounceMs":150 } },
    "approval": { "patterns":true, "timeoutMs":120000, "rememberable":true,
                  "decisions":["allow_once","allow_prefix","deny"] },
    "hosts": { "states":["disconnected","connecting","ready","degraded"], "transitions":{…} },
    "plugins": { "contributionKinds":["view","panel","action","settings"] },
    "audit": { "kinds":["decision","invoke","approval","artifact","phase","mode","host","plugin","env"] },
    "limits": { "maxRpcBytes":8388608, "maxArtifactBytes":268435456,
                "eventBuffer":2000, "maxProjectNameLength":64 },
    "engine": { "kind":"mock", "ready":true }
  } } }
```

### 3.1 工具描述符字段

| 字段 | 类型 | 必填 | 约束 |
|---|---|---|---|
| `name` | string | ✓ | `namespace.action`，`/^[a-z][a-zA-Z0-9]*\.[a-z][a-zA-Z0-9_]*$/` |
| `description` | string | ✓ | 非空中文描述 |
| `parameters` | object | ✓ | 键为参数名，值为 `{type,required,description}` |
| `permissionPolicy` | `AUTO_APPROVE` \| `ASK` | ✓ | 只影响 `AUTO×WRITE` 一格 |
| `capabilities` | string[] | ✓ | 非空，元素 ⊆ 14 项能力词表 |

注册校验（缺失/非法一律 `biz.invalid_tool_descriptor`；同名 `biz.duplicate_tool`，首注册生效）：

- 含 9 个路径参数名之一，却未声明 `READ_WORKSPACE` / `WRITE_WORKSPACE` → 拒绝（D8，防"藏参数绕闸门"）。
- 注册表保序：`list()` 顺序 = 注册顺序。

### 3.2 能力词表（14 项）

`READ_WORKSPACE`, `WRITE_WORKSPACE`, `EXECUTE_COMMANDS`, `NETWORK_READ`, `NETWORK_WRITE`,
`READ_AGENT_CONFIG`, `MODIFY_AGENT_CONFIG`, `MODIFY_CONTAINER_ENV`, `CONTROL_DEVICE`,
`READ_DEVICE_SCREEN`, `USER_INTERACTION`, `MODIFY_SESSION_STATE`, `MODIFY_TODO_STATE`, `EXTERNAL_TOOL`

### 3.3 模式决策表（`DENY → PLAN → ASK → AUTO`）

| mode | 工具类 | `permissionPolicy` | `decision` | `code` |
|---|---|---|---|---|
| `DENY` | READ | 任意 | `ALLOW` | — |
| `DENY` | WRITE | 任意 | `DENY` | `policy.denied_by_mode` |
| `DENY` | DEVICE | 任意 | `DENY` | `policy.denied_by_mode` |
| `PLAN` | READ | 任意 | `ALLOW` | — |
| `PLAN` | WRITE | 任意 | `DENY` | `policy.denied_by_plan` |
| `PLAN` | DEVICE | 任意 | `DENY` | `policy.denied_by_plan` |
| `ASK` | READ | 任意 | `ALLOW` | — |
| `ASK` | WRITE | `AUTO_APPROVE` | `ASK` | `policy.approval_required` |
| `ASK` | WRITE | `ASK` | `ASK` | `policy.approval_required` |
| `ASK` | DEVICE | 任意 | `ASK` | `policy.approval_required` |
| `AUTO` | READ | 任意 | `ALLOW` | — |
| `AUTO` | WRITE | `AUTO_APPROVE` | `ALLOW` | — ← 全表唯一"自动放行写入"的格子 |
| `AUTO` | WRITE | `ASK` | `ASK` | `policy.approval_required` |
| `AUTO` | DEVICE | 任意 | `ASK` | `policy.approval_required` ← **强制降级，不吃 `AUTO_APPROVE`** |

工具分类：READ = 能力集 ⊆ `{READ_WORKSPACE, NETWORK_READ, READ_AGENT_CONFIG, READ_DEVICE_SCREEN, USER_INTERACTION}`；
DEVICE = 含 `CONTROL_DEVICE`（无论还含什么）；其余为 WRITE。

### 3.4 内置工具（9 个）

| 工具 | 能力 | `permissionPolicy` | 说明 |
|---|---|---|---|
| `fs.read` | `READ_WORKSPACE` | `AUTO_APPROVE` | `{path, offset?, limit?}` |
| `fs.list` | `READ_WORKSPACE` | `AUTO_APPROVE` | `{path?}` |
| `fs.write` | `WRITE_WORKSPACE` | `ASK` | `{path, content}`；落盘后发 `artifact.created` |
| `fs.edit` | `WRITE_WORKSPACE` | `ASK` | `{path, find, replace}` |
| `shell.exec` | `EXECUTE_COMMANDS`, `WRITE_WORKSPACE` | `ASK` | `{argv[], cwd?, timeoutMs?}`——**只收 argv，不收 shell 字符串** |
| `search.grep` | `READ_WORKSPACE` | `AUTO_APPROVE` | `{pattern, path?, limit?}` |
| `todo.write` | `MODIFY_TODO_STATE` | `ASK` | `{items[]}` |
| `device.screen` | `READ_DEVICE_SCREEN` | `AUTO_APPROVE` | `{format?}`；本期无执行，委托壳 |
| `device.tap` | `CONTROL_DEVICE` | `ASK` | `{x, y}`；本期无执行，返回 `perm.device_control_unavailable` |

## 4. 事件帧与 `seq`

```
id: 41
event: item
data: {"seq":41,"sessionId":"s_1","turnId":"t_3","type":"tool.result","payload":{…},"at":"…"}

event: open
retry: 2000
data: {"sessionId":"s_1","resumeFrom":41,"snapshot":{…}}
```

| 帧 | 持久化 | 带 `id:` | 触发时机 | `payload` 关键字段 |
|---|---|---|---|---|
| `open` | 否（瞬时） | **不带** | 每次建立/重建连接的第一帧 | `sessionId`, `resumeFrom`, `snapshot{session,messages[],pending[],preview,artifacts[],mode}` |
| `item` | 是 | `seq` | 任意增量 | `seq`, `type`, `payload` |
| `end` | 是 | `seq` | 回合结束 | `turnId`, `reason`(`done`\|`denied`\|`error`) |
| `cancel` | 是 | `seq` | 回合被取消 | `turnId`, `reason` |
| `error` | 是 | `seq` | 回合级错误（非致命） | `code`, `message`, `retryable` |

### 4.1 13 种 `item.type`（闭集）

| type | payload |
|---|---|
| `message.created` | `messageId`, `role`, `text`, `at` |
| `message.delta` | `messageId`, `chunk`, `revision` |
| `message.completed` | `messageId`, `revision`, `usage?` |
| `tool.call` | `ToolCallRecord`（`decision` 已填，`argsPreview` 脱敏；`ASK` 时 `pendingId` **已填**——先建 pending 再发帧） |
| `tool.result` | `callId`, `status`(`ok`\|`failed`\|`denied`), `summary`, `errorCode?`, `durationMs` |
| `approval.requested` | `PendingApproval`（`argsPreview` 脱敏） |
| `approval.resolved` | `pendingId`, `decision`, `by`(`user`\|`timeout`) |
| `artifact.created` | `Artifact`（`seq` = 本帧自己的 `seq`） |
| `preview.phase` | `from`, `to`, `reason` |
| `preview.mode` | `from`, `to` |
| `preview.refresh` | `path`, `entry`, `reason`(`watcher`\|`manual`), `merged` |
| `host.state` | `hostId`, `from`, `to`, `detail?` |
| `plugin.view` | `viewId`/`pluginId`/`data` |

### 4.2 `seq` 三条硬规则

1. 每会话单调、无空洞、从 1 开始；由 `bus.append()` 在同一临界区分配，**先落 `events.jsonl` 再投递**。
2. `Last-Event-ID: N` ⇒ 只重放 `seq > N`；内存环形缓冲（2000）覆盖近期，`N` 早于下界时回落到 JSONL 顺序扫描。
3. `open` 帧不带 `id:`，不推进客户端游标；客户端投影是以 `seq` 为键的 ADD-only map（重发也幂等）。

**终态不变量**：每个 `tool.call` 必须恰好收到 1 条 `tool.result`（`ok` / `failed` / `denied`）。
批准后执行失败（闸门拒绝、参数非法、执行期异常）同样必须发 `tool.result(status:"failed")`，
不得只靠 RPC 返回值表达——否则控制台工具卡会永远停在「等待许可」。

**全局状态帧的投递面**：`host.state` / `plugin.view` 不是会话私有事实，只**扇出到已存在的真实会话**
（各自分配本会话 `seq`）；不存在"主机/插件伪会话"，`/v1/events` 也只接受真实 `sessionId`。

## 5. 错误码（34 个，四类，无第五类）

| 类 | 码 | 中文文案 | 可重试 |
|---|---|---|---|
| transport | `transport.bad_request` | 请求格式不合法 | 否 |
| transport | `transport.payload_too_large` | 请求体超过上限（8MB） | 否 |
| transport | `transport.upstream_unreachable` | 无法连接主机 | 是 |
| transport | `transport.timeout` | 主机响应超时 | 是 |
| transport | `transport.stream_closed` | 事件流已断开 | 是 |
| transport | `transport.token_required` | 非本机监听必须配置访问令牌 | 否 |
| transport | `transport.port_unavailable` | 端口被占用且无可用备用端口 | 是 |
| biz | `biz.unknown_method` | 未知方法 | 否 |
| biz | `biz.invalid_args` | 参数不合法 | 否 |
| biz | `biz.not_found` | 目标不存在 | 否 |
| biz | `biz.unknown_tool` | 工具未注册 | 否 |
| biz | `biz.duplicate_tool` | 同名工具已注册，后注册不生效 | 否 |
| biz | `biz.invalid_tool_descriptor` | 工具描述符不完整 | 否 |
| biz | `biz.invalid_project_name` | 项目名不合法：<原因> | 否 |
| biz | `biz.artifact_too_large` | 产物超过单文件上限（256MB） | 否 |
| biz | `biz.invalid_mode` | 模式不合法（应为 DENY/PLAN/ASK/AUTO） | 否 |
| biz | `biz.unknown_host` | 主机未注册 | 否 |
| biz | `biz.host_id_immutable` | 主机标识由地址派生，不可修改 | 否 |
| biz | `biz.degraded_write_forbidden` | 主机降级中，禁止写入类操作 | 是 |
| biz | `biz.engine_unavailable` | 引擎不可用 | 是 |
| biz | `biz.invalid_plugin` | 插件声明不合法 | 否 |
| biz | `biz.unknown_view` | 视图未声明 | 否 |
| biz | `biz.internal` | 内核内部错误 | 是 |
| perm | `perm.approval_not_found` | 审批请求不存在或已处理 | 否 |
| perm | `perm.storage_denied` | 宿主未授予存储权限 | 否 |
| perm | `perm.host_not_authorized` | 主机凭据无效 | 否 |
| perm | `perm.device_control_unavailable` | 宿主未提供设备控制能力 | 否 |
| policy | `policy.approval_required` | 该工具需要你的许可 | 否 |
| policy | `policy.approval_timeout` | 审批超时（120s） | 是 |
| policy | `policy.denied_by_user` | 你拒绝了本次调用 | 否 |
| policy | `policy.denied_by_plan` | PLAN 模式下禁止写入/执行/设备控制 | 否 |
| policy | `policy.denied_by_mode` | DENY 模式下仅允许只读 | 否 |
| policy | `policy.write_out_of_bounds` | 路径越界：<路径> 不在工作区内 | 否 |
| policy | `policy.invalid_phase_transition` | 预览阶段不可从 <from> 迁移到 <to> | 否 |

> `route-not-found` 是路由层固定字面量（归 transport 语义，不占码位）。

## 6. CSP 与限额

| 路径 | 根 | CSP |
|---|---|---|
| `/` `/assets/*` `/js/*` | `public/` | `default-src 'self'; connect-src 'self'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; script-src 'self'; object-src 'none'; base-uri 'none'; form-action 'none'` |
| `/preview/:sid/*` | 会话绑定目录 | `default-src 'self' data: blob:; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'none'; frame-src 'none'; object-src 'none'; base-uri 'none'; form-action 'none'` |
| `/v1/plugins/:pid/:vid/*` | `dataRoot/plugins/<pid>/<vid>/` | 同预览，但 `script-src 'self'`（**不允许** inline） |
| `/v1/artifacts/:id/raw` | 产物索引项 `path` | `Content-Disposition` 按 `typeLabel`；`X-Content-Type-Options: nosniff` |

**预览 CSP 不含任何远程来源**（`grep "http" /preview` 必为空）：生成页面的 CDN 字体/图片不显示是本期已知取舍。

| 限额 | 值 |
|---|---|
| `maxRpcBytes` | 8 MB（超限 413） |
| `maxArtifactBytes` | 256 MB |
| `eventBuffer`（每会话环形缓冲） | 2000 帧 |
| 审批超时 | 120 s（超时 → `policy.approval_timeout`，`by:"timeout"`） |
| 预览轮询 / debounce | 250 ms / 150 ms（`--poll-ms`、`--debounce-ms` 可调） |
| SSE 心跳 | 15 s（注释行，不占 `seq`） |
| 项目名上限 | 64 字符 |

## 7. 路径闸门（无豁免）

- 9 个参数名：`path` `file` `dir` `source` `target` `root` `cwd` `workdir` `destination`
  —— 只要出现在工具参数里，就必须 `realpath` 后 `isInside(workspaceRoot)`，越界码 `policy.write_out_of_bounds`。
- `EXECUTE_COMMANDS` **不是例外**：`shell.exec` 强制 `cwd` 且只接受 `argv[]`（白名单见 `pathGate.mjs`）。
- `/root/workspace/<rel>` 与 `~/<rel>` 归一化到工作区根；相对路径相对"会话绑定目录"。

## 8. 磁盘布局

```
<dataRoot>/
├─ kernel.json                  {contract, kernel, createdAt, schema:1}
├─ hosts.json                   Host[]（含 token，永远不外发）
├─ sessions.index.json          SessionLite[]（派生缓存，可重建）
├─ sessions/<sessionId>/
│  ├─ session.json              Session 快照（含 lastSeq，原子写）
│  ├─ events.jsonl              ★ 唯一真值：全部持久帧
│  ├─ messages.jsonl            派生投影（可重建）
│  └─ approvals.json            前缀记忆（pending 不持久化）
├─ audit/<YYYY-MM-DD>.jsonl     审计
├─ plugins/<pluginId>/<viewId>/ 视图资源
└─ artifacts/                   产物根（--artifacts-root 可覆盖）
   ├─ index.json                派生缓存，可重建
   ├─ <project>/…               产物直放项目层
   └─ <project>/source/…        源码类扩展名单列
```
