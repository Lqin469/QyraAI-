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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.components.QyraCard
import com.qyra.ai.ui.config.QyraConfig
import com.qyra.ai.ui.config.QyraModelCatalog
import com.qyra.ai.ui.config.QyraModelOption
import com.qyra.ai.ui.config.QyraModelOptions
import com.qyra.ai.ui.config.QyraModelProbe
import com.qyra.ai.ui.config.QyraModels
import com.qyra.ai.ui.config.QyraPrompt
import com.qyra.ai.ui.config.QyraSkill
import com.qyra.ai.ui.config.modelLabel
import com.qyra.ai.ui.screens.settings.SettingsPage
import com.qyra.ai.ui.theme.MonoFont
import com.qyra.ai.ui.theme.QyraTokens
import com.qyra.ai.ui.theme.qyraStatusColor
import kotlinx.coroutines.delay

/**
 * 二级页分派。
 *
 * 滚动容器放在这里统一：14 个页如果各自 rememberScrollState，切页回来滚动位置
 * 会各自记住 —— 看起来像"怎么没回到顶部"。统一一层只会重置一次，行为可预期。
 */
@Composable
internal fun SettingsPageBody(
    page: SettingsPage,
    mode: QyraMode,
    themeMode: Int,
    config: QyraConfig,
    skills: List<QyraSkill>,
    prompts: List<QyraPrompt>,
    terminalTimeout: Int,
    onThemeModeChange: (Int) -> Unit,
    onConfigSave: (QyraConfig) -> Unit,
    onModelsSave: (List<QyraModelOption>) -> Unit,
    onSkillsSave: (List<QyraSkill>) -> Unit,
    onInsertSkill: (QyraSkill) -> Unit,
    onPromptsSave: (List<QyraPrompt>) -> Unit,
    onInsertPrompt: (QyraPrompt) -> Unit,
    onTerminalTimeoutChange: (Int) -> Unit,
    onOpenTerminal: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = QyraTokens.GapLg),
        verticalArrangement = Arrangement.spacedBy(QyraTokens.GapMd),
    ) {
        when (page) {
            SettingsPage.Appearance -> AppearancePage(
                mode = mode,
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
            )

            SettingsPage.Terminal -> TerminalSettingsPage(
                mode = mode,
                timeout = terminalTimeout,
                onTimeoutChange = onTerminalTimeoutChange,
                onOpenTerminal = onOpenTerminal,
            )

            SettingsPage.Provider -> ProviderPage(
                mode = mode,
                config = config,
                onConfigSave = onConfigSave,
                onModelsSave = onModelsSave,
            )

            SettingsPage.DefaultModel -> DefaultModelPage(
                mode = mode,
                config = config,
                onConfigSave = onConfigSave,
            )

            SettingsPage.Params -> ParamsPage(
                mode = mode,
                config = config,
                onConfigSave = onConfigSave,
            )

            SettingsPage.Skills -> SkillSection(
                mode = mode,
                skills = skills,
                onSkillsSave = onSkillsSave,
                onInsert = onInsertSkill,
                showHeader = false,
            )

            SettingsPage.Prompts -> PromptsPage(
                mode = mode,
                prompts = prompts,
                onPromptsSave = onPromptsSave,
                onInsert = onInsertPrompt,
            )

            SettingsPage.Balance -> BalancePage(mode = mode, config = config)
            SettingsPage.Storage -> StoragePage(mode = mode)
            SettingsPage.Backup -> BackupPage(
                mode = mode,
                config = config,
                skills = skills,
                prompts = prompts,
                // 导入结果按段回写：只有文件里真的带了那一段才覆盖，
                // 否则会把用户当前的技能/提示词整段清空。
                onImport = { imported ->
                    imported.config?.let(onConfigSave)
                    imported.skills?.let(onSkillsSave)
                    imported.prompts?.let(onPromptsSave)
                },
            )

            SettingsPage.AppPermissions -> AppPermissionsPage(mode = mode)

            SettingsPage.Manual -> ManualPage()
            SettingsPage.Licenses -> LicensesPage()
            SettingsPage.About -> AboutPage(mode = mode)
        }
        Spacer(Modifier.height(QyraTokens.GapXl))
    }
}

// ───────────────────────────── 公共小件 ─────────────────────────────

/**
 * 单选项行：左侧状态点 + 标题 + 可选说明 + 选中勾。
 *
 * 选中态**只加模式色描边与勾**，不铺渐变色块：一页里可能同时有 5 个单选项，
 * 铺了渐变就是 5 处模式色，直接踩死"一屏 ≤2 处"。
 */
@Composable
internal fun ChoiceRow(
    title: String,
    detail: String?,
    selected: Boolean,
    accent: List<Color>,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.RadioButton, onClickLabel = title, onClick = onClick),
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        color = if (selected) scheme.surfaceVariant.copy(alpha = 0.5f) else Color.Transparent,
        border = BorderStroke(
            0.9.dp,
            if (selected) accent.last().copy(alpha = 0.75f) else scheme.outline.copy(alpha = 0.6f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(
                        if (selected) Brush.linearGradient(accent) else Brush.linearGradient(
                            listOf(scheme.outline, scheme.outline),
                        ),
                        CircleShape,
                    ),
            )
            Spacer(Modifier.width(QyraTokens.GapMd))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = scheme.onSurface,
                )
                if (detail != null) {
                    Text(
                        text = detail,
                        fontSize = 11.5.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = accent.last(),
                )
            }
        }
    }
}

/** 开关行：标题 + 说明 + 右侧开关（轨道跟模式色走）。 */
@Composable
internal fun ToggleRow(
    title: String,
    detail: String,
    checked: Boolean,
    accent: Color,
    onChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = QyraTokens.GapMd)) {
            Text(text = title, fontSize = 13.5.sp, color = scheme.onSurface)
            Text(text = detail, fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = accent,
                checkedBorderColor = accent,
                uncheckedThumbColor = scheme.onSurfaceVariant,
                uncheckedTrackColor = scheme.surfaceVariant,
                uncheckedBorderColor = scheme.outline,
            ),
        )
    }
}

/** 模式渐变实底主按钮：整页唯一的一处模式色强调。 */
@Composable
internal fun PrimaryButton(
    text: String,
    accent: List<Color>,
    enabled: Boolean = true,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .height(40.dp)
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        color = if (enabled && !busy) Color.Transparent else scheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(
            0.8.dp,
            if (enabled && !busy) Color.Transparent else scheme.outline,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (enabled && !busy) Modifier.background(Brush.linearGradient(accent)) else Modifier,
                )
                .padding(horizontal = QyraTokens.GapLg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = if (busy) "请稍候…" else text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled && !busy) Color.White else scheme.onSurfaceVariant,
            )
        }
    }
}

/** 描边按钮：次要动作（跳转、清空、导出）。 */
@Composable
internal fun GhostButton(
    text: String,
    accent: Color,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .height(38.dp)
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        color = Color.Transparent,
        border = BorderStroke(0.9.dp, accent.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = QyraTokens.GapLg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = text, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = accent)
        }
    }
}

/** 卡片内的说明段：统一 11.5sp 灰字、行高 1.5，避免每页各写一套行距。 */
@Composable
internal fun Hint(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text = text,
        fontSize = 11.5.sp,
        lineHeight = 17.sp,
        color = color,
    )
}

// ───────────────────────────── 通用设置 ─────────────────────────────

@Composable
private fun AppearancePage(
    mode: QyraMode,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
) {
    QyraCard {
        Text(
            text = "界面明暗",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Hint("跟随系统会随手机的深色模式切换；强制深/浅不受系统影响。")
        Spacer(Modifier.height(QyraTokens.GapMd))
        Column(verticalArrangement = Arrangement.spacedBy(QyraTokens.GapSm)) {
            ChoiceRow(
                title = "跟随系统",
                detail = "手机切深色时一起变",
                selected = themeMode == 0,
                accent = mode.colors,
                onClick = { onThemeModeChange(0) },
            )
            ChoiceRow(
                title = "深色",
                detail = "始终深色，夜里不刺眼",
                selected = themeMode == 1,
                accent = mode.colors,
                onClick = { onThemeModeChange(1) },
            )
            ChoiceRow(
                title = "浅色",
                detail = "始终浅色，白天更清楚",
                selected = themeMode == 2,
                accent = mode.colors,
                onClick = { onThemeModeChange(2) },
            )
        }
        Spacer(Modifier.height(QyraTokens.GapMd))
        HorizontalDivider(
            thickness = 0.8.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        Hint(
            "对话页的玻璃材质会随深浅色自动切换明暗，不需要单独设置。" +
                "这里的选项对所有页面立即生效，不用重启。",
        )
    }
}

@Composable
private fun TerminalSettingsPage(
    mode: QyraMode,
    timeout: Int,
    onTimeoutChange: (Int) -> Unit,
    onOpenTerminal: () -> Unit,
) {
    val options = listOf(
        10 to "10 秒 · 只跑短命令",
        20 to "20 秒 · 默认",
        60 to "60 秒 · find / df 这类慢命令",
        120 to "120 秒 · 大目录遍历",
    )
    QyraCard {
        Text(
            text = "命令超时",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Hint("一条命令超过这个时间还没结束，会被强制终止并显示「超时」。改完对下一条命令生效。")
        Spacer(Modifier.height(QyraTokens.GapMd))
        Column(verticalArrangement = Arrangement.spacedBy(QyraTokens.GapSm)) {
            options.forEach { (seconds, label) ->
                ChoiceRow(
                    title = label,
                    detail = null,
                    selected = timeout == seconds,
                    accent = mode.colors,
                    onClick = { onTimeoutChange(seconds) },
                )
            }
        }
    }

    QyraCard {
        Text(
            text = "本机 shell",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Hint(
            "用 /system/bin/sh 执行，跑在 App 自己的 uid 上，不需要 root。" +
                "目录被限制在应用私有空间（files/terminal/workspace）。",
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        Hint(
            "没有 PTY：vi、top 这类全屏交互程序跑不起来；需要 root 的命令会直接失败。" +
                "标准输入在开始时就被关闭，所以从 stdin 读数据的命令会立刻返回。",
        )
        Spacer(Modifier.height(QyraTokens.GapMd))
        GhostButton(text = "打开终端", accent = mode.colors.last(), onClick = onOpenTerminal)
    }
}

// ───────────────────────────── AI 配置 ─────────────────────────────

@Composable
private fun ProviderPage(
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

    // 防抖落盘。rememberUpdatedState 拿最新 config：LaunchedEffect 的 key 只有两个
    // 输入，config 变了不会重启，直接引用会捕获旧值，把另一个字段写回旧样子。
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
        // 换了密钥 / 端点，上一次查到的余额属于旧账户：不清就会在新密钥下挂一个旧数字。
        com.qyra.ai.ui.config.QyraBalanceHub.reset()
    }

    QyraCard {
        Text(
            text = "连接",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Hint("填一次就够，两种模式共用同一把密钥与同一个模型。")
        Spacer(Modifier.height(QyraTokens.GapMd))

        OutlinedTextField(
            value = apiKey,
            onValueChange = {
                apiKey = it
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
        Box {
            PrimaryButton(
                text = if (probing) "正在连…" else "测试连接并拉取模型",
                accent = mode.colors,
                busy = probing,
                onClick = {
                    probing = true
                    probeText = null
                    QyraModelCatalog.probeAsync(baseUrl = baseUrl, apiKey = apiKey) { result ->
                        probing = false
                        when (result) {
                            is QyraModelProbe.Ok -> {
                                probeOk = true
                                probeText = "连通 · ${result.elapsedMs} ms · 拿到 ${result.models.size} 个模型"
                                // 先落盘模型表（install 在里面），再让配置的模型 id 校验一次：
                                // 拉回来的列表里没有当前模型时，下一次请求会直接 400。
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
        }
        val status = probeText
        if (probing || status != null) {
            Spacer(Modifier.height(QyraTokens.GapSm))
            Text(
                text = if (probing) "正在连接…" else status.orEmpty(),
                fontSize = 11.5.sp,
                color = when {
                    probing -> scheme.onSurfaceVariant
                    probeOk -> QyraTokens.Ok
                    else -> qyraStatusColor(QyraTokens.Warn)
                },
            )
        }

        Spacer(Modifier.height(QyraTokens.GapMd))
        Hint(
            if (QyraModels.isRemote()) {
                "当前是 Base URL 上拉回来的真实模型列表，共 ${QyraModelOptions.size} 个。"
            } else {
                "点「测试连接」会从 Base URL 拉回真实模型列表；现在显示的是内置两项。"
            },
        )

        Spacer(Modifier.height(QyraTokens.GapMd))
        // 这句提醒不许软化：密钥就是明文躺在本机 XML 里。
        Hint(
            "密钥保存在本机 SharedPreferences，「未加密」。设备被 root、或被完整备份导出时，" +
                "密钥可被直接读取。",
            color = qyraStatusColor(QyraTokens.Warn),
        )
    }
}

@Composable
private fun DefaultModelPage(
    mode: QyraMode,
    config: QyraConfig,
    onConfigSave: (QyraConfig) -> Unit,
) {
    QyraCard {
        Text(
            text = "当前模型",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Hint("选中的模型会立刻写进配置，下一次请求就换。列表来源是「AI 供应商」里拉到的那一份。")
        Spacer(Modifier.height(QyraTokens.GapMd))
        Column(verticalArrangement = Arrangement.spacedBy(QyraTokens.GapSm)) {
            QyraModelOptions.forEach { option ->
                ChoiceRow(
                    title = option.label,
                    detail = option.id,
                    selected = option.id == config.model,
                    accent = mode.colors,
                    onClick = {
                        if (option.id != config.model) onConfigSave(config.copy(model = option.id))
                    },
                )
            }
        }
        Spacer(Modifier.height(QyraTokens.GapMd))
        Hint(
            if (QyraModels.isRemote()) {
                "共 ${QyraModelOptions.size} 个，来自 Base URL 的 /models 接口。"
            } else {
                "内置两项。点「AI 供应商 → 测试连接」可以拉回真实列表。"
            },
        )
    }
}

@Composable
private fun ParamsPage(
    mode: QyraMode,
    config: QyraConfig,
    onConfigSave: (QyraConfig) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme

    // 拖动过程中只改本地值，松手才落盘：Slider 的 onValueChange 一次拖动会触发几十次，
    // 每次都写 SharedPreferences 既费 IO，也会让"最后一格没存上"的时序问题变复杂。
    var temperature by remember(config.temperature) { mutableFloatStateOf(config.temperature) }
    var topP by remember(config.topP) { mutableFloatStateOf(config.topP) }
    var maxTokens by remember(config.maxTokens) { mutableIntStateOf(config.maxTokens) }
    var contextLength by remember(config.contextLength) { mutableIntStateOf(config.contextLength) }

    QyraCard {
        Text(
            text = "采样",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Hint("温度越低越稳定，越高越发散。改完松手即保存，下一轮对话生效。")

        Spacer(Modifier.height(QyraTokens.GapMd))
        ParamSlider(
            label = "温度",
            valueText = String.format("%.2f", temperature),
            value = temperature,
            range = 0f..2f,
            steps = 19,
            accent = mode.colors,
            onChange = { temperature = it },
            onCommit = { onConfigSave(config.copy(temperature = temperature)) },
        )
        ParamSlider(
            label = "Top-P",
            valueText = String.format("%.2f", topP),
            value = topP,
            range = 0f..1f,
            steps = 19,
            accent = mode.colors,
            onChange = { topP = it },
            onCommit = { onConfigSave(config.copy(topP = topP)) },
        )
    }

    QyraCard {
        Text(
            text = "长度",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Hint("上限越高越能接长回答，但也越容易被服务端按模型上限拒绝。")

        Spacer(Modifier.height(QyraTokens.GapMd))
        ParamSlider(
            label = "单次输出上限",
            valueText = "$maxTokens tokens",
            value = maxTokens.toFloat(),
            range = 256f..8192f,
            steps = 30,
            accent = mode.colors,
            onChange = { maxTokens = it.toInt() },
            onCommit = { onConfigSave(config.copy(maxTokens = maxTokens)) },
        )
        ParamSlider(
            label = "上下文长度",
            valueText = "$contextLength tokens",
            value = contextLength.toFloat(),
            range = 8192f..131072f,
            steps = 23,
            accent = mode.colors,
            onChange = { contextLength = it.toInt() },
            onCommit = { onConfigSave(config.copy(contextLength = contextLength)) },
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        Hint(
            "这两个值只写进本机配置，由对话页在请求时带上。" +
                "服务端不接受超过模型窗口的上下文，填太大不会更快，只会更容易报错。",
        )
    }
}

@Composable
private fun ParamSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    accent: List<Color>,
    onChange: (Float) -> Unit,
    onCommit: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.padding(bottom = QyraTokens.GapSm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = label, fontSize = 13.sp, color = scheme.onSurface, modifier = Modifier.weight(1f))
            Text(
                text = valueText,
                fontFamily = MonoFont,
                fontSize = 11.5.sp,
                color = accent.last(),
            )
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            onValueChangeFinished = onCommit,
        )
    }
}

/**
 * 【提示词】—— 常用片段库。
 *
 * 与技能刻意做成两套：技能是"整套活儿"（有内置、有开关），提示词是"一句话常用件"
 * （纯自建、没有开关）。合并成一个概念会让人分不清"我到底该停用还是该删"。
 *
 * 插入后由调用方关掉设置页并回对话页 —— 不切的话用户只看到列表，会以为没点中。
 */
@Composable
private fun PromptsPage(
    mode: QyraMode,
    prompts: List<QyraPrompt>,
    onPromptsSave: (List<QyraPrompt>) -> Unit,
    onInsert: (QyraPrompt) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = mode.colors.last()
    var creating by remember { mutableStateOf(false) }

    QyraCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "常用片段",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            GhostButton(text = "新建", accent = accent, onClick = { creating = true })
        }
        Spacer(Modifier.height(QyraTokens.GapXs))
        Hint("一条一句，攒的是「先给结论」「标出不确定」这类要求。点条目直接插进输入框。")

        if (prompts.isEmpty()) {
            Spacer(Modifier.height(QyraTokens.GapMd))
            Text(
                text = "还没有片段。右上「新建」加第一条。",
                fontSize = 12.5.sp,
                color = scheme.onSurfaceVariant,
            )
        } else {
            Spacer(Modifier.height(QyraTokens.GapSm))
            prompts.forEach { prompt ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        thickness = 0.6.dp,
                        color = scheme.outline.copy(alpha = 0.45f),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button, onClickLabel = "插入 ${prompt.name}") {
                                onInsert(prompt)
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = prompt.name, fontSize = 13.5.sp, color = scheme.onSurface)
                            Text(
                                text = prompt.body.replace('\n', ' '),
                                fontSize = 11.5.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                        Text(
                            text = "删除",
                            fontSize = 12.sp,
                            color = scheme.error,
                            modifier = Modifier
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = "删除片段 ${prompt.name}",
                                ) { onPromptsSave(prompts.filterNot { it.id == prompt.id }) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }

    if (creating) {
        PromptEditorDialog(
            onDismiss = { creating = false },
            onConfirm = { name, body ->
                creating = false
                val id = "p-${System.currentTimeMillis().toString(36)}"
                onPromptsSave(prompts + QyraPrompt(id = id, name = name, body = body))
            },
        )
    }
}
