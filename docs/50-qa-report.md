# 50 · QA 验证报告（QyraAI 内核 PoC）

> 验证对象：`QyraAI/qyra-fusion/`（工程师交付，自称 77/77 通过）
> 验证人：QA 严过关 · 任务 #4 · 团队 `software-qyra`
> 验证时点：2026-12-07（第 1 轮：判定与缺陷报告；第 2 轮：修复复核；第 3 轮：回归复跑 + AC7 异常路径补测）
> 判定依据：`docs/20-architecture.md` §2/§3/§3.7/附录 A、`docs/30-plan.md` §3、`docs/11-prd.md` §7
> 记录环境：Node v22.23.4 / Windows（Git Bash）；所有实例自起，**从不以 4317 的结果为准**

---

## 0. 结论摘要

| 项 | 结论 |
|---|---|
| **整体判定** | **PASS —— 可交付**。AC1–AC8 逐条达成；第 1 轮报出的 5 个缺陷（1×S2 + 3×S3 + 1×S4）**已被工程师全部修复；第二轮回归复跑确认 5 条复现用例全部转绿** |
| **路由判定** | **→ NoOne**（无待办路由）。测试侧无遗留问题，源码侧无阻塞缺陷 |
| 全量回归（最新，155 条） | **155 条 / 通过 155 / 失败 0**（`node --test` 合并执行，独立跑出） |
| 工程师原有套件 | **77 / 77 通过**（我独立复跑确认；未据此背书） |
| 我方新增用例 | **77 条（10 个文件）+ 1 个辅助模块**（含本轮新增 `AC7-4` 异常路径终态用例） |
| 具名端口端到端 | `--port 4321 --data ./.data-qa --demo` 全链路 **全部检查通过**（已验证并清理） |
| S1 缺陷 | **0** |
| 第 1 轮 S2/S3/S4 | 1 / 3 / 1 —— **均已修复并复核闭环** |
| 遗留观察 | 3 条（O1 / O2 已消解 / O3 文档口径），均不阻塞 |

**一句话结论**：安全底线（路径闸门、零副作用、模式矩阵、降级写禁、重启续传）**全部守住**；第 1 轮报出的"事件帧时序完整性"与"审批后失败路径终态上报"两类问题，工程师已按建议修法修正，本轮实测转绿。

---

## 1. AC1–AC8 逐条结论

| AC | 结论 | 证据（可执行） |
|---|---|---|
| **AC1** 零依赖 / 离线启动 / 契约版本 | **PASS** | `qa-contract.test.mjs::CONTRACT-6`：`package.json` 无 `dependencies`/`devDependencies`；递归扫描 `src+bin` 共 **19** 个 `.mjs`，全部 import 均为 `node:*` 或相对路径，无 `require()`；`src/` 恰 19 文件（架构 §2 硬约束）。`CONTRACT-5`：真实服务 `/v1/health` → 200 + `contract=qyra-contract/1` + `kernel=qyra-fusion/0.1.0`。CLI 冒烟：`node bin/qyra.mjs --port 4321 --data ./.data-qa` 起服后 `/v1/health` 200、`/v1/capabilities` 五段（`envelope/tools/views/hosts/features`）齐备。断网语义：`hosts` 探测失败只降级不崩溃（`HOST-1`）。 |
| **AC2** 12 组模式矩阵 + AUTO×DEVICE 强制 ASK + 审计 | **PASS** | `qa-matrix.test.mjs::AC2-1`：§3.7 的 14 行展开表逐行比对 `decision`/`code`/`cls` 全中，去重 `(mode,cls)` 集合**恰为 12** 且全覆盖。`AC2-2`：`decide('AUTO','AUTO_APPROVE',['CONTROL_DEVICE'])` → `ASK`（D15 成立）；混入写能力仍判 `DEVICE`。`AC2-3`：ASK 不吃工具自述 `AUTO_APPROVE`。`AC2-4`：`decide()` 纯函数（两次 `deepEqual`，交叉调用后不变）。`AC2-7`：**真实服务 + 真实内置工具** 4 模式 × 3 类 = 12 次 `tool.invoke`，逐格一致；`audit.list{kind:'decision'}` 五字段（含 `pendingId`）齐备。`AC2-8`：PLAN/DENY 拦截时无任何 `artifact.created`。 |
| **AC3** ASK/PLAN 零副作用 + 超时 | **PASS** | `AC3-1`：PLAN 下 `fs.write` 被拒后，`workspace/` 与 `artifacts/` 的**全树快照**（相对路径 + sha256 + 目录结构）前后 `deepEqual` 完全一致，目标文件 sha256 未变，无 `source/` 子目录，无 `artifact.created`。`AC3-2`：ASK 挂起期间 3 轮采样（间隔 120ms）快照均不变；`deny` 后仍不变，`approval.resolved.decision='deny'`、`tool.result.errorCode='policy.denied_by_user'` 各恰 1 条。`AC3-3`：`allow_once` 后文件 sha256 与期望一致、产出 `artifact.created`、同一 `pendingId` 二次应答返回 `perm.approval_not_found`。`AC3-4`：`--approval-timeout-ms 1000` 实等 1.3s → `policy.approval_timeout`（HTTP 200），全程零副作用。`AC3-5`：注入时钟复现 119s 内可应答、>120s 必超时、超时后不残留 pending。 |
| **AC4** 9 路径参数名 + `shell.exec` cwd/argv | **PASS** | `AC4-1`：`path/file/dir/source/target/root/cwd/workdir/destination` **逐一**构造越界样例（`../../etc/passwd`、绝对路径、`/root/workspace/../../etc/passwd` 交替），9/9 拒为 `policy.write_out_of_bounds` 且 `error.extra.key` 回指越界参数名。`AC4-2`：`..`、反斜杠穿越、绝对路径、绑定目录逃逸全拒；`demo/index.html`、`/root/workspace/…`、`~/…`、`.`、`sub/../demo/…` 全放行且 realpath 在根内。`AC4-3`：**符号链接/junction 逃逸**被 realpath 语义拒绝（非字符串前缀比对）。`AC4-4`：`shell.exec` 传 shell 字符串 / 空 argv / 非字符串元素 → `biz.invalid_args`；`cwd:/etc`、`workdir:../../..` → `policy.write_out_of_bounds`；`argv[0]` 不在白名单 → `biz.invalid_args`。`AC4-5`：**获批后**仍被闸门拦下，且工作区外目标文件从未被创建（安全属性成立），失败终态经 `executed` 上报。`AC4-6`：`pwd` 获批后真执行成功；字符串命令与越界 cwd 获批后仍失败并给正确码。 |
| **AC5** 产物校验/去重/标签/索引/事件 | **PASS** | `AC5-1`：同字节 3 次 → `a.apk`/`a_1.apk`/`a_2.apk`，3 个物理文件、sha256 全等。`AC5-2`：非空 5 类非法项目名（65 字符 / `a:b` / `..` / `.hidden` / `trailing.`）全拒为 `biz.invalid_project_name` 且 message 含具体中文原因；**64 字符边界合法**。`AC5-3`：8 类 `typeLabel` 全对（含大小写不敏感），落盘后一致。`AC5-4`：索引 11 字段齐全（`id/project/fileName/extension/mime/typeLabel/sizeBytes/lastModified/path/uri/sha256`）。`AC5-5`：`save()` 返回后立即读 `events.jsonl`，`artifact.created` **已在盘上**且为当前末帧，`artifact.seq === frame.seq === payload.seq`。`AC5-6`：`/v1/artifacts/:id/raw` 200、`content-type` 与索引 `mime` 一致、内容一致、带 `nosniff`；未知 id → 404 + `biz.not_found`。**空项目名 → `biz.invalid_project_name`（D3 已修，见 §3）**。 |
| **AC6** 预览阶段机 / 半写 / 合并 | **PASS** | `AC6-1`：5 条非法迁移逐条拒为 `policy.invalid_phase_transition`，`error.from/to` 正确，**拒后 `phase` 保持原值**（每条独立会话，先沿合法边驱动到 `from`）。`AC6-2`：`LEGAL_EDGES` 的 7 条合法边逐条通过；`X→X` 幂等成功且 `preview.phase` 帧数不变。`AC6-3`：确定性 FileWatcher（注入时钟）半写 → 写完 → **恰 1 次**刷新，且刷新时刻观测到的是最终版本（`300:20`），稳态后不重复。`AC6-4`：100ms 内 8 次写 → 刷新 **1 次**（∈[1,2]，≠8）。`AC6-5`：真实服务连写 8 次 → `preview.refresh` 1 次，`path`/`reason=watcher` 正确。`AC6-6`：未知阶段名 → `biz.invalid_args`（与"非法迁移"区分），失败后阶段不变。 |
| **AC7** 控制台 | **PASS（服务端 + 接线层 + 异常路径终态）/ 渲染像素待人工** | 服务端：`/`、`/styles.css`、`/app.js`、`/js/sse-client.js`、`/js/render.js` 全 200 且带 `default-src 'self'; connect-src 'self'` CSP；`public/` 无外链。**客户端语义（第 2 轮补齐）**：`qa-reconnect.test.mjs::RECON-1` 驱动**真实控制台客户端** `SseClient` —— 收 4 帧 → **停服 3 秒** → 同端口同数据根重启 → `ids === [1,2,3,4,5,6]`、无重复、`opens>=2`、`open` 无 `id:`；`RECON-2..4` 投影幂等、回退帧忽略、`open` 不推进游标；`RECON-6` 核验"通道是 fetch 读流而非 EventSource"。`qa-console-wiring.test.mjs`：`WIRE-1` 每个 `$('id')` 在 `index.html` 均存在、`WIRE-3` 状态点 `class/data-state/CSS` 三方对齐、`WIRE-4` iframe `?v=<seq>`、`WIRE-6` 审批弹层元素与处理器齐备。**工具卡终态（第 3 轮新增，含异常路径）**：`AC7-4` —— 批准后闸门失败时 `tool.result` **恰 1 条** `status:"failed"`（不重复、不为 0），**seq 晚于** `approval.resolved`，`callId` 与工具卡一致，且不产出 `artifact.created`。正常路径终态由 `E2E-1`（`status:"ok"`）+ `E2E-2`（deny）覆盖。**未验**：真实浏览器渲染像素与鼠标点击（见 §5；环境 CDP 鼠标事件被拒，不作为缺陷） |
| **AC8** 参考仓库零改动 | **PASS**（含一处"基线口径需确认"） | `qa-ac8.test.mjs::AC8-1`：`13-Qyaill/f源码/13-Qyaill源码工作树/app/src/main` 下 **恰 552** 个 `.kt`；`f源码` 下 **恰 1315** 个文件 —— 与主理人基线**逐项吻合**。`AC8-3`（**独立于工程师自生成快照**）：`13-Qyaill` 全部 1404 个文件 + `_ref/dsh-Go` 全部 18 个文件，**没有任何文件 mtime ≥ 实现开工时刻**（实测最新：`13-Qyaill` 10:31:16Z、`dsh-Go` 11:53:20Z，均早于快照捕获 12:14:47Z）→ 零改动成立。`AC8-4`：工程师快照与当前树的 `(路径, size, mtime)` 逐条 `deepEqual`。**哈希口径问题见 §4**。 |

---

## 2. 测试统计

### 2.1 独立性声明（如何避免"背书"）

| 做法 | 说明 |
|---|---|
| 不引用工程师数字 | 我先独立跑 `node --test` 取真实数字，再跑我加的东西；报告里所有数字来自本次执行 |
| 不用 4317 | 测试内一律 `--port 0`（OS 分配，互不争用）；另用具名 **4321** + `./.data-qa` 做端到端冒烟（跑完已 `rm -rf`，端口已释放） |
| 不用 `./.data` | 每个用例 `mkdtemp` 独立数据根，`shutdownQa` 后删除 |
| 不改 `src/` `public/` | 全程只写 `test/` 与本文档 |
| 逐层扒实现 | 先读 19 个源文件与 3 份规格，再写断言；每条断言都能指回架构条款 |
| **端口卫生（本轮教训）** | 具名端口复用会连到**上一轮遗留的孤儿进程**。本轮曾因此把"旧代码行为"误当成"现行缺陷"（详见 §8.3）。现已在复跑前强制 `netstat` 检查 + 杀残留 + 删数据根 |

### 2.2 用例分布（我方新增，10 文件 / 77 用例 + 1 辅助）

| 文件 | 用例 | 覆盖 |
|---|---|---|
| `test/qa-helpers.mjs` | —（辅助，零断言） | 起服务 / RPC / SSE 采集 / 全树快照 / 原始 socket |
| `test/qa-matrix.test.mjs` | 8 | AC2 12 格 + D15 + 纯函数 + 真实链路 + 审计 |
| `test/qa-zerofx-path.test.mjs` | 12 | AC3 零副作用/超时 + AC4 9 参数名/符号链接/argv + D1 |
| `test/qa-artifact-preview.test.mjs` | 14 | AC5 六项 + AC6 六项 + D2a/D3 |
| `test/qa-transport-restart.test.mjs` | 7 | 404/400/413/unknown_method + `Last-Event-ID` + **重启续传（两次重启）** |
| `test/qa-host-plugin.test.mjs` | 8 | degraded 写禁 / h_local 幂等 / host_id_immutable / token 不泄漏 / 插件声明与沙盒 |
| `test/qa-e2e-chain.test.mjs` | 6 | 全链路帧序 + seq 严格 +1 + open 无 id + deny/PLAN 收尾 + D2a/D2b + **AC7-4 失败终态不重复** |
| `test/qa-ac8.test.mjs` | 4 | 552/1315 规模 + 指纹 + mtime 零改动 + 与快照交叉核对 |
| `test/qa-contract.test.mjs` | 6 | 34 码四类 / 27 方法 / 5 帧 13 item 14 能力 / 零依赖 |
| `test/qa-reconnect.test.mjs` | 6 | **真实控制台客户端** 停服 3s 续传 + 投影幂等 + 回退帧 + 帧解析 + 通道形态 |
| `test/qa-console-wiring.test.mjs` | 6 | DOM id 存在性 / 模块图 / 状态点三方对齐 / `?v=seq` / 无外链 / 审批弹层 |

**统计**：我方 77 条 **全部通过**。全量 **155 条 → 155 通过 / 0 失败**（`155 = 77 工程师 + 77 我方 + 1 个被 runner 计为"零用例文件"的辅助模块`）。

### 2.3 重点复验：重启续传（工程师自述曾修）

`TX-6` 起两次**进程级**实例（同一 `dataRoot`），结果为实：

- 重启前末帧 `seq = N`；重启后 `session.get.lastSeq === N`（**未重置**）；
- 重启后首次调用产出的帧 `seq` **恰为 `N+1`、`N+2`**（严格 +1，无跳号）；
- `events.jsonl` 行数只增不减，**逐行字节比对旧行未被改写**（不覆盖）；
- `Last-Event-ID: N` 只回 `N+1..N+2`；全量重放仍覆盖 `1..N+2`（历史未丢）；`open` 帧无 `id:`；
- `TX-7` 连续重启**两次**仍严格接续（防"只修一次"）。

### 2.4 具名端口端到端（4321，独立实例）

`node bin/qyra.mjs --port 4321 --data ./.data-qa --demo` → 订阅 SSE → `prompt.send` → `approval.requested` → `allow_once` → 写盘 → `artifact.created` → `preview.refresh` → `end`。实测：

```
open(无 id) → message.created → message.created → message.delta ×4 → message.completed
→ tool.call → approval.requested → approval.resolved → artifact.created → tool.result
→ preview.refresh → message.delta ×3 → message.completed → end
item seq：1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17   （严格 +1，`id:` == payload.seq）
```

另外断言：`open` 帧只有 `retry`+`data`（无 `id:`）；`tool.call.pendingId == 审批 id`；`artifact.created.payload.seq == 该帧 seq` 且**紧随** `approval.resolved`；`/v1/artifacts/:id/raw` 取件内容 **sha256 逐字节等于 `DEMO_PAGE_V2`** 且不等于 `DEMO_PAGE_V1`；`.data-qa` 已清理。

---

## 3. 缺陷清单（第 1 轮发现 → 第 2 轮复核闭环）

> 全部 5 条**已由工程师修复**，本节保留"现象/根因/修法/复核证据"四段，作为回归锚点。
> 复核方式：不改我方任何断言（除 AC4-5/AC4-6 按新契约放宽了"顶层抛错"的表述），只重跑。

### D1（原 S2）✅ 已修 —— 审批通过后闸门/参数校验失败：错误抛到 RPC 顶层、且不产出 `tool.result`

| 项 | 内容 |
|---|---|
| **现象（修复前）** | `allow_once` 后若执行前闸门失败，`approval.respond` 返回顶层 `error`，**不产出 `tool.result`** → 控制台工具卡永远停在"已批准"。 |
| **契约冲突** | `policy.write_out_of_bounds` 不在 §3.2 的 `approval.respond` 码表内；`result.value.executed` 正是为此设计。 |
| **根因（修复前）** | `guardArgs`/`guardCommand` 位于 `executeTool` 内层 `try` 之外；`catch` 中 `throw error` 前未补发 `tool.result`。 |
| **修复** | 闸门与 handler 同层捕获；失败时补发 `tool.result{status:'failed', errorCode}`，并按 `HTTP 200 + result.ok:false + error.code + error.extra.executed` 上报。 |
| **复核证据** | `node --test --test-name-pattern="D1" test/qa-zerofx-path.test.mjs` → 通过：`tool.result` 恰 1 条、`status='failed'`、`errorCode='policy.write_out_of_bounds'`；`AC4-5` 越界获批后 `ok:false` 且工作区外无文件；`AC4-6` 字符串命令/越界 cwd 获批后仍失败、`pwd` 正常执行。 |
| **安全影响** | 无（闸门一直有效，工作区外文件从未被创建）。 |

### D2a（原 S3）✅ 已修 —— `artifact.created` 的 `payload.seq` 恒为 0

| 项 | 内容 |
|---|---|
| **现象（修复前）** | 持久帧 `frame.seq=11` 而 `payload.seq=0`；实时 SSE 同样。三处（帧 `id:` / `payload.seq` / RPC `artifact.seq`）不一致。 |
| **根因（修复前）** | `artifacts.save` 把 `seq: 0` 写死进 payload 后才 `append`，拿到 `frame.seq` 再回填，而广播前已序列化。 |
| **修复** | `bus.append(sessionId, frame, payloadFactory)` 新增第三参数：seq 在链内分配后**用工厂现算** payload（`(seq) => ({...artifact, seq})`），杜绝"事后回填"。 |
| **复核证据** | `--test-name-pattern="D2"` 通过；§2.4 真机实测 `artifact.created.payload.seq === 帧 seq === 11`。 |

### D2b（原 S3）✅ 已修 —— `tool.call` 的 `payload.pendingId` 恒为 `null`

| 项 | 内容 |
|---|---|
| **现象（修复前）** | `tool.call.payload.pendingId = null`，而 `approval.requested.payload.id = p_1`。 |
| **契约** | §3.7 明写「审批通过后 … `pendingId` 保留在 `ToolCallRecord` 里可追溯」。 |
| **根因（修复前）** | 先 `emit('tool.call', record)`，后 `record.pendingId = pending.id`（与 D2a 同源：先发布后回填）。 |
| **修复** | ASK 分支先建 pending、赋值 `record.pendingId`、再发 `tool.call`。源码顺序已核对（`rpc.mjs` ASK 分支：赋值 → `emit('tool.call')` → `emit('approval.requested')`）。 |
| **复核证据** | `--test-name-pattern="D2c"` 通过；§2.4 真机实测 `tool.call.pendingId === 'p_5'`。 |

### D5（原 S3）✅ 已修 —— `host.state` / `plugin.view` 投到不可订阅的"伪会话"

| 项 | 内容 |
|---|---|
| **现象（修复前）** | 帧被 append 到 `sessionId = host.id` / `pluginId`，而 `/v1/events?sessionId=` 只接受真实会话 → 任何客户端都订阅不到（实测会话流 0 条）。 |
| **修复** | 改为 `_fanout()`：遍历真实会话逐个 `bus.append(lite.id, …)`，各会话各自分配 `seq`；无会话则丢弃。 |
| **复核证据** | `qa-host-plugin.test.mjs` 8/8 通过（`HOST-1..4`、`PLUGIN-1..4`）；会话流可见宿主/插件帧，声明与 `capabilities.views` 不漂移。 |

### D3（原 S4）✅ 已修 —— 空项目名返回 `biz.invalid_args` 而非 `biz.invalid_project_name`

| 项 | 内容 |
|---|---|
| **现象（修复前）** | `artifact.save{project:''}` → `biz.invalid_args 缺少参数：project`；AC5② 要求 `biz.invalid_project_name`。 |
| **根因（修复前）** | `argString(args,'project')` 在进入 `validateProjectName` 之前以"缺少参数"短路。 |
| **修复** | 区分"缺 key / null"（→ `biz.invalid_args`）与"空串"（→ 透传给 `validateProjectName` → `biz.invalid_project_name`「项目名不能为空」）。 |
| **复核证据** | `--test-name-pattern="D3"` 通过；`AC5-2` 非空 5 类非法名仍是 `biz.invalid_project_name`，64 字符边界合法。 |

### 观察项（非缺陷，记录备查）

| # | 内容 | 级别 | 状态 |
|---|---|---|---|
| O1 | `classify([])` 返回 `WRITE`（要求 `caps.length > 0`），§3.7 字面对空集应判 `READ`。但 `validateDescriptor` 已禁止空能力声明，**该分支不可达**，且偏向安全侧。 | S4 | 保留（设计选择） |
| O2 | `approval.respond` 的 `executed` 只在成功/失败均走内层 `try` 时出现 —— D1 修复后此字段已完整。 | — | **已消解** |
| O3 | `docs/contract.md` 宣称 `GET /assets/*` 映射 `public/`，但仓库无 `public/assets/` 目录、控制台也不引用。泛路由 `/*` 实际可用，仅文档举例与实物不符。 | S5 | 建议文档微调 |

---

## 4. AC8 的「基线口径」问题（需主理人确认）

> **【第 3 轮更新 · 已澄清】** 主理人确认：`8b1890bc…f544` 是**另一种算法**（含 `app/src/main/java` 路径前缀 + `os.walk` 目录序），**不是树变了**。后续基线改为本报告给出的 `68886f79…7fce`（552 个 `.kt`，相对 `app/src/main` 升序拼内容）。本节原始排查过程保留如下，作为过程留痕。

主理人给的基线：**552 个 `.kt` / 文件总数 1315 / KT 树 SHA-256 `8b1890bc…f544`**。

- ✅ **552**：`13-Qyaill/f源码/13-Qyaill源码工作树/app/src/main` 下 `.kt` **恰 552**。
- ✅ **1315**：`13-Qyaill/f源码` 下文件总数 **恰 1315**（`13-Qyaill` 全树为 1404）。
- ❌ **`8b1890bc…` 无法复现**：以 6 个基准目录 × 6 类拼接口径（纯路径、`rel:sha`、`sha␠␠rel`、JSON 对、`rel:size:sha`、字节直拼；含 `\0`/`\n` 分隔与增量哈希）共 **22 种组合**，均未命中。

**结论**：参考树**没有被改动**（该结论由 §1 的 mtime 独立证据成立，不依赖任何哈希），对不上的哈希串属"口径未知"而非"树变了"。

**本报告给出的可复算指纹**（口径：相对 `app/src/main` 的路径升序，依次 `update` 每个 `.kt` 的完整字节）：

```
68886f796b556b67e48723ccaa1ed08614f7711b6f9b0dc9c0466af3da527fce   （552 个 .kt）
b0585a765cb0b334794af8e0645a97672cd7400787d1a9698a870b8c111b34ad   （f源码 711 个 .kt）
```

该值与 `test/qa-ac8.test.mjs::AC8-2` 绑定，后续任何 `.kt` 内容变动都会让该断言失败。**若主理人确认 `8b1890bc…` 的算法，我可在下一轮补齐。**

---

## 5. 未覆盖项与残余风险

| # | 未覆盖 | 风险 | 建议 |
|---|---|---|---|
| 1 | **浏览器渲染像素与鼠标交互**（弹层点击、工具栏视觉、`?v=seq` 刷新后滚动位置） | 低-中：服务端语义 + 前端接线一致性已验，缺"像素级"确认 | 环境 CDP 鼠标事件被拒（实现方提示②），**明确不作为应用缺陷**；由主理人手工走 `README` 的 AC7 清单 |
| 2 | **真机能力**（PRoot / 屏幕快照 / DSH 27 个 `*_api`） | 低（PRD 已明确本期不做） | `device.tap` 返回 `perm.device_control_unavailable`，与 PRD 6.1 边界一致 |
| 3 | **真实模型/引擎** | 低：`capabilities.features.engine.kind='mock'` 已显式声明 | 边界已写入 contract/README |
| 4 | **多主机并发**（P1-5，两台同时 `ready` 不串流） | 中低：`D5` 修复后 `_fanout` 会遍历全部会话，串流风险需实测 | 下轮补：两 alias 主机同时 ready，并发 2×N 次 `tool.invoke` 校验事件流不串 |
| 5 | **SSE 背压 / 慢客户端**、`eventBuffer=2000` 满仓回落 | 低：`TX-3` 只验 413 判定 | 需要时补 2000+ 帧实测 |
| 6 | **审计轮转 `AuditLog.rotate`**、`session.export` 逐帧 payload 一致性 | 低：`TX-6` 验了重放 seq 连续，未逐帧比 payload | P1-2 落地时补 |
| 7 | `--offline` 的实际断网模拟 | 低：启动路径不依赖网络（AC1 已验），`offline` 仅作标记 | 可保留 |
| 8 | Windows 符号链接权限差异 | 低：`AC4-3` 用 junction 验通 | — |

---

## 6. 复现命令附录

```bash
# 全量（当前应 155/155 全绿，退出码 0）
cd QyraAI/qyra-fusion && node --test

# 仅工程师原有套件（77/77）
node --test test/contract.test.mjs test/policy.test.mjs test/pathGate.test.mjs \
             test/tools.test.mjs test/artifacts.test.mjs test/preview.test.mjs \
             test/console.test.mjs test/e2e.test.mjs test/ac8.test.mjs

# 仅我方套件（77 条）
node --test test/qa-matrix.test.mjs test/qa-zerofx-path.test.mjs \
             test/qa-artifact-preview.test.mjs test/qa-transport-restart.test.mjs \
             test/qa-host-plugin.test.mjs test/qa-e2e-chain.test.mjs \
             test/qa-ac8.test.mjs test/qa-contract.test.mjs \
             test/qa-reconnect.test.mjs test/qa-console-wiring.test.mjs

# 缺陷回归锚点（应全部通过）
node --test --test-name-pattern="D1"     test/qa-zerofx-path.test.mjs
node --test --test-name-pattern="D2"     test/qa-artifact-preview.test.mjs
node --test --test-name-pattern="D2c"    test/qa-e2e-chain.test.mjs
node --test --test-name-pattern="D3"     test/qa-artifact-preview.test.mjs

# 单独复核某块 AC
node --test test/qa-matrix.test.mjs             # AC1/AC2 契约与矩阵
node --test test/qa-zerofx-path.test.mjs        # AC3 / AC4
node --test test/qa-artifact-preview.test.mjs   # AC5 / AC6
node --test test/qa-transport-restart.test.mjs  # 传输层 + 重启续传
node --test test/qa-host-plugin.test.mjs        # 主机 + 插件桥
node --test test/qa-ac8.test.mjs                # AC8
node --test test/qa-contract.test.mjs           # 34 码 / 27 方法 / 零依赖
node --test test/qa-reconnect.test.mjs          # 控制台断线重连（停服 3s）
node --test test/qa-console-wiring.test.mjs     # 控制台接线一致性

# CLI 冒烟（用 4321，别占工程师的 4317）
netstat -ano | grep ":4321" | grep LISTENING    # 先确认端口没被孤儿进程占用
node bin/qyra.mjs --port 4321 --data ./.data-qa --demo
curl -s -w '\n%{http_code}\n' http://127.0.0.1:4321/v1/health
curl -s -w '\n%{http_code}\n' http://127.0.0.1:4321/v1/capabilities
curl -s -w '\n%{http_code}\n' http://127.0.0.1:4321/nope     # 404 route-not-found
rm -rf .data-qa
```

---

## 7. 路由判定

**→ NoOne**

理由：

1. 全量 `node --test` **155 / 155 通过 / 0 失败**，包含第 1 轮 5 条缺陷的回归锚点。
2. 第 1 轮报出的 5 个缺陷**均已在源码侧修复**，且修复方式与本报告建议一致（`bus.append` 增加 `payloadFactory`、闸门与 handler 同层捕获并补发终态、空串透传校验、宿主/插件帧扇出到真实会话）。
3. 测试侧无遗留问题：我自己的 7 处断言错误（`classify` 空集口径、`resumeFrom` 期望、`tool.result`/`artifact.created` 先后、`rpcId` 透传、`pendingId` 断言、模块图叶子、`open` 帧正则）均已当场自修，不计入缺陷。
4. 残余仅 3 条**非阻塞观察**（O1 设计选择 / O3 文档口径）与 §5 的 8 项"本期不覆盖"，均不构成返工理由。

**建议下一轮（非阻塞）**：
① 手工确认 AC7 的浏览器渲染项；② `docs/contract.md` 的 `/assets/*` 举例对齐实物；③ 补多主机并发压测（P1-5）；④ `eventBuffer=2000` 满仓回落实测。AC8 基线口径已于第 3 轮澄清（见 §4）。

---

## 8. 复核轮记录：第一轮修复复核 + 第二轮回归（可审计）

### 8.1 工程师并发修复的时间线

第 1 轮报告交付后，`src/` 于 `21:39–21:41` 被并发修改（`bus.mjs` 21:39、`artifacts.mjs` 21:39、`hosts.mjs` 21:40、`plugins.mjs` 21:40、`rpc.mjs` 21:41），正是 D1/D2a/D2b/D5 的根因文件。核对结果：

| 文件 | 关键变化 | 对应缺陷 |
|---|---|---|
| `src/core/bus.mjs` | `append(sessionId, frame, payloadFactory)`：seq 在链内分配后由工厂现算 payload，落盘→入缓冲→广播 | D2a / D2b 根因消除 |
| `src/kernel/artifacts.mjs` | `(seq) => ({...artifact, seq})` 作 payloadFactory | D2a |
| `src/kernel/rpc.mjs` | ASK 分支先赋值 `record.pendingId` 再 `emit('tool.call')` | D2b |
| `src/kernel/rpc.mjs` | `executeTool` 内闸门与 handler 同层 `try`；失败补发 `tool.result`；`approval.respond` 以 `ok:false + error.code + extra.executed` 上报 | D1 |
| `src/kernel/rpc.mjs` | `artifact.save` 空串透传 `validateProjectName` | D3 |
| `src/kernel/hosts.mjs` / `plugins.mjs` | `_fanout()` 遍历真实会话投帧 | D5 |

### 8.2 断言演进说明（我方改动，不算缺陷）

D1 修复改变了"失败路径的返回形状"：原先顶层抛错 → 现在 `HTTP 200 + result.ok:false + error.code + error.extra.executed`。因此 `AC4-5`/`AC4-6` 两条按**新契约**表述断言（`ok:false` + `executed.status='failed'`），属"跟随契约细化"，非放松判定 —— 安全属性（越界文件从未创建）的断言强度未降。

### 8.3 方法论事故与纠正（自曝，供后续规避）

本轮一度观察到"`pendingId=null`、`artifact.payload.seq=0`"——即**第 1 轮的旧缺陷"复活"**。追查后确认：一次命令被环境中止，其子进程成为**孤儿**并继续监听 4321；后续探针的 `/v1/health` 探活命中该孤儿，于是所有断言都在**旧代码进程**上执行（表现为 `p_6/p_7/p_8` 计数持续累加、删 `.data-qa` 无效）。

纠正措施：`netstat` 确认端口 → `taskkill` 清理孤儿 → 删除数据根 → 重新起服，结论随即全部转绿（§2.4）。

**教训**：具名端口做验收时，"探活成功"不等于"连的是我刚起的那个进程"。后续复跑一律先做端口占用检查，并在起服后断言 `pid` 与 `health.uptimeMs` 属于本次实例。

### 8.4 第二轮回归 · 修复确认表（team-lead 指令轮）

复跑方式：全部**自起实例**（单元/RPC 层用 `--port 0`，端到端用 `--port 4321`），从不连 4317；不改 `src/`、不改 `public/`，只新增我方用例。
判定口径：每条缺陷都有**具名复现用例**（第 1 轮为失败态 → 本轮必须转绿），并用 `--test-name-pattern` 逐条单独复核。

| 缺陷 | 原级别 | 修复状态 | 复核证据（实测） |
|---|---|---|---|
| **D1** 批准后闸门失败：无 `tool.result`、错误抛顶层 | S2 | **已修** ✅ | `D1 复现` 用例 `ok`；`tool.result` 恰 1 条、`status='failed'`、`errorCode='policy.write_out_of_bounds'`；`approval.respond` → HTTP 200 + `result.ok:false` + `error.code` + `error.executed.status='failed'` + `error.callId`；`AC4-5` 工作区外文件从未创建 |
| **D2a** `artifact.created.payload.seq` 恒 0 | S3 | **已修** ✅ | `D2 复现` + `D2b 复现`（实时 SSE）两用例均 `ok`；端到端实测 `payload.seq === 帧 seq === 11` |
| **D2b** `tool.call.payload.pendingId` 恒 null | S3 | **已修** ✅ | `D2c 复现` 用例 `ok`；端到端实测 `tool.call.pendingId === approval.requested.payload.id` |
| **D5** `host.state`/`plugin.view` 投到伪会话 | S3 | **已修** ✅ | `HOST-1..4` + `PLUGIN-1..4` 全通过；无会话时不阻塞、不报错（`_fanout` 空转） |
| **D3** 空项目名 → `biz.invalid_args` | S4 | **已修** ✅ | `D3 复现` 用例 `ok`；`artifact.save{project:''}` → `biz.invalid_project_name`；`AC5-2` 非空 5 类非法名与 64 字符边界仍正确 |

**结论：5/5 全部转绿，无新增缺陷。**

### 8.5 合并测试数字（本轮实测，非引用）

| 口径 | tests | pass | fail |
|---|---|---|---|
| **合并全量** `node --test` | **155** | **155** | **0** |
| 我方 10 个 `qa-*.test.mjs` | 77 | 77 | 0 |
| 工程师原有 9 个套件 | 77 | 77 | 0 |
| 差额 | +1 | +1 | 0 |

差额说明：`test/qa-helpers.mjs` 无断言，被 Node 默认通配（`test/**/*.mjs`）计为一个"零用例测试文件"，故 `155 = 77 + 77 + 1`。

单条复核（`--test-name-pattern`，排除干扰后逐条跑）：`D1` / `D2 复现` / `D2b` / `D2c` / `D3 复现` → **各 3/3 通过（含被跳过的非目标用例）**，目标用例在合并 TAP 中均为 `ok`。

### 8.6 AC1–AC8 重新核对（第 3 轮）

| AC | 复跑结论 | 本轮新增/变化的证据 |
|---|---|---|
| AC1 | **PASS** | 19 文件、零第三方依赖、`node:*`/相对路径 import 全过；4321 实例 `/v1/health` + `/v1/capabilities` 五段齐备 |
| AC2 | **PASS** | 12 格全覆盖 + D15 强制 ASK + 真实链路 12 次 `tool.invoke` 逐格一致 + 审计五字段 |
| AC3 | **PASS** | PLAN/ASK 全树快照 `deepEqual`；超时 `policy.approval_timeout`；119s/120s 边界 |
| AC4 | **PASS** | 9 参数名越界 9/9 拒；符号链接/junction 逃逸拒；`shell.exec` 仅 `argv[]` + cwd 越界拒；获批后仍被闸门拦 |
| AC5 | **PASS** | 重名 `_1/_2`、8 类标签、11 字段索引、`artifact.seq === frame.seq === payload.seq`、raw 取件 200+MIME |
| AC6 | **PASS** | 5 非法迁移拒且 phase 不变；7 合法边；半写不刷新；8 次写合并 ∈[1,2] |
| AC7 | **PASS**（服务端+接线层+**异常路径终态**） | **新增 `AC7-4`**：批准后闸门失败 → `tool.result` **恰 1 条** `failed`（不重复/不为 0）、`seq > approval.resolved`、`callId` 对齐工具卡、无 `artifact.created`；另 `RECON-1..6` 断线重连、`WIRE-1..6` 接线一致性维持通过。像素渲染仍待人工（§5） |
| AC8 | **PASS** | 552 `.kt` / 1315 文件；`AC8-2` 绑定 **`68886f79…7fce`**（本轮经主理人确认为后续基线）；`AC8-3` mtime 独立证据；`AC8-4` 与工程师快照 size+mtime 一致 |

### 8.7 最终路由判定

**→ NoOne。可交付。**

依据：合并全量 155/155 通过、5 条缺陷复现全绿、无新增缺陷、AC1–AC8 逐条达成（AC7 仅余"人工渲染确认"这一非代码项）。

**仍存在的残余风险**（均不构成返工理由）：

1. **AC7 的浏览器渲染像素**未自动化验证（环境 CDP 鼠标事件被拒），已由静态接线一致性 + 真实 `SseClient` 语义覆盖替代；建议主理人手工走一遍 AC7 清单。
2. **AC8 的原始基线 `8b1890bc…`** 与我方口径不同（已澄清为算法差异而非树变动），后续以 `68886f79…7fce` 为准；若将来有人改用另一口径，可能得到"不一致"的假阳性。
3. **多主机并发（P1-5）、`eventBuffer` 满仓回落、审计轮转、`session.export` 逐帧 payload 一致性** 未压测 —— 属本期 Scope 之外，落地 P1 时需补。
4. **真机能力**（PRoot / 屏幕快照 / DSH `*_api`）按 PRD 明确不做，`device.tap` 返回 `perm.device_control_unavailable` 属预期边界。
