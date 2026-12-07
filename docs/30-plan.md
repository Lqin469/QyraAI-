# 30 · 实施计划（QyraAI 内核 PoC）

> 依据：`docs/20-architecture.md`（模块与契约定稿）、`docs/11-prd.md`（P0-1…P0-8 / AC1–AC8）。
> 目标目录：`QyraAI/qyra-fusion/`。**不写移动端产物**，不改 `13-Qyaill` / `dsh-Go`。
> 顺序即实现顺序：**T1 → T2 → T3 → T4（可与 T3 并行）→ T5**。
> 每条判据都是**可直接执行的命令**；`T5` 结束即 AC1–AC8 全部可判定。

---

## 0. 阶段总览

| 阶段 | 名称 | 覆盖任务 | 交付里程碑 | 退出判据（一句话） |
|---|---|---|---|---|
| **P-A** | 骨架与契约 | T1 | 服务能起、`/v1/rpc` 能回包、SSE 能推能续传 | `node bin/qyra.mjs` 起来后 `curl /v1/health` 有值，`Last-Event-ID` 不重发 |
| **P-B** | 工具 / 审批 / 路径 | T2 | 12 组模式判定 + 9 参数名闸门 + 审计 | `node --test test/policy.test.mjs test/pathGate.test.mjs` 全绿 |
| **P-C** | 产物 / 预览 / 主机 / 插件桥 / 引擎 | T3 | 落盘即出事件、阶段机可拒、双次确认生效 | `node --test test/artifacts.test.mjs test/preview.test.mjs` 全绿 |
| **P-D** | 控制台与联调 | T4 + T5 | 三栏控制台可用，AC1–AC8 逐条有断言 | `node --test` 全绿 + 手工 AC7 清单全过 |

```
P-A(T1) ──┬─→ P-B(T2) ──┬─→ P-C(T3) ──→ P-D(T5 联调)
          │             └─→ P-D(T4 控制台)   ↑
          └───────────────────────────────┘  （T4 只依赖 T1+T2）
```

---

## 1. 阶段明细

### P-A · 骨架与契约（T1）

| 项 | 内容 |
|---|---|
| **目标** | 一个能启动、能应答、能推事件、能续传、能正确分错的服务骨架；全部业务方法先返回 `biz.unknown_method` 以外的"桩已验证"状态 |
| **涉及文件** | `package.json`、`bin/qyra.mjs`、`src/config.mjs`、`src/core/errors.mjs`、`src/core/bus.mjs`、`src/store/atomic.mjs`、`src/store/repos.mjs`、`src/http/server.mjs`、`src/http/sse.mjs`、`src/kernel/rpc.mjs`、`test/contract.test.mjs` |
| **完成判据** | ① `node -e "JSON.parse(require('fs').readFileSync('qyra-fusion/package.json'))"` 且 `package.json` 无 `dependencies`/`devDependencies`<br/>② `node bin/qyra.mjs --port 4317 --data ./.tmp-data` 打印 `qyra listening on http://127.0.0.1:4317`<br/>③ `curl -s localhost:4317/v1/health` → `{"ok":true,...}`<br/>④ `curl -s localhost:4317/v1/capabilities` → 含 `tools`/`views`/`hosts`/`features` 四键<br/>⑤ `curl -s -XPOST localhost:4317/v1/rpc -d '{"type":"client-request","rpcId":"x","method":"nope","payload":{"args":{}}}' -i` → `HTTP/1.1 200` 且 `result.ok=false`、`error.code="biz.unknown_method"`、`rpcId="x"`<br/>⑥ `curl -s -i localhost:4317/nope` → `404` + `{"error":{"code":"route-not-found"}}`<br/>⑦ `node --test test/contract.test.mjs` 全绿 |
| **风险** | 端口探测（4317 起 +1 递增 10 次）与 SSE 首帧顺序；`open` 帧不带 `id:`（D4）必须一次写对，否则 T5 的续传测试会返工 |

### P-B · 工具 / 审批 / 路径（T2）

| 项 | 内容 |
|---|---|
| **目标** | 三个纯逻辑内核可独立单测：工具注册表、模式决策表 + 审批引擎、路径闸门；并接上审计 |
| **涉及文件** | `src/kernel/tools.mjs`、`src/kernel/policy.mjs`、`src/kernel/pathGate.mjs`、`src/kernel/workspace.mjs`、`src/kernel/audit.mjs`、`test/policy.test.mjs`、`test/pathGate.test.mjs`、`test/tools.test.mjs` |
| **完成判据** | ① `node --test test/policy.test.mjs` 12 组（4 模式 × 3 类工具）全绿，且断言 `decide()` 是纯函数（同输入两次结果深相等）<br/>② `node --test test/pathGate.test.mjs` 9 个参数名各 1 条越界样例全被拒且码为 `policy.write_out_of_bounds`；`cwd` 越界同码<br/>③ `node --test test/tools.test.mjs` 覆盖：缺字段 → `biz.invalid_tool_descriptor`；同名 → `biz.duplicate_tool` 且首注册生效；保序（`list()` 顺序 = 注册顺序）<br/>④ `ASK` 挂起期间目标文件 `sha256` 与目录 `mtime` 完全不变（test 内断言）<br/>⑤ 每次判定在 `data/audit/*.jsonl` 产生一行，含 `toolName/mode/decision/code/pendingId` 五字段 |
| **风险** | 路径归一化（`~`、`/root/workspace`、相对、绝对、`..`、符号链接）是本期最易漏的一处；建议**先写 9 条用例再写实现**（测试先行） |

### P-C · 产物 / 预览 / 主机 / 插件桥 / 引擎（T3）

| 项 | 内容 |
|---|---|
| **目标** | 产物闭环（校验/去重/标签/索引/事件）、预览闭环（阶段机/模式/双次确认/合并刷新）、主机四态、插件声明与调用、确定性模拟引擎跑通一整轮 |
| **涉及文件** | `src/kernel/artifacts.mjs`、`src/kernel/preview.mjs`、`src/kernel/hosts.mjs`、`src/kernel/plugins.mjs`、`src/engine/adapter.mjs`、`src/engine/mock.mjs`、`test/artifacts.test.mjs`、`test/preview.test.mjs` |
| **完成判据** | ① `node --test test/artifacts.test.mjs`：同字节流保存 3 次 → 3 个文件且 `sha256` 相同、名字为 `a.apk`/`a_1.apk`/`a_2.apk`；6 条非法项目名各返回对应中文原因；`typeLabel` 8 类全覆盖；`artifact.created` 在 `save()` 返回前已入 `events.jsonl`<br/>② `node --test test/preview.test.mjs`：5 条非法迁移全拒且 `phase` 不变；`X→X` 幂等成功且不发事件；半写（先写一半等 1 个 poll、再写余下）只触发 1 次 `preview.refresh`；100ms 内连续写 8 次 → `preview.refresh` 次数 ∈ [1,2] 且 ≠ 8<br/>③ 主机：不可达 → `state=degraded`；`degraded` 下 `tool.invoke` 写类工具返回 `biz.degraded_write_forbidden`<br/>④ 插件：未声明的 `viewId` → `biz.unknown_view`；`GET /v1/plugins` 的 `views` 与 `capabilities.views` 一致<br/>⑤ `node bin/qyra.mjs` 后 `tool.invoke` 调 `engine` 驱动的完整回合（mock）：出现 `message.delta`→`tool.call`→`approval.requested`→`approval.resolved`→`artifact.created`→`preview.refresh`→`end` 全序列 |
| **风险** | ① 预览轮询在测试里必须用 `--poll-ms 10` + 注入假时钟，否则测试极慢且不稳；② 产物根默认 `dataRoot/artifacts` 与"宿主上报根"的优先级必须一次定清（上报优先、缺省回落），否则 T5 的 AC5 会与 AC7 冲突 |

### P-D · 控制台与联调（T4 + T5）

| 项 | 内容 |
|---|---|
| **目标** | 三栏控制台可操作；AC1–AC8 全部有可执行断言；契约文档落地 |
| **涉及文件** | `public/index.html`、`public/styles.css`、`public/app.js`、`public/js/sse-client.js`、`public/js/render.js`、`test/e2e.test.mjs`、`test/ac8.test.mjs`、`README.md`、`docs/contract.md` |
| **完成判据** | ① `node --test` 全绿（含 `test/e2e.test.mjs` 起真实服务）<br/>② 手工清单（AC7）：流式增量不刷新页面可见；`ASK` 弹层出现且"允许一次/拒绝"分别产生 `approval.resolved` 与 `policy.denied_by_user`；产物卡"打开"返回 200 + 正确 MIME；断网 3s 后状态点变红并能重连恢复<br/>③ `docs/contract.md` 与 `GET /v1/capabilities` 的方法名/码/帧名逐项对照一致（写一个 `test/contract-drift.test.mjs` 或人工核对清单）<br/>④ `test/ac8.test.mjs` 对 `13-Qyaill` / `dsh-Go` 做哈希快照对比，零差异 |
| **风险** | 控制台是唯一"无法被单测全覆盖"的部分；把可测部分（SSE 客户端解析、seq 去重、模式胶囊状态）抽到 `public/js/*.js` 纯函数，用 `test/console.test.mjs` 覆盖，DOM 部分只留手工 AC7 |

---

## 2. 有序任务列表（T1…T5）

> 硬约束：**5 个任务**（不拆到单文件），每任务 ≥3 个文件；依赖关系见每条 `依赖`。
> 每任务内部的子步骤按顺序执行，`S` 编号供工程师跟踪进度。

### T1 · 项目基础设施与契约骨架（P0-1 / P0-8 部分）

| 项 | 内容 |
|---|---|
| **做什么** | 建 `qyra-fusion/` 骨架：`package.json`（零依赖、`type:module`、`bin`、`test` 脚本）、入口 `bin/qyra.mjs`（参数解析 → 端口探测 → 装配 → 打印 URL）、配置与安全门（回环默认 / 非回环强制 token）、错误码表与信封工具、原子写与 JSONL、事件总线（`seq` 分配 + 环形缓冲 + `Last-Event-ID` 回放 + SSE 编码）、HTTP 服务与路由表（`/v1/health`、`/v1/capabilities`、`/v1/rpc`、`/v1/events`、`/`、404）、RPC 分发器（`rpcId` 回传、未知方法 `biz.unknown_method`）、五个仓库的最小实现（能落盘/读回）。<br/>子步骤：`S1` package.json + config + errors；`S2` atomic + repos；`S3` bus（先写 6 条 seq 单测）；`S4` server 路由 + sse 挂载；`S5` rpc 分发器 + 方法桩；`S6` `test/contract.test.mjs`（rpcId / 未知方法 / 未知路由 / SSE 首帧 open 无 id / seq 严格递增） |
| **改哪些文件** | `package.json`、`bin/qyra.mjs`、`src/config.mjs`、`src/core/errors.mjs`、`src/core/bus.mjs`、`src/store/atomic.mjs`、`src/store/repos.mjs`、`src/kernel/rpc.mjs`、`src/http/server.mjs`、`src/http/sse.mjs`、`test/contract.test.mjs` |
| **依赖** | 无 |
| **完成判据** | 见 P-A 的 ①–⑦；额外：`node --test test/contract.test.mjs` 中"SSE 首帧 `open` 不带 `id:`"与"`Last-Event-ID: N` 只回 `seq>N`"两条用例单独可见并通过 |

### T2 · 工具注册表 + 模式审批 + 路径闸门 + 审计（P0-2 / P0-3）

| 项 | 内容 |
|---|---|
| **做什么** | 工具能力词表与描述符校验、保序注册表、内置工具 6 个（`fs.read`/`fs.list`/`fs.write`/`shell.exec`/`artifact.save`/`preview.setPhase`）；模式决策表纯函数（`DENY→PLAN→ASK→AUTO`）；审批引擎（pending 表、`allow_once`/`allow_prefix`/`deny`、120s 超时、前缀记忆与撤销）；工作区服务（根、绑定、容器路径双向、`realpath` 越界判定、会话锁）；路径闸门（9 参数名、越界码、命令 `cwd` 强制 + `argv[]` 白名单）；审计日志七类。 |
| **做什么（子步骤）** | `S1` workspace（先写 `toAbs/toContainer/isInside` 单测）；`S2` pathGate（9 条越界用例先行）；`S3` policy `decide()` 纯函数 + 12 组表驱动测试；`S4` ApprovalEngine（超时用注入时钟）；`S5` tools 注册表 + 描述符校验 + `createBuiltinTools`；`S6` audit；`S7` 接到 `tool.invoke` 主链路（判定→审计→挂起/放行→闸门→执行→结果） |
| **改哪些文件** | `src/kernel/tools.mjs`、`src/kernel/policy.mjs`、`src/kernel/pathGate.mjs`、`src/kernel/workspace.mjs`、`src/kernel/audit.mjs`、`src/kernel/rpc.mjs`（补方法体）、`test/policy.test.mjs`、`test/pathGate.test.mjs`、`test/tools.test.mjs` |
| **依赖** | T1 |
| **完成判据** | 见 P-B 的 ①–⑤；额外：`node --test test/policy.test.mjs test/pathGate.test.mjs test/tools.test.mjs` 一次性全绿；`grep -c "policy.write_out_of_bounds" src/kernel/pathGate.mjs` ≥ 2（写越界 + cwd 越界两条分支都命中该码） |

### T3 · 产物 + 预览 + 主机 + 插件桥 + 引擎适配器（P0-4 / P0-5 / P0-7 / P1-1 形状）

| 项 | 内容 |
|---|---|
| **做什么** | 产物存储（项目名校验中文原因、重名 `_1/_2`、8 类类型标签、索引可重建、`sha256`、`artifact.created`、归档）；预览控制器（4 阶段合法边表、`mode` 事件、`preview.open`、入口解析、双次确认轮询、debounce 合并、`preview.refresh`）；主机服务（authority 派生 ID、四态状态机、`degraded` 写禁、探测超时）；插件桥（注册/声明/调用/资源沙盒路径解析）；引擎适配器接口 + 确定性 `MockEngine`（两套脚本：A 普通写文件、B 含 `CONTROL_DEVICE` 工具以验证强制 ASK）；取件路由 `/v1/artifacts/:id/raw` 与预览路由 `/preview/:sid/*`。 |
| **做什么（子步骤）** | `S1` artifacts（命名 → 标签 → 索引 → 事件）；`S2` hosts（派生 ID + 状态机）；`S3` preview 阶段机（先写 5 条非法迁移）；`S4` FileWatcher（注入时钟 + `--poll-ms`）；`S5` adapter + mock 脚本；`S6` plugins；`S7` server 补 raw/preview/plugins 路由 + CSP |
| **改哪些文件** | `src/kernel/artifacts.mjs`、`src/kernel/preview.mjs`、`src/kernel/hosts.mjs`、`src/kernel/plugins.mjs`、`src/engine/adapter.mjs`、`src/engine/mock.mjs`、`src/http/server.mjs`（补路由）、`test/artifacts.test.mjs`、`test/preview.test.mjs` |
| **依赖** | T2 |
| **完成判据** | 见 P-C 的 ①–⑤；额外：`node --test test/artifacts.test.mjs test/preview.test.mjs` 全绿；`curl -sI localhost:4317/preview/<sid>/index.html` 含 `content-security-policy` 且**不含** `http://` 或 `https://`（Q4 默认禁远程） |

### T4 · Web 控制台（P0-6）

| 项 | 内容 |
|---|---|
| **做什么** | 三栏布局与视觉 token（中性、系统字体、无图片）；SSE 客户端（`Last-Event-ID` 自动、`open` 快照覆盖、以 `seq` 为键的 ADD-only 投影、断线重连与状态点）；渲染层（用户/助手流式消息、工具卡含能力标签+判定+耗时、产物卡含类型标签+大小+路径+打开、审批弹层含 `argsPreview`+允许一次/记住前缀/拒绝、危险能力警示条）；顶部（四档模式胶囊、主机下拉+状态色点、重连按钮）；预览面板（`phase` 徽标、`INTERACT/PICK/DRAW` 三态、iframe `?v=seq` 刷新）；空态与降级横幅（`degraded` 禁写、产物根降级常显真实路径）。<br/>子步骤：`S1` index.html 骨架 + styles.css token；`S2` `sse-client.js` + `render.js` 纯函数（可单测）；`S3` 接线 event 分派；`S4` 审批与模式交互；`S5` 产物/预览面板；`S6` 降级与空态 |
| **改哪些文件** | `public/index.html`、`public/styles.css`、`public/app.js`、`public/js/sse-client.js`、`public/js/render.js`、`test/console.test.mjs` |
| **依赖** | T1（契约）、T2（错误码与审批字段）——**不依赖 T3**，可并行 |
| **完成判据** | ① `node --test test/console.test.mjs` 全绿（覆盖：SSE 帧解析、`seq` 去重、`open` 不推进游标、`decision`→卡片文案映射、降级时写按钮禁用）<br/>② 手工 AC7 四条全过（见第 4 节）<br/>③ `grep -rn "http://\|https://" public/` 仅出现在注释与 `EventSource` 相对路径说明中（无外链资源） |

### T5 · 联调、契约文档与验收（P0-8 / AC1–AC8）

| 项 | 内容 |
|---|---|
| **做什么** | 端到端集成测试（起真实服务、真 SSE）：完整回合、`Last-Event-ID` 续传不重复、`ASK` 零副作用、`degraded` 写禁、产物取件、预览刷新合并；契约文档（路由表/方法表/34 个错误码/5 种帧/13 种 item 类型/工具描述符字段/CSP/限额）；`README.md`（启动、离线自测、目录说明、边界声明）；AC8 快照核对；把 PRD 6.1"本期不做"写进 README 的"边界"章节。 |
| **做什么（子步骤）** | `S1` `test/e2e.test.mjs`（`fetch` + 手搓 `EventSource` 读流）；`S2` 续传与断线用例；`S3` `test/ac8.test.mjs`（对两项目目录做 mtime+size 快照，比对）；`S4` `docs/contract.md`；`S5` README；`S6` 全量 `node --test` + 手工 AC7 记录 |
| **改哪些文件** | `test/e2e.test.mjs`、`test/ac8.test.mjs`、`docs/contract.md`、`README.md`、`src/http/server.mjs`（仅修联调缺陷） |
| **依赖** | T3、T4 |
| **完成判据** | ① `cd qyra-fusion && node --test` 全绿（7 个测试文件）<br/>② `node --test test/e2e.test.mjs` 中断言：续传后收到的 `seq` 集合 = `{N+1..M}`，且与断开前接收集合**交集为空**<br/>③ `node --test test/ac8.test.mjs` 通过（两项目零改动）<br/>④ `docs/contract.md` 与 `capabilities` 一致（方法名逐项、错误码逐项）<br/>⑤ 拔网线（或 `--offline`）后 `node bin/qyra.mjs` 能起、`/v1/health` 正常 → AC1 |

---

## 3. 测试验证要点（AC1–AC8 断言清单）

| AC | 断言什么（具体） | 测试文件 | 类型 | 备注 |
|---|---|---|---|---|
| **AC1** | ① `package.json` 解析后 `dependencies` 与 `devDependencies` 键均不存在；② `src/`/`bin/` 下无 `from "` 非 `node:` 且非相对路径的 import；③ 起服务（`--port 0` 取随机端口）后 `GET /v1/health` → `200` + `ok:true` + `value.contract==="qyra-contract/1"`；④ `node --test` 退出码 0 | `test/contract.test.mjs` | **集成**（③） | ③ 必须起服务；①② 纯静态断言 |
| **AC2** | 表驱动覆盖 `20-architecture.md` §3.7 的 14 行判定表（压缩后 = 4 模式 × 3 工具类 = 12 个格子）；逐行断言 `decision` 与 `code`；断言去重后 12 个 `(mode, cls)` 组合**全部被覆盖**（用 Set 计数断言，缺一即失败）；断言 `AUTO×DEVICE` 在 `permissionPolicy=AUTO_APPROVE` 下仍为 `ASK`（D15）；每组断言 `audit.list()` 新增 1 条且含 `toolName/mode/decision/code`；另断言 `decide()` 纯函数性（同输入两次 `deepEqual`） | `test/policy.test.mjs` | 纯单元（`decide` 表）+ **集成**（审计落盘 1 组） | 12 个格子是硬要求，缺一格即 AC2 不成立 |
| **AC3** | `ASK` 下 `tool.invoke{fs.write}` → 返回 `approval_required` + `pendingId`；随后断言：目标文件 `sha256` 不变、目录 `readdir` 不变、**未产生 `source/` 子目录**、`events.jsonl` 中无 `artifact.created`；`approval.respond{deny}` → `policy.denied_by_user` 且仍无副作用；`approval.respond{allow_once}` → 文件出现且 `sha256` 匹配 | `test/e2e.test.mjs` | **集成** | 零副作用必须对比"调用前后快照"，不能只断言返回码 |
| **AC4** | 对 `path/file/dir/source/target/root/cwd/workdir/destination` 各 1 条越界样例（`../../etc/passwd` 与 `<ws>/../outside` 交替使用），断言 `code === "policy.write_out_of_bounds"`；另 1 条 `shell.exec{argv:["ls"],cwd:"/etc"}` → 同码；再 1 条合法相对路径 → `status:"ok"` 且文件落在绑定目录内 | `test/pathGate.test.mjs` | 纯单元（闸门）+ **集成**（1 条 `tool.invoke` 真落盘） | 9+2+1 = 12 条用例 |
| **AC5** | ① 同字节流 `artifact.save` 3 次 → 3 个文件、名字 `a.apk`/`a_1.apk`/`a_2.apk`、三者 `sha256` 相等；② 6 条非法项目名（空/65 字符/含 `/`/含 `..`/以 `.` 开头/以 `.` 结尾）→ `biz.invalid_project_name` + `message` 含中文原因；③ 8 类 `typeLabel`：`a.apk→APK`、`a.aab→AAB`、`a.jar→JAR`、`a.zip→ZIP`、`a.txt→TXT`、`a.pdf→PDF`、`a.png→图片`、`a.bin→文件`；④ 索引项 10 字段齐全（`id/project/fileName/extension/mime/typeLabel/sizeBytes/lastModified/path/uri/sha256`）；⑤ `save()` **同步返回前** `artifact.created` 已在 `events.jsonl`；⑥ `GET /v1/artifacts/:id/raw` → `200` + `content-type` 与 `mime` 一致 | `test/artifacts.test.mjs` + `test/e2e.test.mjs`（⑥） | 单元（①–⑤）+ **集成**（⑥） | ⑤ 用"读 `events.jsonl` 末行"判定，不用等 SSE |
| **AC6** | ① 5 条非法迁移（`IDLE→AWAITING_CONFIRM`、`IDLE→DEVELOPING_BACKEND`、`GENERATING_UI→DEVELOPING_BACKEND`、`DEVELOPING_BACKEND→GENERATING_UI`、`DEVELOPING_BACKEND→AWAITING_CONFIRM`）各返回 `policy.invalid_phase_transition` 且 `phase` 等于迁移前值；② 自迁移 `X→X` 成功且**不产生** `preview.phase` 事件；③ 半写：写入一半 → 等 ≥1 个 poll → 写余下 → 断言 `preview.refresh` 只出现 1 次且发生在写完之后；④ 连续写：100ms 内 8 次写 → `preview.refresh` 次数 `>=1 && <=2`；⑤ 7 条合法迁移逐条通过 | `test/preview.test.mjs` | 纯单元（状态机）+ **集成**（③④ 用假时钟 + `--poll-ms 10`） | ③④ 必须注入时钟，否则不可判定 |
| **AC7** | 手工清单（浏览器）：<br/>① 不刷新页面，助手消息逐字出现；<br/>② `ASK` 弹层出现、显示工具名/能力/摘要/参数预览；点"允许一次" → 工具卡变 `ok`；点"拒绝" → 工具卡显示 `policy.denied_by_user`；<br/>③ 产物卡"打开"新标签能显示文件；<br/>④ 主机切到不可达 → 状态点变橙 + 顶部横幅 + 写类按钮禁用；点"重连"恢复绿；<br/>⑤ 断网 3s：状态点变红，恢复后消息不重复不丢 | 手工（`test/console.test.mjs` 覆盖纯函数部分） | **人工** | 逐条记录截图/文字结论；纯函数部分（seq 去重、文案映射、禁用态）进 `console.test.mjs` |
| **AC8** | 对 `13-Qyaill` 与 `dsh-Go` 目录递归收集 `(相对路径, size, mtimeMs)` 快照，与 `test/fixtures/ref-snapshot.json` 比对，`deepEqual`；若 `dsh-Go` 无本地副本则断言 `_ref/dsh-Go` 为空且 skip 并显式打印 skip 原因 | `test/ac8.test.mjs` | 纯单元 | 快照文件在 T1 末尾生成（实现前先拍），避免"实现后拍"失去意义 |

**测试分布小结**：

| 文件 | 用例数（目标） | 类型 |
|---|---|---|
| `test/contract.test.mjs` | ≥10 | 静态 + 集成 |
| `test/policy.test.mjs` | ≥16 | 单元 + 1 集成 |
| `test/pathGate.test.mjs` | ≥12 | 单元 |
| `test/tools.test.mjs` | ≥8 | 单元 |
| `test/artifacts.test.mjs` | ≥14 | 单元 |
| `test/preview.test.mjs` | ≥14 | 单元 + 假时钟 |
| `test/console.test.mjs` | ≥8 | 单元 |
| `test/e2e.test.mjs` | ≥8 | **集成（起服务）** |
| `test/ac8.test.mjs` | 1 | 单元（快照） |

**必须用集成测试（起真实服务）而非纯单元的 4 处**：AC1③、AC3（零副作用 + `allow_once` 后生效）、AC5⑥（raw 取件）、AC7⑤（断线恢复）。其余可纯单元。

---

## 4. 本期不做（延续 PRD 6.1）

| # | 不做 | 边界声明写在哪 |
|---|---|---|
| 1 | 不产出 APK / AAB / iOS / 鸿蒙 编译物 | `README.md`「边界」+ `docs/contract.md` 首段 |
| 2 | 不复制 `dsh-Go` / `Aiqyll` 源码；不引入 Deepy/鲸娘/Logo/品牌字体 | `README.md`「许可」；`grep` 守卫（AC1②） |
| 3 | 不做第二个 rootfs（不打包 PRoot / Node 运行时） | `README.md`「边界」 |
| 4 | 不做插件市场 / 分享链接 / 论坛 / 桌宠 / 酒馆 | `README.md`「边界」；`plugins.mjs` 只留注册与调用形状 |
| 5 | 不做 `targetSdk` 迁移（28 → 30+），不改存储权限模型 | `README.md`「边界」；内核不硬编码 Android 路径 |
| 6 | 不自建模型接入层（`engine/mock.mjs` 之外无模型客户端） | `engine/adapter.mjs` 注释 |
| 7 | 不做多人协作 / 云端同步 | `README.md`「边界」 |
| 8 | 不做真实 DSH 对接（27 个 `*_api` extension 不实现） | `engine/adapter.mjs` 注释 + `capabilities.features.engine` 报 `kind:"mock"` |
| 9 | 不做设备控制实现（`CONTROL_DEVICE` 只做描述 + 审批 + 审计，执行委托壳） | `tools.mjs` 内置工具清单（无 `device.*` 真实执行） |

---

## 5. 工程师开工前必须内化的 5 条

1. **先持久化后投递**：`bus.append()` 必须"写 `events.jsonl` 成功 → 再回 seq → 再推 SSE"，顺序颠倒会在 T5 续传用例里表现为偶发丢帧。`node --test` 抓不到，只有 e2e 能抓。
2. **`open` 帧永远不带 `id:`**（20-architecture D4）。这是 `Last-Event-ID` 语义正确性的唯一保证点。
3. **判定顺序不可调**：`DENY → PLAN → ASK → AUTO`，且 `AUTO` 下 `CONTROL_DEVICE` 恒降级 `ASK`（不受工具 `permissionPolicy` 影响，D15）。
4. **路径闸门无豁免**：`EXECUTE_COMMANDS` 例外被显式取消；`shell.exec` 只收 `argv[]`（D7）。任何"为了跑通先放一放"的改动都会让 AC4 失败。
5. **零依赖不可破**：不新增 `src/` 第 20 个文件，不引入任何 npm 包；需要 HTTP/加密/断言/时钟全部用 `node:*`。假时钟自己写（注入 `now()`），不装 `sinon`。
