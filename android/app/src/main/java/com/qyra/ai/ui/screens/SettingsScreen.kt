package com.qyra.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.components.QyraBrandMark
import com.qyra.ai.ui.components.QyraCard
import com.qyra.ai.ui.components.QyraKeyValue
import com.qyra.ai.ui.components.QyraStatusPill
import com.qyra.ai.ui.config.QyraBalanceApi
import com.qyra.ai.ui.config.QyraBalanceHub
import com.qyra.ai.ui.config.QyraBalanceState
import com.qyra.ai.ui.config.QyraConfig
import com.qyra.ai.ui.config.QyraModelCatalog
import com.qyra.ai.ui.config.QyraModelOption
import com.qyra.ai.ui.config.QyraModelProbe
import com.qyra.ai.ui.config.QyraModelOptions
import com.qyra.ai.ui.config.QyraModels
import com.qyra.ai.ui.config.QyraSkill
import com.qyra.ai.ui.config.modelLabel
import com.qyra.ai.ui.theme.MonoFont
import com.qyra.ai.ui.theme.QyraTokens
import com.qyra.ai.ui.theme.qyraStatusColor
import kotlinx.coroutines.delay

/**
 * 设置页。
 *
 * 2.8 重排：**外观 → 连接与密钥 → 能做什么 → 开源与来源 → 应用信息**。
 *
 * 「连接与密钥」从「模型与参数」面板搬到这里的理由：密钥是**一次性、装完就忘**的
 * 东西，而面板是"调参数"的地方（温度、Top-P 会反复动）。两者放一起，用户每次
 * 微调温度都要先绕过一屏密钥字段；而第一次上手时又要先找到那个半屏面板。
 * 模型选择跟着密钥一起过来 —— 它俩是同一个决定（"用哪个端点上的哪个模型"）。
 *
 * 「模型与参数」面板里仍然保留温度 / Top-P / Token 上限，那是另一件事。
 */
@Composable
fun SettingsScreen(
    dark: Boolean,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    mode: QyraMode,
    config: QyraConfig,
    onConfigSave: (QyraConfig) -> Unit,
    /** 拉到真实模型列表后交给宿主落盘（Composable 不直接碰 SharedPreferences）。 */
    onModelsSave: (List<QyraModelOption>) -> Unit,
    skills: List<QyraSkill>,
    onSkillsSave: (List<QyraSkill>) -> Unit,
    /** 把技能正文送进对话输入框（由宿主经通道发给 Dart）。 */
    onInsertSkill: (QyraSkill) -> Unit,
) {
    val context = LocalContext.current
    // 版本号从 PackageManager 读：写死的字符串一定会过期（2.4 的界面上就是 2.3.0 (5)），
    // 而 build.gradle.kts 里的 versionName/versionCode 是唯一真源。
    val versionName = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "—"

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = QyraTokens.GapLg),
            verticalArrangement = Arrangement.spacedBy(QyraTokens.GapMd),
        ) {
            // ① 外观：唯一会反复改的项，放最上面。
            QyraCard {
                Text(
                    text = "外观",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(QyraTokens.GapMd))
                Row(horizontalArrangement = Arrangement.spacedBy(QyraTokens.GapSm)) {
                    ThemeChoice("跟随系统", 0, themeMode, mode, onThemeModeChange, Modifier.weight(1f))
                    ThemeChoice("深色", 1, themeMode, mode, onThemeModeChange, Modifier.weight(1f))
                    ThemeChoice("浅色", 2, themeMode, mode, onThemeModeChange, Modifier.weight(1f))
                }
                Spacer(Modifier.height(QyraTokens.GapSm))
                Text(
                    text = "对话页的玻璃材质会随深浅色自动切换明暗，不需要单独设置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ② 连接与密钥：装完只需填一次，但它决定了"能不能说话"，排在能力说明之前。
            ConnectionSection(
                mode = mode,
                config = config,
                onConfigSave = onConfigSave,
                onModelsSave = onModelsSave,
            )

            // ③ 账户余额（2.9）：紧跟在密钥下面 —— 填完密钥最先想知道的就是"还剩多少钱"。
            BalanceSection(mode = mode, config = config)

            // ④ 技能：装完密钥之后最常回来改的地方（提示词越用越顺手）。
            SkillSection(
                mode = mode,
                skills = skills,
                onSkillsSave = onSkillsSave,
                onInsert = onInsertSkill,
            )

            // ④ 能做什么：讲能力，不逐条交代"哪些还没做"——那是对开发者的说明，不该占用户的地方。
            QyraCard {
                Text(
                    text = "能做什么",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "两种模式共用同一套版式与模型配置，区别在「怎么干」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(QyraTokens.GapSm))
                CapabilityRow("问答", "真接口、真流式，填一次密钥就能用", QyraTokens.Ok)
                CapabilityRow("执行", "本机 shell：ls / cat / grep / df 这类命令直接跑", mode.colors.last())
                CapabilityRow("会话", "落在本机，切走、重启都能捞回来", MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // ⑤ 开源与来源：声明性内容，段落压到三行以内。
            QyraCard {
                Text(
                    text = "开源与来源",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(QyraTokens.GapSm))
                Text(
                    text = "由 dsh-Go（AGPL-3.0，Dart UI 骨架与材质系统）与 "
                        + "AiCode / 13-Qyaill（GPL-3.0，容器与终端能力）合并重构。"
                        + "整体以 AGPL-3.0 发布，修改与分发需保留同样的许可与来源声明。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(QyraTokens.GapMd))
                Row(horizontalArrangement = Arrangement.spacedBy(QyraTokens.GapSm)) {
                    QyraStatusPill("AGPL-3.0", QyraTokens.Cyan, mono = true)
                    QyraStatusPill("dsh-Go", QyraTokens.Seed, mono = true)
                    QyraStatusPill("AiCode", QyraTokens.Seed, mono = true)
                }
            }

            // ⑥ 应用信息：品牌 + 构建事实，版本号从构建产物读。
            QyraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QyraBrandMark(size = 52.dp)
                    Spacer(Modifier.width(QyraTokens.GapMd))
                    Column {
                        Text(
                            text = "QyraAI",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "手机上的 AI 开发工作站",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(QyraTokens.GapMd))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), thickness = 0.8.dp)
                Spacer(Modifier.height(QyraTokens.GapSm))
                QyraKeyValue("版本", versionName)
                QyraKeyValue("当前模式", mode.label + " · " + mode.status)
                QyraKeyValue("包名", "com.qyra.ai")
                QyraKeyValue("内核契约", "qyra-contract/1")
            }

            Spacer(Modifier.height(QyraTokens.GapXl))
        }
    }
}

/**
 * 【连接与密钥】：API Key + Base URL + 一次点击的「测试连接」+ 模型选择。
 *
 * 三个刻意的设计：
 *
 * 1. **没有「保存」按钮**。设置页的修改一律即时生效（外观那一段就是先例），
 *    密钥再单独要求按一次保存，用户会以为别的地方也都没存。改完 500ms 自动落盘 ——
 *    防抖是为了别让每敲一个字符就写一次 SharedPreferences。
 * 2. **「测试连接」同时完成两件事**：验密钥 + 拉模型列表。分成两个按钮就会出现
 *    "测试通过但列表还是旧的"，而分开点两次又没人愿意干。
 * 3. **明文存储的提示不许软化**。这个界面上有眼睛图标、有"连通"的绿字，很容易
 *    让人以为它被安全地保管了；事实是它就躺在应用私有目录的 XML 里。
 */
@Composable
private fun ConnectionSection(
    mode: QyraMode,
    config: QyraConfig,
    onConfigSave: (QyraConfig) -> Unit,
    onModelsSave: (List<QyraModelOption>) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = mode.colors.last()

    var apiKey by remember { mutableStateOf(config.apiKey) }
    var baseUrl by remember { mutableStateOf(config.baseUrl) }
    var keyVisible by remember { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }
    var probeOk by remember { mutableStateOf(false) }
    var probeText by remember { mutableStateOf<String?>(null) }

    // 防抖落盘。`rememberUpdatedState` 是为了拿到**最新**的 config：
    // LaunchedEffect 的 key 只有这两个输入，config 变了它不会重启，
    // 直接引用会捕获旧值，于是点开设置页改完 A 再改 B 会把 A 的 fields 写回旧样子。
    val latestConfig by rememberUpdatedState(config)
    LaunchedEffect(apiKey, baseUrl) {
        val next = latestConfig.copy(
            apiKey = apiKey.trim(),
            baseUrl = baseUrl.trim().ifEmpty { latestConfig.baseUrl },
        )
        if (next.apiKey == latestConfig.apiKey && next.baseUrl == latestConfig.baseUrl) {
            return@LaunchedEffect
        }
        delay(500)
        onConfigSave(next)
        // 换了密钥 / 端点，上一次查到的余额就属于旧账户了：不清掉的话，
        // 新密钥下面会挂着一个 ¥110 —— 这是这类界面最典型的骗人方式。
        QyraBalanceHub.reset()
    }

    QyraCard {
        Text(
            text = "连接与密钥",
            style = MaterialTheme.typography.titleMedium,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "填一次就够，两种模式共用同一把密钥。",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QyraTokens.GapMd))

        OutlinedTextField(
            value = apiKey,
            onValueChange = {
                apiKey = it
                // 改了密钥，上一次的结论就作废：留着"连通"的绿字会骗人。
                probeText = null
                probeOk = false
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(text = "API Key", fontSize = 11.5.sp) },
            placeholder = { Text(text = "sk-…", fontSize = 13.sp) },
            singleLine = true,
            shape = RoundedCornerShape(QyraTokens.RadiusSm),
            textStyle = LocalTextStyle.current.copy(fontFamily = MonoFont, fontSize = 13.sp),
            visualTransformation = if (keyVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { keyVisible = !keyVisible }) {
                    Icon(
                        imageVector = if (keyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (keyVisible) "隐藏密钥" else "显示密钥",
                        modifier = Modifier.size(18.dp),
                        tint = accent,
                    )
                }
            },
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        OutlinedTextField(
            value = baseUrl,
            onValueChange = {
                baseUrl = it
                probeText = null
                probeOk = false
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(text = "Base URL", fontSize = 11.5.sp) },
            placeholder = { Text(text = "https://api.deepseek.com", fontSize = 13.sp) },
            singleLine = true,
            shape = RoundedCornerShape(QyraTokens.RadiusSm),
            textStyle = LocalTextStyle.current.copy(fontFamily = MonoFont, fontSize = 13.sp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )

        Spacer(Modifier.height(QyraTokens.GapMd))
        TestConnectionButton(
            accent = mode.colors,
            probing = probing,
            onClick = {
                probing = true
                probeText = null
                QyraModelCatalog.probeAsync(baseUrl = baseUrl, apiKey = apiKey) { result ->
                    probing = false
                    when (result) {
                        is QyraModelProbe.Ok -> {
                            probeOk = true
                            probeText = "连通 · ${result.elapsedMs} ms · 拿到 ${result.models.size} 个模型"
                            // 先落盘模型表（install 在这里面发生），再让配置里的模型 id
                            // 校验一次 —— 拉回来的列表里没有当前模型时，请求会直接 400。
                            onModelsSave(result.models)
                        }
                        is QyraModelProbe.Fail -> {
                            probeOk = false
                            probeText = result.message
                        }
                    }
                }
            },
        )
        val status = probeText
        if (probing || status != null) {
            Spacer(Modifier.height(QyraTokens.GapSm))
            Text(
                text = if (probing) "正在连…" else status.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    probing -> scheme.onSurfaceVariant
                    probeOk -> QyraTokens.Ok
                    else -> QyraTokens.Warn
                },
            )
        }

        Spacer(Modifier.height(QyraTokens.GapMd))
        ModelPicker(
            mode = mode,
            config = config,
            onConfigSave = onConfigSave,
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        Text(
            text = if (QyraModels.isRemote()) {
                "当前是 Base URL 上拉回来的真实模型列表，共 ${QyraModelOptions.size} 个。"
            } else {
                "点「测试连接」会从 Base URL 拉回真实模型列表，现在显示的是内置两项。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(QyraTokens.GapMd))
        // 这句话不许软化：密钥就是明文躺在本机 XML 里。
        Text(
            text = "密钥保存到本机 SharedPreferences，「未加密」。"
                + "设备被 root、或被完整备份导出时，密钥可被直接读取。",
            style = MaterialTheme.typography.bodySmall,
            color = QyraTokens.Warn,
        )
    }
}

/**
 * 【账户余额】（2.9）：总余额 + 充值 / 赠送构成 + 查询时间，一行说明三个口径。
 *
 * 这里放的是**服务商侧的真实余额**（`GET {base}/user/balance`），不是本机消耗。
 * 两者必须分开写清楚，否则用户看到"余额 110、这轮对话花了 3 块"会以为账不对。
 *
 * 为什么大数字用 `fontFeatureSettings = "tnum"`：余额会随充值从 `¥9.90` 变 `¥110.00`，
 * 等宽数字让整行宽度不跳，刷新时不会左右抖。
 *
 * 失败状态**只显示一句原因**，不放"重试"按钮：右上那颗「刷新」就在同一行里，
 * 再给一个重复入口只会让人犹豫点哪个。
 */
@Composable
private fun BalanceSection(mode: QyraMode, config: QyraConfig) {
    val scheme = MaterialTheme.colorScheme
    val state = QyraBalanceHub.state
    val loading = state is QyraBalanceState.Loading

    QyraCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "账户余额",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
            )
            Spacer(Modifier.weight(1f))
            BalanceRefreshButton(
                accent = mode.colors,
                loading = loading,
                first = state is QyraBalanceState.Idle,
                onClick = { QyraBalanceHub.refresh(config) },
            )
        }
        Spacer(Modifier.height(QyraTokens.GapSm))

        // 大数字：只有查成功才显示金额。其余状态给破折号 ——
        // 用 ¥0.00 占位是骗人的（看起来像"钱没了"），用 0 更糟。
        val total = when (state) {
            is QyraBalanceState.Ok -> QyraBalanceApi.money(
                state.amount.total,
                state.amount.currency,
            )
            QyraBalanceState.Loading -> "…"
            else -> "—"
        }
        Text(
            text = total,
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.SemiBold,
            // 等宽数字：金额位数变化时整行不抖。
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            color = if (state is QyraBalanceState.Ok) scheme.onSurface else scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = QyraBalanceApi.detail(state),
            style = MaterialTheme.typography.bodySmall,
            // 浅色主题下 Warn 只有 1.9:1，qyraStatusColor 会换成深金一档。
            color = if (state is QyraBalanceState.Fail) {
                qyraStatusColor(QyraTokens.Warn)
            } else {
                scheme.onSurfaceVariant
            },
        )

        Spacer(Modifier.height(QyraTokens.GapMd))
        HorizontalDivider(
            thickness = 0.8.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        Text(
            text = "查的是账户余额：服务商那边还剩多少。它不代表本机这一轮消耗了多少，"
                + "两个数字对不上是正常的。",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "峰谷时段只影响计费（00:30–08:30 谷时半价，以官网为准），不改变这里的余额。"
                + "第三方兼容端点通常没有 /user/balance，查不到不代表密钥有问题。",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
    }
}

/** 余额卡右上角那颗小按钮：未查过叫「查询」，查过叫「刷新」，查询中禁用并改文案。 */
@Composable
private fun BalanceRefreshButton(
    accent: List<Color>,
    loading: Boolean,
    first: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .height(30.dp)
            .clickable(enabled = !loading, role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (loading) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        } else {
            Color.Transparent
        },
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (loading) "查询中…" else if (first) "查询" else "刷新",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (loading) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    accent.last()
                },
            )
        }
    }
}

/** 「测试连接」：模式渐变实底，宽度自适应文字。探测中禁用并改文案。 */
@Composable
private fun TestConnectionButton(
    accent: List<Color>,
    probing: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .height(38.dp)
            .clickable(enabled = !probing, onClick = onClick),
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        color = if (probing) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        } else {
            Color.Transparent
        },
        border = BorderStroke(
            0.8.dp,
            if (probing) MaterialTheme.colorScheme.outline else Color.Transparent,
        ),
    ) {
        Row(
            modifier = Modifier
                .then(
                    if (probing) {
                        Modifier
                    } else {
                        Modifier.background(Brush.linearGradient(accent))
                    },
                )
                .padding(horizontal = QyraTokens.GapLg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = if (probing) "测试中…" else "测试连接并拉取模型",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (probing) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
            )
        }
    }
}

/** 模型下拉：显示名在下拉里、id 进请求。列表来源是 [QyraModelOptions]（可能是拉回来的）。 */
@Composable
private fun ModelPicker(
    mode: QyraMode,
    config: QyraConfig,
    onConfigSave: (QyraConfig) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true },
            shape = RoundedCornerShape(QyraTokens.RadiusSm),
            color = scheme.surfaceVariant.copy(alpha = 0.5f),
            border = BorderStroke(0.8.dp, scheme.outline),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(Brush.linearGradient(mode.colors), CircleShape),
                )
                Spacer(Modifier.width(QyraTokens.GapSm))
                Text(
                    text = modelLabel(config.model),
                    modifier = Modifier.weight(1f),
                    fontSize = 13.sp,
                    color = scheme.onSurface,
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = "展开模型列表",
                    modifier = Modifier.size(18.dp),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            QyraModelOptions.forEach { option ->
                DropdownMenuItem(
                    text = { Text(text = option.label, fontSize = 13.sp) },
                    onClick = {
                        expanded = false
                        if (option.id != config.model) {
                            onConfigSave(config.copy(model = option.id))
                        }
                    },
                    trailingIcon = {
                        if (option.id == config.model) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "当前模型",
                                modifier = Modifier.size(16.dp),
                                tint = mode.colors.last(),
                            )
                        }
                    },
                )
            }
        }
    }
}

/**
 * 能力边界的一行：色点 + 状态词 + 说明。
 *
 * 2.4 用的是 `MonoFont` 12sp 三行 —— 等宽字是给路径与命令的，用来写中文说明会让
 * 每一行看起来都像日志输出，读者会跳过。这里换成正文 13sp + 一个 6dp 圆点。
 */
@Composable
private fun CapabilityRow(label: String, detail: String, dot: Color) {
    Row(
        modifier = Modifier.padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 7.dp)
                .size(6.dp)
                .background(dot, CircleShape),
        )
        Spacer(Modifier.width(QyraTokens.GapSm))
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = detail,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ThemeChoice(
    label: String,
    value: Int,
    current: Int,
    mode: QyraMode,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = current == value
    Surface(
        modifier = modifier
            .height(42.dp)
            .clickable { onPick(value) },
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        color = if (active) {
            Color.Transparent
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        },
        border = BorderStroke(
            0.8.dp,
            if (active) Color.Transparent else MaterialTheme.colorScheme.outline,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    // 2.5：选中底色跟着**当前运行模式**走。
                    // 2.4 这里写死的是品牌紫→蓝→青渐变，于是 AiQyll（青绿）模式下
                    // 会同时出现紫和青两套强调色 —— 用户说的"配色杂乱"里最刺眼的一处。
                    if (active) {
                        Modifier.background(Brush.linearGradient(mode.colors))
                    } else {
                        Modifier
                    },
                ),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
