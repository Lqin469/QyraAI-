package com.qyra.ai.ui

import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.components.QyraBrandMark
import com.qyra.ai.ui.config.QyraConfig
import com.qyra.ai.ui.screens.ConfigPanelOverlay
import com.qyra.ai.ui.screens.SessionsScreen
import com.qyra.ai.ui.screens.SettingsScreen
import com.qyra.ai.ui.screens.TerminalScreen
import com.qyra.ai.ui.screens.WorkspaceScreen
import com.qyra.ai.ui.theme.MonoFont
import com.qyra.ai.ui.theme.QyraTokens
import io.flutter.embedding.android.FlutterView
import io.flutter.embedding.android.RenderMode
import io.flutter.embedding.engine.FlutterEngine

/**
 * 顶部导航的四个 Tab（2.2）。
 *
 * 与 2.1 的差别：这些页面原来藏在对话页的输入容器里，现在**统一收到顶部导航栏**，
 * 成为同一层级的平级入口；对话页仍是最左、默认选中的第一个。
 */
enum class QyraTab(val id: String, val label: String, val icon: ImageVector) {
    Chat("chat", "对话", Icons.Rounded.Forum),
    Workspace("workspace", "工作台", Icons.Rounded.Dashboard),
    Terminal("terminal", "终端", Icons.Rounded.Terminal),
    Sessions("sessions", "会话", Icons.Rounded.ChatBubbleOutline);

    companion object {
        fun fromId(id: String?): QyraTab = entries.firstOrNull { it.id == id } ?: Chat
    }
}

/**
 * 运行模式（与 Flutter 侧 QyraMode 同 id）。
 *
 * 2.3 起在「模型与参数」面板里切换：切换后立刻通知 Flutter 换配色，
 * 并由宿主写入本机配置，重启后保持上次的选择。
 */
enum class QyraMode(val id: String, val label: String, val status: String, val detail: String) {
    DeepSeek("deepseek", "内置 DeepSeek", "未接入", "不落地容器，模型与推理都在应用内置引擎里"),
    AiQyll("aiqyll", "AiQyll", "未接管", "交给 Alpine 容器、终端或远程主机执行");

    val colors: List<Color>
        get() = when (this) {
            DeepSeek -> listOf(Color(0xFF7A5CFF), Color(0xFF4E6BFF))
            AiQyll -> listOf(Color(0xFF0FA98F), Color(0xFF22D3EE))
        }

    companion object {
        fun fromId(id: String?): QyraMode = entries.firstOrNull { it.id == id } ?: DeepSeek
    }
}

/**
 * 覆盖层面板（2.3）。
 *
 * 2.2 只有一个布尔 `settingsOpen`，2.3 起有两个面板：`Config`（模型与参数）与
 * `Settings`（外观 / 关于）。用一个可空的枚举而不是两个布尔，能保证**同时只有一个
 * 面板打开**这个不变量由类型本身兜住，不会出现两层遮罩叠在一起。
 */
enum class QyraPanel(val id: String) {
    Config("config"),
    Settings("settings");

    companion object {
        fun fromId(id: String?): QyraPanel? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 应用根（2.3 导航重构）。
 *
 * 结构：**顶部统一导航栏 + 侧边栏 + 内容区 + 两个覆盖面板**。
 * · 手机：侧边栏是抽屉（菜单按钮 / 左缘滑出），顶部导航栏承担 Tab 切换；
 * · 平板：侧边栏常驻 264dp，顶部导航栏仍保留（分组入口与设置都可达）。
 *
 * 面板不是 Tab —— 顶部右上的齿轮、侧边栏「配置」组、对话页状态行三处都能打开，
 * 保证响应式两档下入口都可用。
 */
@Composable
fun QyraRoot(
    engine: FlutterEngine,
    dark: Boolean,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    tab: QyraTab,
    onTabChange: (QyraTab) -> Unit,
    panel: QyraPanel?,
    onPanelChange: (QyraPanel?) -> Unit,
    mode: QyraMode,
    onModeChange: (QyraMode) -> Unit,
    config: QyraConfig,
    onConfigSave: (QyraConfig) -> Unit,
) {
    var drawerOpen by remember { mutableStateOf(false) }

    // 返回键优先级：面板 → 侧边栏 → 交给系统（退出）。面板必须优先，否则在面板里
    // 按返回会直接退出应用，参数还没保存就丢了。
    BackHandler(enabled = panel != null) { onPanelChange(null) }
    BackHandler(enabled = panel == null && drawerOpen) { drawerOpen = false }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackground(dark)),
    ) {
        val tablet = maxWidth >= QyraTokens.TabletBreakpoint

        Row(modifier = Modifier.fillMaxSize()) {
            // 平板：侧边栏常驻，内容区让出宽度。
            if (tablet) {
                Sidebar(
                    tab = tab,
                    mode = mode,
                    // 侧栏底部的「模型与参数」快捷入口要显示当前模型名，直接透传已保存的配置。
                    modelName = config.model,
                    onTab = onTabChange,
                    onConfig = { onPanelChange(QyraPanel.Config) },
                    onSettings = { onPanelChange(QyraPanel.Settings) },
                    modifier = Modifier
                        .width(264.dp)
                        .fillMaxHeight(),
                )
                VerticalDividerLine()
            }

            Column(modifier = Modifier.fillMaxSize()) {
                TopNavBar(
                    tab = tab,
                    mode = mode,
                    tablet = tablet,
                    onTab = onTabChange,
                    onMenu = { drawerOpen = true },
                    // 齿轮直接进「模型与参数」：它才是高频调整的那个，设置页是低频的。
                    onConfig = { onPanelChange(QyraPanel.Config) },
                )
                TabContent(
                    engine = engine,
                    tab = tab,
                    mode = mode,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // 手机：抽屉 + 遮罩
        if (!tablet) {
            AnimatedVisibility(
                visible = drawerOpen,
                enter = fadeIn(tween(QyraTokens.QuickMs)),
                exit = fadeOut(tween(QyraTokens.QuickMs)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.48f))
                        .clickable { drawerOpen = false },
                )
            }
            AnimatedVisibility(
                visible = drawerOpen,
                enter = slideInHorizontally(tween(QyraTokens.EmphasizedMs)) { -it },
                exit = slideOutHorizontally(tween(QyraTokens.StandardMs)) { -it },
            ) {
                Sidebar(
                    tab = tab,
                    mode = mode,
                    modelName = config.model,
                    onTab = {
                        onTabChange(it)
                        drawerOpen = false
                    },
                    onConfig = {
                        drawerOpen = false
                        onPanelChange(QyraPanel.Config)
                    },
                    onSettings = {
                        drawerOpen = false
                        onPanelChange(QyraPanel.Settings)
                    },
                    modifier = Modifier
                        .width(280.dp)
                        .fillMaxHeight(),
                    opaque = true,
                )
            }
        }

        // 设置覆盖页：盖住导航与内容，返回箭头/返回键关闭。
        AnimatedContent(
            targetState = panel == QyraPanel.Settings,
            transitionSpec = {
                (fadeIn(tween(QyraTokens.StandardMs)) +
                    slideInVertically(tween(QyraTokens.EmphasizedMs)) { it / 14 })
                    .togetherWith(
                        fadeOut(tween(QyraTokens.PressMs)) +
                            slideOutVertically(tween(QyraTokens.StandardMs)) { it / 14 },
                    )
            },
            label = "settings",
        ) { open ->
            if (!open) {
                Spacer(Modifier.fillMaxSize())
            } else {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.statusBars),
                    ) {
                        SettingsHeader(mode = mode, onClose = { onPanelChange(null) })
                        SettingsScreen(
                            dark = dark,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            // 模式切换已搬到「模型与参数」面板，设置页只显示当前值。
                            mode = mode,
                        )
                    }
                }
            }
        }

        // 模型与参数面板：手机半屏抽屉 / 平板右侧侧栏（形态由 ConfigPanelOverlay 内部按 tablet 分档）。
        ConfigPanelOverlay(
            visible = panel == QyraPanel.Config,
            tablet = tablet,
            mode = mode,
            config = config,
            onModeChange = onModeChange,
            onSave = onConfigSave,
            onClose = { onPanelChange(null) },
        )
    }
}

/**
 * 顶部统一导航栏：一行是「菜单 + 字标 + 参数」，一行是 Tab 标签。
 *
 * 分两行的原因：手机 360dp 宽下把菜单、四个 Tab、设置塞进一行会挤成一坨；
 * 分成"身份/全局操作"与"页面切换"两层，层级更清楚，也和 dsh-Go 的顶栏一致。
 *
 * 2.3：右上角从"设置"改成"模型与参数"（同一个齿轮图标）。高频调整的是模型与
 * 采样参数，设置页（外观 / 关于）是低频的，降级到侧边栏入口。
 */
@Composable
private fun TopNavBar(
    tab: QyraTab,
    mode: QyraMode,
    tablet: Boolean,
    onTab: (QyraTab) -> Unit,
    onMenu: () -> Unit,
    onConfig: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.72f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(start = QyraTokens.GapXs, end = QyraTokens.GapSm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!tablet) {
                TopIconButton(Icons.Rounded.Menu, "打开侧边栏", onMenu)
            }
            Spacer(Modifier.width(if (tablet) QyraTokens.GapLg else QyraTokens.GapXs))
            QyraBrandMark(size = 26.dp)
            Spacer(Modifier.width(QyraTokens.GapSm))
            BrandWordmark()
            Spacer(Modifier.weight(1f))
            TopIconButton(Icons.Rounded.Settings, "模型与参数", onConfig)
        }

        // Tab 行：选中项带品牌渐变底；窄屏下等分，不截断。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QyraTokens.GapMd, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(QyraTokens.GapXs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QyraTab.entries.forEach { t ->
                TabPill(
                    tab = t,
                    selected = t == tab,
                    mode = mode,
                    onClick = { onTab(t) },
                    // 手机等分（一屏放得下四个），平板按内容宽左对齐，不拉成四条大色块。
                    modifier = if (tablet) Modifier else Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(QyraTokens.GapSm))
        HorizontalDivider(
            thickness = 0.8.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )
    }
}

/** 单个 Tab：选中时渐变底 + 白字，未选中透明底 + 次要色，340ms 过渡。 */
@Composable
private fun TabPill(
    tab: QyraTab,
    selected: Boolean,
    mode: QyraMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    // 选中色跟当前模式走：DeepSeek 紫蓝 / AiQyll 青绿。
    val bg = if (selected) {
        Brush.linearGradient(mode.colors)
    } else {
        Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(onClick = onClick)
            // 横向内边距必须在：手机靠 weight 撑开，平板按内容宽时全靠它撑出胶囊形。
            // 8dp 而不是 12：360dp 宽（wm density 480）下四个 Tab 等分，每个只剩 81dp，
            // 12dp 会把「工作台」挤成「工作」（BUG-02）。
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = if (selected) Color.White else scheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = tab.label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) Color.White else scheme.onSurfaceVariant,
            maxLines = 1,
            // 兜底：万一将来加第五个 Tab 或语言变长，宁可省略也不要截半个字。
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 侧边栏：分组承载主要入口。
 *
 * 刻意只分两档 —— 「主要」放四个 Tab，「配置」放设置 / 关于。
 * 组再多就变成菜单树，和"手机上一屏能看完"的目标冲突。
 *
 * 2.3： 「模型与参数」从「配置」组里搬到最底部的快捷卡（贴着自己的当前模型名），
 * 组内只剩低频的「设置」「关于与来源」；高频调整的动作放在拇指自然落点附近。
 */
@Composable
private fun Sidebar(
    tab: QyraTab,
    mode: QyraMode,
    modelName: String,
    onTab: (QyraTab) -> Unit,
    onConfig: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    /** 手机抽屉用近乎不透明底（否则会与底下顶栏的字标透叠），平板常驻侧栏保留一点透感。 */
    opaque: Boolean = false,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (opaque) 0.99f else 0.94f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = QyraTokens.GapSm, vertical = QyraTokens.GapLg),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = QyraTokens.GapSm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QyraBrandMark(size = 30.dp)
                Spacer(Modifier.width(QyraTokens.GapSm))
                BrandWordmark()
            }
            Spacer(Modifier.height(QyraTokens.GapXl))

            SidebarGroupLabel("主要")
            QyraTab.entries.forEach { t ->
                SidebarItem(
                    icon = t.icon,
                    label = t.label,
                    selected = t == tab,
                    mode = mode,
                    onClick = { onTab(t) },
                )
            }

            Spacer(Modifier.height(QyraTokens.GapLg))
            SidebarGroupLabel("配置")
            SidebarItem(
                icon = Icons.Rounded.Settings,
                label = "设置",
                selected = false,
                mode = mode,
                onClick = onSettings,
            )
            SidebarItem(
                icon = Icons.Rounded.Description,
                label = "关于与来源",
                selected = false,
                mode = mode,
                onClick = onSettings,
            )

            Spacer(Modifier.weight(1f))

            // 底部高频入口：贴着自己当前的模型名，一眼能看出"现在用的是哪个"。
            // 放在 Spacer 之后、模式徽标之前 —— 拇指落在屏幕下方时不用抬手。
            SidebarConfigShortcut(mode = mode, modelName = modelName, onClick = onConfig)
            Spacer(Modifier.height(QyraTokens.GapSm))

            // 底部：当前模式的只读徽标。切换入口在「模型与参数」面板里，这里只做状态告知。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = QyraTokens.GapSm, vertical = QyraTokens.GapSm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(Brush.linearGradient(mode.colors), CircleShape),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "${mode.label} · ${mode.status}",
                    fontFamily = MonoFont,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 侧栏底部的「模型与参数」快捷卡。
 *
 * 不是 [SidebarItem] 的一种：它要展示**当前值**（模型名），是"状态 + 入口"的合体，
 * 而 SidebarItem 是纯导航项。做成整宽卡片 + 右箭头，也和上面的分组列表区分开层级。
 * 无障碍上它是一颗按钮，读屏一次读完整句（"模型与参数，当前 xxx"），
 * 不能让读屏把两行字拆成两个可聚焦元素。
 */
@Composable
private fun SidebarConfigShortcut(mode: QyraMode, modelName: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        color = scheme.surfaceVariant.copy(alpha = 0.5f),
        border = androidx.compose.foundation.BorderStroke(0.8.dp, scheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    onClickLabel = "打开模型与参数",
                    role = Role.Button,
                    onClick = onClick,
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = "模型与参数，当前 $modelName"
                }
                .padding(horizontal = QyraTokens.GapMd, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                // 用模式渐变的尾色：与顶栏、对话气泡上的强调色同源，不做第五种颜色。
                tint = mode.colors.last(),
            )
            Spacer(Modifier.width(QyraTokens.GapMd))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "模型与参数",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = modelName,
                    fontSize = 10.5.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SidebarGroupLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(
            start = QyraTokens.GapSm,
            top = QyraTokens.GapXs,
            bottom = QyraTokens.GapXs,
        ),
        fontSize = 10.5.sp,
        letterSpacing = 0.6.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SidebarItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    mode: QyraMode,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val bg = if (selected) {
        Brush.linearGradient(mode.colors.map { it.copy(alpha = 0.85f) })
    } else {
        Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(QyraTokens.RadiusSm))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = QyraTokens.GapMd, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = if (selected) Color.White else scheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(QyraTokens.GapMd))
        Text(
            text = label,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else scheme.onSurface,
        )
    }
}

/**
 * 内容区。
 *
 * 对话页始终留在组合树里（GONE 保活），因为重复 attach 到同一个 FlutterEngine 会崩，
 * 重建引擎又要重跑 Dart 初始化；其余页面按需组合。
 */
@Composable
private fun TabContent(
    engine: FlutterEngine,
    tab: QyraTab,
    mode: QyraMode,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        FlutterChatPage(
            engine = engine,
            visible = tab == QyraTab.Chat,
            // 顶部内边距由顶栏负责；这里铺满内容区即可。
            modifier = Modifier.fillMaxSize(),
        )
        if (tab != QyraTab.Chat) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    (fadeIn(tween(QyraTokens.StandardMs)) +
                        slideInVertically(tween(QyraTokens.StandardMs)) { it / 40 })
                        .togetherWith(fadeOut(tween(QyraTokens.PressMs)))
                },
                label = "tab",
            ) { t ->
                when (t) {
                    QyraTab.Workspace -> WorkspaceScreen(mode = mode)
                    QyraTab.Terminal -> TerminalScreen(mode = mode)
                    QyraTab.Sessions -> SessionsScreen(mode = mode)
                    QyraTab.Chat -> Unit
                }
            }
        }
    }
}

/** 设置覆盖页的头部：返回箭头 + 标题 + 模式徽标。 */
@Composable
private fun SettingsHeader(mode: QyraMode, onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = QyraTokens.GapSm,
                end = QyraTokens.GapLg,
                top = QyraTokens.GapXs,
                bottom = QyraTokens.GapXs,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                modifier = Modifier.size(21.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.width(QyraTokens.GapXs))
        QyraBrandMark(size = 22.dp)
        Spacer(Modifier.width(QyraTokens.GapSm))
        Text(
            text = "设置",
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.weight(1f))
        ModeBadge(mode = mode)
    }
}

/** 模式徽标：渐变描边胶囊，左点右字。 */
@Composable
private fun ModeBadge(mode: QyraMode) {
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = androidx.compose.foundation.BorderStroke(1.dp, Brush.linearGradient(mode.colors)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(brush = Brush.linearGradient(mode.colors), shape = CircleShape),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = mode.label,
                fontFamily = MonoFont,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 44dp 触控区 + 21dp 视觉图标的顶栏按钮。 */
@Composable
private fun TopIconButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(21.dp),
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** 字标：Qyra 实心 + AI 渐变。与 Flutter 侧 QyraWordmark 同构。 */
@Composable
private fun BrandWordmark() {
    Row {
        Text(
            text = "Qyra",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "AI",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
            color = QyraTokens.Cyan,
        )
    }
}

@Composable
private fun VerticalDividerLine() {
    Box(
        modifier = Modifier
            .width(0.8.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    )
}

/** 把 FlutterView 挂进 Compose（texture 模式 + GONE 保活，理由见 开发日志 D-10）。 */
@Composable
private fun FlutterChatPage(
    engine: FlutterEngine,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    androidx.compose.ui.viewinterop.AndroidView(
        modifier = modifier,
        factory = { context ->
            FlutterView(context, RenderMode.texture).apply {
                attachToFlutterEngine(engine)
                visibility = if (visible) View.VISIBLE else View.GONE
            }
        },
        update = { view ->
            view.visibility = if (visible) View.VISIBLE else View.GONE
        },
        onRelease = { view ->
            runCatching { view.detachFromFlutterEngine() }
        },
    )
}

/** 页面底色：深色走品牌渐变，浅色走极浅蓝灰，避免纯色底让玻璃看起来发脏。 */
private fun pageBackground(dark: Boolean): Brush = if (dark) {
    Brush.linearGradient(listOf(QyraTokens.DarkBg, QyraTokens.DarkBgAlt, Color(0xFF0A1018)))
} else {
    Brush.linearGradient(listOf(QyraTokens.LightBg, Color(0xFFEFF2FA)))
}
