# 50 · 开发文档规范合规审核（QA）

> 审核对象：`F:/AIzyqu/AIgzqu/QyraAI/开发文档/` 下 4 份 — `开发日志.md`、`功能日志.md`、`开发过程恢复.md`、`UI设计规范.md`
> 审核依据：用户《开发文档规范》9 条 + 主理人指定的 8 组事实抽查
> 审核方式：**只核对、不改文档**。所有数字均由本次实际执行命令取得，未采信工程师自述。
> 审核时间：2026-12-07　审核人：QA（严过关）

---

## 一、结论表 · 规范 9 条

| # | 规范条款 | 判定 | 证据（实测） |
|---|---|---|---|
| 1 | 位置在 `<项目源码根>/开发文档/` | **PASS** | `ls QyraAI/开发文档/` → 4 份 md；源码根 `F:/AIzyqu/AIgzqu/QyraAI/` 下确实存在 `开发文档/` 目录（与 `android/`、`qyra-fusion/`、`docs/` 同级） |
| 2 | 必建三件套齐全（开发日志／功能日志／开发过程恢复） | **PASS** | 三件套全部存在；另按第 6 条要求额外有 `UI设计规范.md`，共 4 份 |
| 3 | `开发日志.md`：追加式 + 四类齐全 + 「未修复」非空且真实 | **PASS** | 头部硬规则「只追加、不改历史，新记录在最下方」；D-01～D-07 **共 7 条**记录，每条均有 `新增功能` / `出现的问题` / `已修复` / `未修复` 四行（`grep` 逐条核对 7×4=28 行齐备）。「未修复」实测均非空且为真实遗留：D-01 dsh-Go 源码树未落地、D-02 AGPL 法务结论未出、D-03 真实 DSH 引擎未接、D-04 AC7 像素复核未验、D-05 6 项、D-06 挂账、D-07 `20-architecture.md` 未精读 |
| 4 | `功能日志.md`：状态表 + 版本记录；最新在上；状态值四档 | **PASS** | ①「一、当前功能清单」= 状态表（1.1–1.4 四张明细，编号 1–49）；②「二、版本功能记录（最新在上）」= `v1.0.0` → `内核 v0.1.0` → 「历史更早版本：无」，产品最高版本居首，倒序成立，无删史；③ 状态值**机器计数**：`已完成 38 / 部分 3 / 未实现 4 / 未验证 4`，合计 49，与文末自述 1.5 汇总表逐项一致，**无第五种状态值**（`grep '进行中\|待定\|开发中'` 零命中）；④ 4 条「未验证」均按规范写了原因 + 补验方式 |
| 5 | `开发过程恢复.md` 末尾「已读标记」四项齐全 | **PASS** | §九 已读标记表四行齐备：**① 项目路径** `F:/AIzyqu/AIgzqu/QyraAI/`；**② 版本或 commit** `1.0.0 / versionCode 1 / qyra-fusion 0.1.0 / main@18c7bbc / qyra-contract/1`；**③ 已读范围**（逐文件列出实读范围）；**④ 未读项**（U1/U3/U4/U5/U6 + 4 份 docs 未精读 + U2/U7 未验证） |
| 6 | `UI设计规范.md` 存在 + 核心项 + **token 与 styles.css 实测一致** | **PASS** | 存在（21 KB）。核心项：token（§二 色值 / §三 字号 / §四 圆角·阴影·间距）、组件（§六 10 个组件）、布局（§五 三栏 ASCII + 分区表）、状态（§七 交互与状态规范）、走查（§九「已验证／未验证（收尾核对）」+ §一 设计不变量）。**token 逐个抽查全中**（见下表 1），无一处臆造 |
| 7 | 版本同步：三处数字一致 | **PASS** | `android/app/build.gradle.kts` 实读 → `:27 versionCode = 1`、`:28 versionName = "1.0.0"`；`qyra-fusion/package.json` 实读 → `version: "0.1.0"`；`开发日志.md` §版本基线（1.0.0 / 0.1.0）+ 功能日志.md:6 与 :100 均写同一组数字。**三处零冲突** |
| 8 | README 豁免须在 `开发过程恢复.md` 写明 | **PASS** | 源码根实测无 `README.md`（`ls README*` → 无）；`开发过程恢复.md` §7.1「README 同步的豁免说明（必须保留）」明确写明「源码根不存在 README.md…按规范豁免，不新建」；`功能日志.md:135` 亦有对应行。**豁免事实已落纸** |
| 9 | `开发文档/` 下不得有第 5 个 md | **PASS** | `ls 开发文档/ \| wc -l` → **4**（`UI设计规范.md`、`功能日志.md`、`开发日志.md`、`开发过程恢复.md`） |

### 表 1 · UI token 与 `qyra-fusion/public/styles.css` 逐项实测（498 行）

| token | 文档值 | styles.css 实测 | 判定 |
|---|---|---|---|
| `--accent`（主色） | `#4f8cff` | `:13 --accent: #4f8cff` | PASS |
| 主色 hover | `#6a9cff` | `:160 .btn-primary:hover:not(:disabled){background:#6a9cff}` | PASS |
| `--bg`（页面底） | `#0f1115` | `:5 --bg: #0f1115` | PASS |
| `--panel`（面板） | `#15181d` | `:6 --panel: #15181d` | PASS |
| `--panel-2`（次级面板） | `#191c21` | `:7 --panel-2: #191c21` | PASS |
| `--fg`（正文字色） | `#e6e8ec` | `:10 --fg: #e6e8ec` | PASS |
| `--fg-dim`（次要字色） | `#c2c8d2` | `:11 --fg-dim: #c2c8d2` | PASS |
| `--muted`（弱字色） | `#98a2b3` | `:12 --muted: #98a2b3` | PASS |
| `--radius`（圆角） | `8px` | `:18 --radius: 8px` | PASS |
| `--radius-lg` | `12px` | `:19` / 唯一使用点 `:430 dialog.approval` | PASS |
| `--line` / `--line-strong` | `#262b33` / `#333a44` | `:8` / `:9` | PASS |
| `--warn` / `--danger` / `--ok` | `#d1a24a` / `#d05a52` / `#5dbb84` | `:14` / `:15` / `:16` | PASS |
| 硬编码补充色 | `#fff ×3`、`#1b2333 ×2`、`#0b0d10 ×2`、`#2a3038`、`#20242b`、`#1b1f26` | `grep -o '#[0-9a-f]{3,8}' \| uniq -c` 输出**与该表完全一致，无多列、无漏列** | PASS |
| 三栏列宽 | `236px / minmax(0,1fr) / minmax(320px,40%)` | `:171 grid-template-columns` 逐字符一致 | PASS |
| 窄屏断点 | `≤1080px`，`176px / 1fr / minmax(240px,32%)` | `:483 @media (max-width:1080px)`、`:484` 列宽一致 | PASS |
| 字重 | 仅 `600` | 全文仅 `:67 .brand-name`、`:235 .chat-title` 两处 | PASS |

> 附：文档中引用的代码行号抽查全部命中 —— `styles.css:26-27`（`[hidden]`）、`:249-252`（`.msg`）、`:271-276`（`.card`）、`:331-333`（`.chip-type`）、`:425-435`（`dialog.approval`）；`index.html:17`（`aria-label="审批模式"`）、`:52`（`role="log" aria-live`）、`:67`（`aria-label="预览交互模式"`）、`:84-99`（审批弹层）；`app.js:19`（`MODES`）、`:20`（`PREVIEW_MODES`）、`:340`（危险能力文案）；`render.js:76`（`DANGEROUS_CAPABILITIES`）。

---

## 二、结论表 · 事实抽查 8 组

| # | 抽查项 | 应为 | 实测（命令） | 文档所写 | 判定 |
|---|---|---|---|---|---|
| F1 | 内核 Kotlin 文件数 | 14 | `ls android/app/src/main/kotlin/com/qyra/ai/kernel/*.kt \| wc -l` → **14** | 开发日志 D-05「kernel/ 14 个」、开发过程恢复:11/:65「14 个」 | **PASS**（无 11 / 无 19） |
| F2 | JS 内核 `src/` 文件数 | 19 | `find qyra-fusion/src -type f \| wc -l` → **19**（config 1 + core 2 + engine 2 + http 2 + kernel 10 + store 2） | 「19 个 .mjs」「kernel/(10)」 | **PASS** |
| F3 | `docs/` 清单 | 00/10/11/20/30/50/60，**无 40**；40 在 `qyra-fusion/docs/` | 根 `docs/` = `00-recon 10-analysis 11-prd 20-architecture 30-plan 50-qa-report 60-android-apk`（7 份，**无 40**）；`qyra-fusion/docs/` = `40-dev-summary.md + contract.md` | 开发过程恢复:74 列 7 份；:175 明写「`docs/40-dev-summary.md` 不存在」 | **PASS**（未把 40 写成在根 docs） |
| F4 | 桌面测试数 | 155 | `node --test` → `# tests 155 / # pass 155 / # fail 0`（exit 0，6.3s） | 155/155 | **PASS** |
| F5 | Android JVM 测试数 | 16 | `:app:testDebugUnitTest`（清缓存后 `FROM-CACHE` 重建）→ `TEST-…KernelTest.xml` `tests="16" skipped="0" failures="0" errors="0"` | 16/16 | **PASS** |
| F6 | APK 大小 / 证书 SHA-256 | 713,676 B / `cdab5f7f…3dee` | `ls -l dist/` → **713676**；`keytool -list -v -keystore .signing/qyra-release.p12` → `SHA256: CD:AB:5F:7F:27:19:16:FC:5E:7A:03:BA:D5:B3:BE:AC:D4:12:23:F6:75:BF:CF:8B:21:75:8C:8D:B2:4A:3D:EE` | 713,676 B；`cdab5f7f…3dee` | **PASS** |
| F7 | 未验证项覆盖数 | ≥4 | 功能日志 4 条「未验证」+ 恢复台账 5 项：U1 真机启动 / U2 WebView 渲染 / U3 PICK·DRAW / U4 真实 DSH / U5 设备控制 → **5 项** | 5 项全覆盖 | **PASS** |
| F8 | 附带核对：Kotlin 行数与版本锚点 | 3764 行 / 16 .kt | 逐文件 `wc -l` 求和 → **3764**（主源 15 个 3285 + 测试 479）；MainActivity 91、KernelTest 479、`git -C _repo log --oneline -1` → `18c7bbc` | 3764 / 16 / 91 / 479 / 18c7bbc | **PASS**（逐文件行数与 D-05 列举的 14 个数字逐一吻合） |

---

## 三、缺陷清单（按严重度）

> 严重度定义：**S1 阻断**（数字/清单/版本类事实错误，会误导后续开发）→ S2/S3/S4。本次 **S1 = 0、S2 = 0、S3 = 0**。

| # | 严重度 | 文件:行 | 期望 | 实际 | 影响 |
|---|---|---|---|---|---|
| E-1 | **S4（低）** | `功能日志.md:75` | `155 = 77 + 77 + 1` 的括注应解释为「辅助模块 `test/qa-helpers.mjs` 被 runner 计为 **1 个文件级用例**」 | 原文「（辅助模块被 runner 计为**零用例**文件）」—— 与同一行的 `+1` 自相矛盾。实测：目录模式下 TAP 多出且仅多出一条 `test\qa-helpers.mjs`（`comm` 差集只有这一条），即辅助模块贡献 **1** 而非 0。数字 155 本身正确 | 仅解释性措辞有误，不影响任何计数结论 |
| E-2 | **S4（低）** | `开发过程恢复.md:61` | 目录树中 README 的实际位置：`qyra-fusion/README.md`（内核子目录根） | 原文挂在 `qyra-fusion/docs/` 行下写「（历史遗留 README.md **在此**，非根 README）」；`qyra-fusion/docs/` 实测只有 `40-dev-summary.md` 与 `contract.md`，无 README | 位置表述偏差；**不影响第 8 条「根目录无 README → 豁免」的结论**（该结论本身正确且已在 §7.1 落纸） |
| E-3 | **建议（不计缺陷）** | `UI设计规范.md` 全文 | 规范提到「走查清单」为一等项 | 目前以 §九「已验证／未验证（收尾核对）」+ §一「设计不变量」承载，**未单列成章节名「走查清单」**。内容实质齐备（含未验证项与补验要求），判定仍为 PASS | 若规范审阅方按章节名核对，可能被问询；建议下轮加一个 `§ 走查清单` 标题即可，无需改内容 |

> 无 S1/S2/S3 项。**未发现任何数字、清单、版本号、token、未验证项数量的事实性错误。**

---

## 四、路由判定

**→ Engineer（仅需 2 处 S4 级措辞/位置订正）**

- 依据：规范 9 条全 PASS、事实抽查 8 组全 PASS、S1/S2/S3 = 0；唯一存在的是 E-1、E-2 两处**低严重度表述不准**（均不改变任何数字与结论）。
- 待办（给 Engineer，各 1 行改动，不改其它内容）：
  1. `功能日志.md:75` 括注改为「辅助模块作为 1 个文件级用例计入」；
  2. `开发过程恢复.md:61` 把 README 说明移出 `docs/` 行，改注为 `qyra-fusion/README.md`。
- 若主理人认为 S4 可豁免，可直接判 **NoOne**；从「数字全部对得上」这一实质目标看，本套文档已可交付。

> **需主理人同步处理的一件事**：本次审核报告按指令落在 `docs/50-doc-review.md`，它使根 `docs/` 由 7 份变 8 份，而 `功能日志.md:78`（行 48）与 `开发过程恢复.md:74` 均记「docs/ 七份」。这不是文档缺陷（审核时点的 7 份清单是准确的），但两份文档的该行需在下次 D-xx 追加时补一句，否则会变成「文档与现状不符」。建议由 Engineer 在 D-08 记录里带一句。

---

## 五、总评（一句）

**这套开发文档「数字全对、口径统一」——7 份记录、49 条功能行、155/16 测试数、14/19 文件数、3764 行、713,676 B、证书指纹、全部 UI token 与 `styles.css` 逐字节吻合，仅剩两处不影响任何结论的措辞小疵，可判交付。**

---

### 附：本次实际执行的核对命令（可复跑）

```bash
ls -la QyraAI/ QyraAI/开发文档/ QyraAI/docs/
ls android/app/src/main/kotlin/com/qyra/ai/kernel/*.kt | wc -l          # 14
find qyra-fusion/src -type f | wc -l                                    # 19
grep -nE 'versionName|versionCode' android/app/build.gradle.kts          # :27 :28
cat qyra-fusion/package.json                                            # 0.1.0
ls -l dist/                                                             # 713676
keytool -list -v -keystore .signing/qyra-release.p12 \
        -storetype PKCS12 -storepass *** -alias qyra | grep SHA256      # CD:AB:5F:7F…4A:3D:EE
cd qyra-fusion && node --test                                           # 155/155
cd android && JAVA_HOME=…/jbr-17.0.14 ./gradlew :app:testDebugUnitTest \
        -Pandroid.overridePathCheck=true --offline                      # 16 / 0 fail
grep -o '#[0-9a-fA-F]\{3,8\}' qyra-fusion/public/styles.css | sort | uniq -c
sed -n '4,22p' qyra-fusion/public/styles.css                            # :root token 实测
git -C _repo log --oneline -1                                           # 18c7bbc
for f in android/app/src/**/*.kt; do wc -l "$f"; done                   # 合计 3764
```

---

## 六、第二轮回归（只核返工项，未重审全篇）

> 触发：Engineer 按 §三 E-1／E-2 与「docs 份数」订正后追加 `D-08`。本轮只验返工与副作用，前五节结论保留不改。
> 复核时间：2026-12-07（同一会话第二轮）

| # | 返工项 | 判定 | 证据（实测） |
|---|---|---|---|
| R1 | `功能日志.md` 的 `155 = 77 + 77 + 1` 括注消除「零用例」矛盾 | **PASS** | `功能日志.md:75` 现文「**155 = 桌面自测 77 + QA 用例 77 + 1 条文件级用例**（零用例的辅助模块在目录模式下被计为 1 条用例）」。与第一轮实测机制一致：`test/qa-helpers.mjs` 自身 `test(` 出现 **0** 次，但目录模式下 TAP 额外产出且仅产出一条 `test\qa-helpers.mjs`，即贡献 **1** 条文件级用例。原「计为零用例」与 `+1` 的自相矛盾已消除 |
| R2 | 恢复文档目录树 README 指向 `qyra-fusion/README.md`，且「源码根无 README → 豁免」未变 | **PASS** | `开发过程恢复.md:61` 已把 README 提为 `qyra-fusion/` 下独立树节点：「内核子目录 README（仓库根 `_repo/README.md` 另有一份；源码根…本身无 README → 按规范豁免）」；`:62` 为 `docs/ 40-dev-summary.md contract.md（40 在此，不在根 docs）`。§7.1（`:146-149`）豁免说明保留并细化。事实核对：根 `README.md` **不存在**（`ls` 报 No such file）；`qyra-fusion/README.md` 8,597 B、`_repo/README.md` 2,836 B **均真实存在**，新增表述无臆造 |
| R3 | docs 计数为**八份**且含 `50-doc-review.md`，并注明 40 在 `qyra-fusion/docs/`（两处都要） | **PASS** | ① `功能日志.md:78`（行 48）→「根 `docs/` **八份**（…50 QA 报告 / **50 文档审核** / 60 APK）」+「**`40-dev-summary.md` 不在根 `docs/`，实际位于 `qyra-fusion/docs/40-dev-summary.md`**」；② `开发过程恢复.md:75-77` →「八份：…50-qa-report 50-doc-review 60-android-apk」+「（40-dev-summary.md 不在根 docs，实际位于 `qyra-fusion/docs/`）」。实测 `ls docs/` = **8** 个文件：`00-recon / 10-analysis / 11-prd / 20-architecture / 30-plan / 50-doc-review / 50-qa-report / 60-android-apk`；`ls qyra-fusion/docs/` = `40-dev-summary.md`、`contract.md`。**两处均已改，无遗漏** |
| R4 | 恢复文档「未读项」已无「40 不存在」错误说法 | **PASS** | `开发过程恢复.md:178`（④ 未读项）现文「…未全文精读；根 `docs/` 无 40，实际位于 `qyra-fusion/docs/40-dev-summary.md`（亦未读）；WebView 内渲染（U2）、浏览器像素复核（U7）亦未验证」。**该行已无「不存在」字样**，且把 40 正确挂为未读项 |
| R5 | `D-08` 四类齐全，且未篡改 `D-07` 历史原文 | **PASS** | `D-08`（`开发日志.md:116-126`）：**新增功能** `:121`（「无（纯文档订正，未改任何代码）」）、**出现的问题** `:122`（4 条）、**已修复** `:123`（4 条一一对应）、**未修复** `:124`（「无新增」+ 40 全文未读）——**四类齐全**，另附 `版本影响`/`验证证据`。`D-07`（`:104-112`）与第一轮逐字比对**完全一致，未被改写**；索引表 `:30` 为**新增 D-08 行**（追加，非覆盖）。记录总数 7 → **8** 条 |
| R6 | 全局残留扫描 | **PASS（有 3 处历史引述，均已标注）** | 见下表 |

### 6.1 残留扫描结果（`开发文档/` 全域）

| 模式 | 命中 | 判定 |
|---|---|---|
| `grep -n "七份"` | **2 处，全在 `开发日志.md`**：`:110`（D-07 历史原文「`docs/` 现有 `00/10/11/20/30/50/60` 七份」）、`:122`（D-08「原文写「七份」」= 显式标注） | **可接受**：均属历史引述；`:122` 已标注并纠正。`开发日志` 自身硬规则为「只追加、不改历史」，改 `:110` 反而违规 |
| `grep -n "\*\*不存在\*\*"` | **0 命中** | **PASS**（按要求归零） |
| 补充：`grep -n "不存在"`（宽口径） | 6 处，逐条判读均正确或无碍：`UI设计规范.md:6`（「不存在两套样式」，无关语义）、`功能日志.md:135`（「根 README 不存在 → 按规范豁免」，**正确**）、`开发过程恢复.md:148`（§7.1「源码根目录不存在 README」，**正确**）、`开发日志.md:110`（D-07 历史原文「`40-dev-summary.md` **实际不存在**」——D-08 ④ `:122`／`:123` 已显式纠正为「根 docs 无 40，实际在 `qyra-fusion/docs/`」）、`开发日志.md:111`／`:126`（正常表述） | **可接受**：唯一含旧口径的是 D-07 历史行，属「只追加」保护范围且**已被 D-08 标注纠正**，不构成 FAIL |

### 6.2 回归副作用检查（防改坏）

| 项 | 实测 | 判定 |
|---|---|---|
| `开发文档/` 仍为 4 个 md（第 9 条不受影响） | `ls 开发文档/*.md \| wc -l` → **4** | PASS |
| 功能日志状态值未漂移 | `已完成 38 / 部分 3 / 未实现 4 / 未验证 4` = 49（与第一轮同） | PASS |
| 开发日志四类结构完整 | 8 条记录；四类标签各 **9** 处 = 8 记录 + 1 追加模板 | PASS |
| 核心数字未漂移 | `155/155`、Android `16`、kernel `14`、src `19`、`3764` 行、`713,676 B`、`1.0.0`／`0.1.0` —— 与第一轮实测逐一一致 | PASS |
| 第一轮 17 项结论仍成立 | §一／§二 未被本轮动作推翻（本轮仅追加文档、未动代码／token／测试） | PASS |

### 6.3 第二轮最终路由

**→ NoOne**

- 4 处返工 **全部落实**（R1–R4），`D-08` 记录规范合规（R5），残留仅 3 处受「只追加不改历史」保护的引述且已标注（R6）。
- 无新增缺陷，无回归破坏；第一轮 S1/S2/S3 仍为 0。
- **结论：可交付。** 建议后续维护性提示（非缺陷、不阻塞）：`D-07:110` 的「七份／40 实际不存在」在不违反「只追加」的前提下保持原样即可，其时效性已由 `D-08` 承接。
