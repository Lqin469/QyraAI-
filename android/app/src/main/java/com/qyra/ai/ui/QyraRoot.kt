package com.qyra.ai.ui

import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.components.QyraBrandMark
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
 * 宿主侧认识的覆盖页。
 *
 * 2.1 起**没有底部 Tab**：对话页是唯一根页面，其余页面都是从对话页控制坞里
 * 打开的覆盖页，靠返回键/返回箭头关闭。标识与 Flutter 侧 `QyraHost.openPanel`
 * 的入参一一对应。
 */
enum class QyraPanel(val id: String, val title: String) {
    Sessions("sessions", "会话"),
    Workspace("workspace", "工作台"),
    Terminal("terminal", "终端"),
    Settings("settings", "设置");

    companion object {
        fun fromId(id: String?): QyraPanel? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 运行模式（与 Flutter 侧 QyraMode 同 id）。
 * 宿主只用到它的名字与配色，真正的对话链路在 Dart 侧。
 */
enum class QyraMode(val id: String, val label: String, val status: String) {
    DeepSeek("deepseek", "内置 DeepSeek", "未接入"),
    AiQyll("aiqyll", "AiQyll", "未接管");

    /** 模式强调色，与 Dart 侧 QyraMode.gradient 同值。 */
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
 * 应用根：一个常驻的 Flutter 对话页 + 可叠加的覆盖页。
 *
 * 为什么 Flutter 页始终留在组合树里：切页时若销毁 FlutterView 再 attach 到同一个
 * FlutterEngine 会崩，重建引擎又要重跑 Dart 初始化。这里用可见性切换保活。
 */
@Composable
fun QyraRoot(
    engine: FlutterEngine,
    dark: Boolean,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    panel: QyraPanel?,
    onPanelChange: (QyraPanel?) -> Unit,
    mode: QyraMode,
) {
    // 覆盖页打开时，返回键先关覆盖页，而不是退出应用。
    BackHandler(enabled = panel != null) { onPanelChange(null) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackground(dark)),
    ) {
        FlutterChatPage(
            engine = engine,
            visible = panel == null,
            // 状态栏内边距在这里给：嵌入的 FlutterView 拿不到 top inset（实测为 0），
            // 交给宿主垫一刀最确定。Dart 侧为此关掉了 SafeArea 的 top。
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars),
        )

        AnimatedContent(
            targetState = panel,
            transitionSpec = {
                (fadeIn(tween(QyraTokens.StandardMs)) +
                    slideInVertically(tween(QyraTokens.EmphasizedMs)) { it / 14 })
                    .togetherWith(
                        fadeOut(tween(QyraTokens.PressMs)) +
                            slideOutVertically(tween(QyraTokens.StandardMs)) { it / 14 },
                    )
            },
            label = "panel",
        ) { target ->
            if (target == null) {
                Spacer(Modifier.fillMaxSize())
            } else {
                PanelScaffold(
                    panel = target,
                    mode = mode,
                    onClose = { onPanelChange(null) },
                ) {
                    when (target) {
                        QyraPanel.Sessions -> SessionsScreen(mode = mode)
                        QyraPanel.Workspace -> WorkspaceScreen(mode = mode)
                        QyraPanel.Terminal -> TerminalScreen(mode = mode)
                        QyraPanel.Settings -> SettingsScreen(
                            dark = dark,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            mode = mode,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 覆盖页外壳：返回箭头 + 标题 + 右上的模式徽标。
 *
 * 模式徽标是"状态反馈"的关键一环：在任意覆盖页都能看到当前是内置 DeepSeek 还是
 * AiQyll，不用退回对话页确认。
 */
@Composable
private fun PanelScaffold(
    panel: QyraPanel,
    mode: QyraMode,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars),
        ) {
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
                    text = panel.title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                ModeBadge(mode = mode)
            }
            content()
        }
    }
}

/** 模式徽标：渐变描边的胶囊，左点右字。 */
@Composable
private fun ModeBadge(mode: QyraMode) {
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            Brush.linearGradient(mode.colors),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(
                        brush = Brush.linearGradient(mode.colors),
                        shape = CircleShape,
                    ),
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

/**
 * 把 FlutterView 挂进 Compose。
 *
 * 三个必须遵守的点（都踩过，见 开发日志 D-10）：
 * 1. 必须 `RenderMode.texture` —— 默认 surface 走独立图层，会被 Compose 的不透明底色盖住；
 * 2. `visible=false` 时置 GONE 而不是移出组合树，保活 FlutterView；
 * 3. onRelease 里 detachFromFlutterEngine，避免引擎持有已销毁的 View。
 */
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
