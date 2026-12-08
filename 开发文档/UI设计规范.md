# UI设计规范 · QyraAI 2.3

> 位置：`<项目源码根>/开发文档/UI设计规范.md`
> **本文件已于 2026-12-08 整篇重写**。旧版描述的是「Web 控制台三栏 + 审批弹层 + 预览三模式」（依据 `qyra-fusion/public/styles.css` 498 行实测值），那套代码在工作树重建时已按用户指令清除，旧规范一并作废；需要追溯请看备份 `_backup/QyraAI-2026-12-08-before-rebuild/开发文档/UI设计规范.md`。
>
> **唯一权威来源（两份，必须同值）**
> - Dart 侧：`flutter/lib/qyra/theme/qyra_brand.dart`（＋复用 dsh-Go 的 `flutter/lib/ui/theme/*`）
> - Kotlin 侧：`android/app/src/main/java/com/qyra/ai/ui/theme/QyraTheme.kt`
>
> 改视觉 → 先改这两处令牌 → 再改页面 → 回写本文件 → 在 `开发日志.md` 追加记录。**禁止在页面里写裸色值和裸半径。**

---

## 一、适配范围（硬边界）

| 项 | 结论 | 依据 |
|---|---|---|
| 手机 | **必须**：顶部两级导航栏 + 单栏内容 + 底部输入容器；侧边栏是**抽屉** | `QyraRoot` 的 `maxWidth < 720dp` 分支；实测 `docs/shots/v22-chat.png` / `v22-drawer.png` |
| 平板 | **必须**：顶部导航栏 + **侧边栏常驻 264dp** + 内容限宽 860dp | 同分支另一侧；实测 `docs/shots/v22-tablet.png` |
| 桌面 / 网页 | **不做**。不采用 dsh-Go 的 `site/`、`docs-site/`、`assets/web/` 那套网页布局 | 用户明确要求「不要采用 dsh-Go 的网页设计」 |
| 底部 Tab | **不做**。Tab 一律在顶部；设置不是 Tab，是覆盖页 | 用户要求「所有 Tab 标签集中到顶部形成统一导航栏」 |
| 三栏 | **不做**。平板最多「侧栏 + 内容」两栏 | 手机/平板两档的取舍 |
| 横竖屏 | 靠 `configChanges` 自行处理，不重建 Activity | `AndroidManifest.xml` |

---

## 二、设计原则（五条，违反即缺陷）

1. **层次靠材质，不靠阴影。** 页面是渐变底，浮起来的（顶栏、输入条、弹层）是真模糊玻璃；躺在页面上的（卡片、胶囊）是半透明填充 + 细线。禁止用 elevation 堆叠表达层级。
2. **细线是骨架。** 卡片 / 胶囊 / 输入框一律 0.8–1px 描边。它比阴影安静，在深底上比纯色块清楚。
3. **连续圆角，五档到底。** 只允许 6 / 10 / 14 / 20 / 28（+ 胶囊），不手写半径。
4. **动效安静、短、跟手。** 反馈类 ≤160ms，结构类 240–340ms，环境类 2.4s 一轮。系统开了「移除动画」就全部归零。
5. **状态不许撒谎。** 后端没接就写「未接入 / 未接管 / 未配置」，用琥珀色点。**禁止用绿色点表示未验证的运行态。**

---

## 三、色彩令牌

### 3.1 品牌基色（本轮全新设计，与 dsh-Go 的雾蓝、AiCode 的默认蓝都不同）

| 令牌 | 值 | 用途 |
|---|---|---|
| `QyraBrand.seed` / `QyraTokens.Seed` | `#6D5BFF` | 主色。实心按钮、选中指示、品牌渐变起点 |
| `QyraBrand.accentCyan` / `QyraTokens.Cyan` | `#35D6E8` | 副色。只用于渐变、状态点、高光描边；不做大面积填充 |
| 品牌渐变 `Gradient` | `#7A5CFF → #4E6BFF(55%) → #22D3EE` | 标识底板、图标底片、发送键、选中底片 |
| 高光青 | `#9FF6FF` | 标识内的插入符、终端提示符 |

> Dart 侧强调色不是硬编码 11 级色阶，而是 `AppAccent.derive(#6D5BFF)` 用 OKLCH 现场推导浅/深两套（seed / pressed / container / onContainer / bubble / glow，以及 dark 对应项），保证对比度可预测。Kotlin 侧只用到 seed / cyan / gradient，其余语义色取 Material3 dark/light scheme。

### 3.2 深色（默认）

| 令牌 | 值 |
|---|---|
| 页面底渐变 | `#0B0E14 → #111726 → #0A1018` |
| surface（卡片/导航） | `#111726`（卡片用 72% 不透明度） |
| surfaceVariant | `#171D2C` |
| onSurface | `#E8ECF6` |
| onSurfaceVariant | `#9AA4B8` |
| outline | `#2A3145` |

### 3.3 浅色

| 令牌 | 值 |
|---|---|
| 页面底渐变 | `#F6F7FB → #EFF2FA` |
| surface | `#FFFFFF` |
| surfaceVariant | `#EFF2F9` |
| onSurface | `#131722` |
| onSurfaceVariant | `#5B6478` |
| outline | `#DFE3EE` |

### 3.4 语义色（只用于状态，不做装饰）

| 语义 | 值 | 场景 |
|---|---|---|
| Warn | `#F5A524` | 未接入 / 未接管 / 未配置 |
| Danger | `#F2555A` | 错误、删除、危险确认 |
| Ok | `#3DD68C` | 已就绪、校验通过 |

### 3.5 对比度口径

- 正文 / 标签：≥ 4.5:1（WCAG AA）。
- 大字（≥18.66px 粗体或 ≥24px）：≥ 3:1。
- 主色实心底上的字：Dart 侧由 `AppAccent` 推导保证；Kotlin 侧一律白字（`onPrimary`），seed `#6D5BFF` 对白色为 5.4:1。
- **未做**：全部令牌两两组合矩阵。只验了关键配对，见 §十二。

---

### 3.6 模式色（2.1 新增，双模式的唯一视觉差异来源）

| 模式 | 渐变 | 用途 |
|---|---|---|
| 内置 DeepSeek | `#7A5CFF → #4E6BFF` | 段控选中块、发送键、预设图标底片、插画、雾光、用户气泡 |
| AiQyll | `#0FA98F → #22D3EE` | 同上（同一组槽位，只换色相） |

> **几何、圆角、间距、字号、动效参数在两种模式下完全相同**——模式差异只允许出现在「色相 + 文案 + 预设内容」三处。任何"另一种模式换个布局"的改法都算破坏统一性。

## 四、字体与字号

| 角色 | Dart 侧 | Kotlin 侧 | 字号 / 行高 |
|---|---|---|---|
| 展示标题 | `AppType.display(size:)` | `titleLarge` | 22 / 30（首页主标题收窄到 22，让三卡同屏） |
| 页面标题 | `theme.textTheme.titleLarge` | `titleLarge` | 19 / 26，SemiBold |
| 卡片标题 | `titleMedium` | `titleMedium` | 15 / 22，SemiBold |
| 正文 | `chatBody` / `bodyMedium` | `bodyMedium` | 14 / 22；聊天气泡行高 1.62 |
| 辅助文字 | `bodySmall` | `bodySmall` | 12.5 / 19 |
| 微标签 | `labelSmall` | `labelSmall` | 11 / 15，字距 +0.3 |
| 等宽（路径/日志/键值） | `AppType.mono` | `MonoFont` + 12–12.5sp | 行高 1.5–1.55，关闭 liga/calt |

字体族：正文走系统默认（CJK 由系统兜底）；等宽用 **JetBrainsMono**（`flutter/assets/fonts/`）；图标字形用 dsh-Go 的 `DshIcons`（**仅设计系统内部沿用，本轮页面图标一律用 Material 内置图标，避免搬运上游图形**）。

---

## 五、间距与圆角

| 间距 | 值 | 典型场景 |
|---|---|---|
| `gapXs` | 4 | 图标与文字、状态点与文字 |
| `gapSm` | 8 | 卡内元素、气泡与头像 |
| `gapMd` | 12 | 卡片之间、卡内区块 |
| `gapLg` | 16 | 页面左右边距、卡内 padding |
| `gapXl` | 24 | 区块之间 |
| `gapXxl` | 32 | 空状态底部留白（×2 = 64，避免被输入条压住） |

| 圆角 | 值 | 场景 |
|---|---|---|
| xs | 6 | 极小徽标 |
| sm | 10 | 图标底片、键值块、主题三选 |
| md | 14 | 卡片、终端面板、会话项 |
| lg | 20 | 输入条、消息气泡 |
| xl | 28 | 弹层顶角、大面板 |
| 胶囊 | 高 / 2 | 状态胶囊 |

---

## 六、布局（2.2：顶部导航栏 + 侧边栏 + 覆盖页）

### 6.1 手机

```
┌ 状态栏内边距（宿主）──────────────────┐
│ ☰   ◉ QyraAI                            ⚙ │  48dp 身份行
│ ┌对话┐ 工作台  终端  会话                  │  Tab 行（四等分）
├──────────────────────────────────────────┤  0.8px 分隔线
│ 内容区（空状态 / 消息流，可滚动）             │
├──────────────────────────────────────────┤
│ ┌ 输入容器（玻璃，半径 28）──────────────┐ │
│ │ ● DeepSeek · 未接入 ›      模式与设置  │ │  状态行（可点 → 设置）
│ │ 问点什么…                          ↑  │ │  输入 + 发送
│ └──────────────────────────────────────┘ │
└──────────────────────────────────────────┘
```

### 6.2 平板

```
┌ 264dp 侧边栏 ─┬─ 内容区（限宽 860 居中）─────────┐
│ ◉ QyraAI       │ ☰ 去掉 ◉ QyraAI            ⚙ │
│ 主要            │ ┌对话┐ 工作台 终端 会话        │  ← Tab 按内容宽左对齐
│  对话(选中)     │                                │
│  工作台         │        内容 / 输入容器           │
│  终端           │                                │
│  会话           │                                │
│ 配置            │                                │
│  设置           │                                │
│  关于与来源      │                                │
│ ● AiQyll · 未接管│                                │
└────────────────┴────────────────────────────────┘
```

### 6.3 侧边栏（抽屉 / 常驻）

- 手机：`AnimatedVisibility` 左滑进入（340ms），遮罩 48% 黑 + 点击关闭；抽屉底 0.99 不透明（避免与顶栏字标透叠）。
- 平板：常驻 264dp，底 0.94，右侧 0.8px 分隔线。
- 分组只有两档：`主要`（四个 Tab）、`配置`（设置 / 关于与来源）；组标题 10.5sp、字距 0.6。
- 底部固定显示当前模式徽标（只读），切换入口在设置页。

### 6.4 覆盖页（仅设置）

设置是唯一的覆盖页：返回箭头 + 标识 22 + 标题 + 模式徽标；`BackHandler` 优先关它。

## 七、组件规范

| 组件 | 规格 | 约束 |
|---|---|---|
| 品牌标识 `QyraMark` / `QyraBrandMark` | 圆角底板（半径 0.29s）+ 白环（半径 0.225s，笔画 0.075s，缺口 24°）+ 尾钩（1.95× 环半径）+ 青色插入符 | 双端几何必须同值；`showPlate=false` 用于纯笔画场景 |
| 状态胶囊 `QyraStatusPill` | 7dp 圆点 + 11.5sp 文案，胶囊底 + 0.8px 线 | 颜色只能是 Warn / Danger / Ok；文案必须是事实而非形容词 |
| 卡片 `QyraCard` | 半径 14，填充 surface@72%，0.8px outline，padding 16 | 不用阴影；内部区块用 `surfaceVariant@45%` 分块 |
| 键值行 `QyraKeyValue` | 左 12.5sp 灰标签，右 12.5sp 等宽值 | 值必须可核对；未知一律「—」 |
| 预设卡 `_PresetCard` | 40dp 渐变图标底片 + 标题 14.5 SemiBold + 副文案 12（最多 2 行）+ 右箭头 | 按压 `scale 0.97 / 90ms` |
| 消息气泡 `_Bubble` | 最大宽 520，半径 20；用户侧品牌紫 92% + 青 35% 描边，助手侧白 6% | 首现上移 8dp + 淡入，前 8 条错峰 30ms |
| 思考态 `_ThinkingBubble` | 3 颗 6dp 点，2.4s 呼吸 | 只在等待时出现，不循环播放空占位 |
| 输入条 `_Composer` | 玻璃胶囊，TextField 1–5 行，发送键 40dp 圆形渐变 | 按压 `scale 0.92 / 90ms`；无内容或等待中不发 |
| 终端面板 | 深底 `#0B0E14` + 三色点 + 等宽行 + 提示符 `#7A9BFF` | 未接管时输入禁用并写明原因 |
| 顶部导航栏 `TopNavBar` | 48dp 身份行（菜单/标识 26/字标/设置）+ Tab 行 + 0.8px 线 | 状态栏内边距由它负责；手机菜单按钮只在 `< 720dp` 出现 |
| Tab 胶囊 `TabPill` | 图标 15 + 文案 12.5，横向 12dp 内边距，选中渐变底 + 白字 | 手机 `weight(1f)` 等分；平板按内容宽左对齐；**选中色必须取当前模式** |
| 侧边栏 `Sidebar` | 264/280dp，分组标题 + 条目（图标 18 + 文案 13.5），底部模式徽标 | 手机 `opaque=true`；选中态用模式渐变（85% 不透明） |
| 模式选项 `ModeOption` | 左色条 4×30 + 名称 + 状态 + 说明 + 选中对勾，选中带渐变描边 | 只在设置页出现；点击即切换并反向通知 Flutter |
| 输入容器 `_ControlDock` | 玻璃 sheet（半径 28），两行：状态行 / 输入+发送 | **不再放模式切换与功能入口**（2.2 已上移） |
| 状态行 `_StatusRow` | 6dp 点 + `模式 · 状态` + `›` + 右侧「模式与设置」 | 只读；点击进设置，不许在这里直接切模式 |
| 模式段控 `_ModeSwitch` | 固定宽 156、高 34，两段等分，指示块 `AnimatedAlign` 滑动 340ms | **必须固定宽**：`LayoutBuilder` 在 `Row` 里会拿到无限宽约束 |
| 状态胶囊 `_StatusPill` | 6dp 点 + `模式 · 状态`（等宽 11.5），可压缩省略 | 文案必须是事实（未接入 / 未接管） |
| 模式徽标 `ModeBadge` | 渐变描边胶囊 + 模式名（Compose 侧） | 每个覆盖页右上必带 |
| 功能入口 `_ActionChip` | 图标 17 + 文案 10.5，等分，触控高 40 | 四个，不多不少；新增入口先问是否破坏"单一容器" |
| 空状态 `QyraOrbitArt` | 三层同心轨道（0.22 / 0.30 / 0.38s）+ 公转星点 + 呼吸光核（0.085±0.012s） | 周期 2.4s；系统减弱动效时停在静止帧 |

---

## 八、动效

取 dsh-Go 的 `AppMotion`（`flutter/lib/ui/theme/motion.dart`）作为唯一令牌源；Kotlin 侧只镜像前四档时长。

| 场景 | 时长 | 曲线 |
|---|---|---|
| 按压缩放（0.97 / 0.92） | 90ms | `glide = Cubic(0.32, 0.72, 0, 1)` |
| 淡入淡出、图标切换 | 160ms | `Easing.standard` |
| 列表项进出、首现上移 8dp | 240ms | `emphasizedDecelerate`（进场） |
| 折叠展开 | 280ms | `easeInOutCubic` |
| 胶囊变形 / 抽屉落位 / 导航切换 | 340ms | `Easing.standard` |
| 页面级过场 | 480ms | `Easing.standard` |
| 环境呼吸（思考点、光核） | 2400ms | 正弦 |
| 逐项错开 | 30ms × 前 8 项 | — |
| 模式切换（段控滑动 / 色相过渡） | 340ms | `Easing.standard`（`AppMotion.emphasized`） |
| 覆盖页进入 / 退出 | 340 / 240ms | 上滑 1/14 高度 + 淡入 |
| 抽屉进入 / 退出 | 340 / 240ms | 水平滑入 + 遮罩 160ms 淡入 |
| Tab 切换 | 240ms | 内容淡入 + 上移 1/40 高度 |

**规则**：回弹曲线（`SpringCurve`）只喂位移与缩放，**不喂透明度**；`MediaQuery.disableAnimations` 为真时所有时长取 0，循环动画停在静止帧（`QyraOrbitArt`、`_ThinkingBubble` 已处理）。

---

## 九、素材规范（本轮全部重新设计）

| 要求 | 落地 |
|---|---|
| 不复用上游成品图 | **未使用** dsh-Go 的 `assets/tiles`、`assets/pets`、`assets/star`、`assets/islands` 等任何成品图；也未使用 AiCode 的 `art/` |
| 应用图标 | 自绘自适应图标三件套：渐变底（`#7A5CFF→#4E6BFF→#22D3EE`）+ 顶部 8% 白色高光 + 白环 Q + 青色插入符；`monochrome` 复用前景 |
| 品牌标识 | Canvas 绘制（双端同一几何），无位图 |
| 空状态插画 | Canvas 绘制「三轨道 + 星光核」，寓意三个执行后端 |
| 字标 | `Qyra` 实心 + `AI` 走品牌渐变（`ShaderMask`） |
| 后续空态 / 错误态 / 引导插画 | 同样只能用代码或矢量绘制，**禁止第三方图库** |
| 图片素材体量 | 当前 APK 体积主要来自 dsh-Go 的 `assets/`（12 MB）与 Flutter debug 引擎，不是新素材 |

---

## 十、双端一致性映射（改一处必须同步另一处）

| 概念 | Dart（`qyra_brand.dart`） | Kotlin（`QyraTheme.kt`） |
|---|---|---|
| 主色 | `QyraBrand.seed` `#6D5BFF` | `QyraTokens.Seed` |
| 副色 | `accentCyan` `#35D6E8` | `Cyan` |
| 深底 | `pageDark` 三停点 | `DarkBg` / `DarkBgAlt` |
| 浅底 | 内联 `#F7F8FD → #EFF2FA` | `LightBg` `#F6F7FB` |
| 断点 | `tabletBreakpoint = 720` | `TabletBreakpoint = 720.dp` |
| 内容最大宽 | `maxContentWidth = 860` | `MaxContentWidth = 860.dp` |
| 间距 | `gapXs…gapXxl` | `GapXs…GapXxl` |
| 圆角 | `AppShape` 五档 | `RadiusSm…RadiusXl` |
| 时长老四档 | `AppMotion.press/quick/standard/emphasized` | `PressMs/QuickMs/StandardMs/EmphasizedMs` |
| 模式 id | `QyraMode.id`（`deepseek` / `aiqyll`） | `QyraMode.id`（同值，走 `qyra/host` 通道） |
| 模式渐变 | `QyraMode.gradient` | `QyraMode.colors`（逐值相同） |

> 已知待收敛：浅色页面底 Dart 侧写的是 `#F7F8FD`，Kotlin 侧 `#F6F7FB`，肉眼不可辨但**属于不严谨**，下次改色时统一为 `#F6F7FB`。

---

## 十一、可访问性

| 项 | 现状 |
|---|---|
| 语义标签 | 导航项、图标按钮已给 `contentDescription`；Flutter 侧图标按钮部分缺 |
| 触控区 | 导航项 ≥ 48dp；发送键 40dp（**偏小，待提到 44dp**） |
| 减弱动效 | 已实现（系统开关 → 时长归零 + 循环动画停帧） |
| 高对比度 | 复用 dsh-Go `GlassSurface` 的高对比度退化逻辑（玻璃 → 不透明磨砂纸） |
| 200% 字号 | **未走查** |
| TalkBack | **未走查** |
| 深浅色全组合对比度 | **未建立矩阵**，只验了关键配对 |

---

## 十二、已验证 / 未验证

**已验证**（证据在 `docs/shots/` 与 `开发日志.md` D-10）
- 手机 390×844 与平板 1024×768 两档布局（Dart 单测 **5/5** + 模拟器实拍 `docs/shots/v21-*.png`）。
- 2.1 的单一容器、双模式联动、四个覆盖页、返回键拦截：release 包在 x86_64 模拟器上实测。
- 2.2 的顶部导航栏、抽屉（分组/选中态/遮罩）、平板常驻侧栏、设置页运行模式单选：模拟器两档实测（`v22-*.png`）。
- 深色为默认口径；外观三态切换即时生效。
- 状态栏 / 手势条 / 平板任务栏三处内边距正确（曾全部踩空，已修）。

**未验证**（不得当作已完成）
- 真机玻璃模糊观感（模拟器软件 GL 走降级填充）。
- 平板真机、横屏、折叠屏铰链。
- 键盘弹起时的滚动避让（`adjustResize` 已配，未实测）。
- 200% 字号、TalkBack、全组合对比度。

---

## 十三、变更流程

1. 改令牌：先改 Dart 与 Kotlin 两处令牌文件；
2. 改页面：只引用令牌，不写裸值；
3. 回写本文件对应表格（含「双端一致性映射」）；
4. 在 `开发日志.md` 追加一条记录（新增功能 / 出现的问题 / 已修复 / 未修复 四类齐全），并在 `功能日志.md` 更新对应行状态；
5. 跑 `flutter test test/qyra_shell_layout_test.dart` 与 `./gradlew :app:assembleDebug`，两项都过才算改完。

---

## 十四、2.3 输入链路与「模型与参数」面板（增量，不改前十三章任何值）

> 本章记录 2.3 新落地的数值，全部为**实现里的真实常量**。改这些值必须同步 `开发日志.md`，并在 `功能日志.md` 改对应行状态。

### 14.1 附件菜单（三项）

| 项 | 值 |
|---|---|
| 菜单宽 | 240dp；`textScale > 1` 时为 `min(240 × clamp(scale,1,1.5), 屏宽 − 32)` |
| 单项高 | 48dp = 图标块 32 + 上下 padding 8×2；**行高必须锁 `TextStyle(height: 1.15)`**（title 15.5 + 间隔 1 + subtitle 12.1 = 28.6 ≤ 32）；不锁会因 CJK fallback 涨到 34.6 → tile 51 → 菜单 177 |
| 菜单高 | 165dp = 卡片 padding 12 + 3×48 + 分隔线区块 9 |
| 分隔线 | 1dp、`outline@0.9`、外边距 `h8 / v4`，位于第 2、3 项之间（图像流 vs SAF 文档流，失败模式不同） |
| 锚定 | `targetAnchor topLeft` / `followerAnchor bottomLeft` / `offset(0, −8)`（底边恒距坞顶 8dp，增高只向上长） |
| 进场缩放 | `0.90 → 1.0`，`alignment bottomLeft`；进场 240ms / 退场 160ms |
| 溢出保护 | `available < menuH + 8` → 滚动；`menuH` 用 `GlobalKey` 实测缓存（`didChangeMetrics` + `textScaler` 变化 + 每次重开各清一次）；量到 0 视为未测量；从未测到过用 **173** |
| 禁用态 | 标题 `onSurface@0.45`、副标题 `onSurfaceVariant` 100%、图标块去渐变改实底 `onSurface@0.10` + 图标 `onSurfaceVariant@0.55`；文案进副标题「已达 9 个上限，先删掉几个」 |
| 文案 | 「文件」/「文档 / 代码 / 压缩包，最多 9 个」；入口不可用时不写「支持任意文件」 |

### 14.2 附件卡

| 项 | 值 |
|---|---|
| 尺寸 | 64dp 方卡、`AppShape.radiusSm`(10) |
| 图片遮罩 | 整片 `Colors.white@0.12`（**不是**黑色遮罩；浅色遮罩下靠删除键深底反衬） |
| 内描边 | 0.8dp `white@0.18`，图片卡与非图片卡**同一常量同一绘制方式** |
| 删除键 | 视觉 16dp 圆 @ (2,2)，底 `#0B0E14@0.72`、0.8dp `white@0.32`、投影 `black@0.35 / blur 4 / offset(0,1)`、图标 12dp |
| 删除热区 | `Positioned(top:0, right:0)` + 24×24 `opaque`（实现为 576dp² 满格；hitTest 先判 `size.contains`，**负偏移的卡外部分不可点**） |
| 层级 | `Stack[ 图 → 预览 detector(Positioned.fill) → 删除热区(opaque) ]`；预览手势**不包整卡** |
| 卡片 key | `ValueKey(path)`（用 index 会在增删时复用错槽位，串图/进场动画不触发） |
| 非图片卡 | 类型图标 20 + 文件名尾部（`FittedBox(scaleDown)`，9sp `onSurfaceVariant`） |

### 14.3 全屏预览

| 项 | 值 |
|---|---|
| 遮罩 | `black@0.92`（平板 0.88） |
| 进出场 | 240ms 进 / 160ms 退；`reduced motion` 时 0 且不做 scale；图片 `scale 0.92→1.0` |
| 图片 | 圆角 `AppShape.radiusXs`(6)，`BoxFit.contain`，不放大超过 1× |
| 关闭键 | 视觉 40dp / 热区 44dp，`black@0.45` 底 + 0.8dp `white@0.18` |
| 页码 | 单图不渲染；2–6 圆点（未选 5dp `white@0.35`、当前 5×16 `white@0.92`）；≥7 文字胶囊 `black@0.55` h24 radiusXs `3 / 12` |
| 手势 | 双击 2.4×、pinch 1–4×；`scale > 1.02` 时 `PageView` 切 `NeverScrollableScrollPhysics`；下拉 >96dp 或 >700dp/s 关闭；点四周 letterbox 关闭（解 `ui.Image` 尺寸按 contain 算矩形），点图片本体不关闭 |
| 无障碍 | 图片 `image` + 「图片，第 i 张，共 n 张，文件名 x」；页码 `liveRegion`；三条 `customSemanticsActions`：放大 / 还原 / 关闭 |

### 14.4 拖拽（≥720dp 才受理）

| 项 | 值 |
|---|---|
| 禁止态 | 1dp `scheme.error`(#F2555A)@0.72，**内部不填充** |
| 可放置 | 1dp `mode.gradient.last@0.65` + 内部 `@0.10` 填充 |
| 退出 | 120ms 回常态 |
| 文案 | 可放「松手加入附件（还可添加 N 个）」；超限「已达 9 个上限，先删掉几个」；落地超量「已达 9 个上限，N 个未加入」 |
| 手机档 | **不注册、不出现任何拖拽痕迹**（收不到 `ACTION_DRAG_ENTERED` 就等于没有这个功能） |

### 14.5 QyraPanel（两档，单点判定，禁止插值）

| 项 | 档 A（API31+ 且抓到快照） | 档 B（API26–30 或抓图失败） |
|---|---|---|
| 遮罩 | 0.72（手机）/ 0.60（平板） | 0.80 |
| 模糊背景 | `PixelCopy(window)` → 缩 1/10 → `BlurEffect(48,48,Clamp)` 挂在**快照 Image** 的 `graphicsLayer` 上 | 无 |
| 面板填充 | `surface@0.15`（浅色 `White@0.55`） | `surface@0.78` |
| 顶部压暗 | `0.22 → 0.08 → 0`（浅色 0） | `0.35 → 0.12 → 0` |
| 头尾垫层 | 各一层 `surface@0.42 → 0.06` 纵向渐变（120dp） | 不需要 |
| 描边 | 1dp 渐变 `white 0.25/0.06/透明` + 0.8dp `white@0.10` 内描边 | 仅 1dp 渐变 |
| 滚动区底部渐隐 | 0.60 | 0.92 |

**可读性红线**：面板区域内最亮 1% 像素的相对亮度 **≤ 0.045**；正文与 10.5–12.5sp 辅助文字对比 **≥ 4.5:1**。15% 只出现在卡片缝隙/头尾，正文必须坐在 `QyraCard(surface@0.72)` 或头尾垫层上。

> **不允许**用「加大 fill alpha」去救模糊失败——那会同时破掉 0.15 的定稿与对比度红线。抓图失败的信号：`result != SUCCESS`、全黑/全透明、12×12 采样单色，三者任一即降档 B。

### 14.6 面板里的一行历史教训（留给下一个人）

真模糊只负责「看得到背后的形状」，不负责「隔着玻璃读字」。遮罩一旦为了观感降到 0.45，最亮 1% 像素就从 0.043 抬到 0.08 以上，面板里 80% 的小字（10.5–12.5sp）当场回到不可读——而这正是这个面板的主要文字档。若真机觉得像"黑屋子"，应调 `0.15 → 0.20` 并重算垫层，**不是**降遮罩。
