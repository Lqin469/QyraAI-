package com.qyra.ai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * QyraAI 设计令牌（Kotlin 侧）。
 *
 * 与 Flutter 侧 `lib/qyra/theme/qyra_brand.dart` 是同一套值的两份实现：
 * 宿主壳用 Compose，嵌入的对话页用 Flutter，两边的底色、主色、圆角、断点
 * 必须一致，否则切换页面时会看到色差和圆角跳变。
 */
object QyraTokens {

    /** 品牌主色（紫）。与 Flutter 侧 AppAccent.derive(#6D5BFF) 同源。 */
    val Seed = Color(0xFF6D5BFF)

    /** 品牌副色（青），只用于渐变、状态点、强调描边。 */
    val Cyan = Color(0xFF35D6E8)

    /** 深色底：与 Flutter 侧页面渐变第一停点一致。 */
    val DarkBg = Color(0xFF0B0E14)
    val DarkBgAlt = Color(0xFF111726)

    /** 浅色底。 */
    val LightBg = Color(0xFFF6F7FB)

    val OnDark = Color(0xFFE8ECF6)
    val OnDarkVariant = Color(0xFF9AA4B8)
    val OutlineDark = Color(0xFF2A3145)

    val OnLight = Color(0xFF131722)
    val OnLightVariant = Color(0xFF5B6478)
    val OutlineLight = Color(0xFFDFE3EE)

    /** 警告色：用于「未接管」「未接入」这类必须被看见的状态。 */
    val Warn = Color(0xFFF5A524)

    /**
     * 浅色主题专用的状态点色。
     *
     * [Warn] 在白底上只有 1.9:1，等于"看不见但看起来有"，比不画更糟；
     * 这个深金在白底上是 3.8:1，达到 UI 组件 ≥3:1 的要求。
     * **只在浅色主题下用**（深色底继续用 [Warn]，那里有 ~8:1）。
     */
    val WarnOnLight = Color(0xFFB26A00)
    val Danger = Color(0xFFF2555A)
    val Ok = Color(0xFF3DD68C)

    /** 品牌渐变（紫 → 青）。 */
    val Gradient = Brush.linearGradient(listOf(Color(0xFF7A5CFF), Color(0xFF4E6BFF), Color(0xFF22D3EE)))

    /** 圆角五档，与 Flutter 侧 AppShape 对齐。 */
    val RadiusSm = 10.dp
    val RadiusMd = 14.dp
    val RadiusLg = 20.dp
    val RadiusXl = 28.dp

    /** 间距阶梯（4 的倍数）。 */
    val GapXs = 4.dp
    val GapSm = 8.dp
    val GapMd = 12.dp
    val GapLg = 16.dp
    val GapXl = 24.dp
    val GapXxl = 32.dp

    /** 断点：只做手机 / 平板两档，不做桌面档。 */
    val TabletBreakpoint = 720.dp

    // ---------------------------- 壳层结构尺寸 ----------------------------
    // 2.4 把顶栏压成一行浮控件、侧栏改成三段抽屉，尺寸全部收在这里。
    // 命名按"这一格是什么"而不是"多大"，改数值时不用回头改一堆语义。

    /** 顶栏总高（不含状态栏内边距）。两行旧顶栏 ≈95dp，压到 52dp 等于把 43dp 还给对话区。 */
    val BarHeight = 52.dp

    /** 顶栏控件的**视觉**直径。热区比它大一圈，见 TopIconButton。 */
    val Ctrl = 34.dp

    /** 顶栏圆钮里的图标。18 在 34 的圆里视觉居中且不显空。 */
    val CtrlIcon = 18.dp

    /** 手机抽屉宽。280 装不下「48 行 + 两行字 + 右侧箭头」，300 才够。 */
    val DrawerW = 300.dp

    /** 抽屉会话行高。48 = 两行字（13.5 + 10.5）刚好居中。 */
    val DrawerRow = 48.dp

    /** 抽屉顶部品牌行高（mark 30 + 上下各 5）。 */
    val BrandRow = 40.dp

    /** 抽屉搜索框高。38 是"比 Tab 胶囊高一点、比列表行矮一点"的中间值。 */
    val SearchH = 38.dp

    /** 顶栏状态胶囊高。24 只放得下 12sp 一行字，就是这个用途。 */
    val StatusCapsuleH = 24.dp

    /** 平板内容最大宽度。 */
    val MaxContentWidth = 860.dp

    /** 动效时长，与 Flutter 侧 AppMotion 前四档对齐。 */
    const val PressMs = 90
    const val QuickMs = 160
    const val StandardMs = 240
    const val EmphasizedMs = 340
}

/** 侧边导航在平板档的展开策略。 */
enum class QyraDensity { Phone, Tablet }

val LocalQyraDensity = compositionLocalOf { QyraDensity.Phone }

/** 等宽字体族（代码、路径、日志统一用它，前后端同一观感）。 */
val MonoFont = FontFamily.Monospace

/**
 * 当前是不是浅色表皮。
 *
 * 判定跟着 `ConfigPanelScreen` 里已有的写法走（`surface.luminance() < 0.5f`），
 * 不再另造一套 `isSystemInDarkTheme()`：用户在设置里可以把主题强制成浅色，
 * 那时系统仍是深色，按系统判断会给出"深色材质 + 浅色页面"的错误组合。
 */
@Composable
fun qyraSurfaceIsLight(): Boolean =
    MaterialTheme.colorScheme.surface.luminance() < 0.5f

/**
 * 状态点色：深色主题给 [QyraTokens.Warn]，浅色主题自动换成 [QyraTokens.WarnOnLight]。
 *
 * 为什么要有这个函数而不是让每处自己挑色：白底上的 1.9:1 不是"设计选择"，是缺陷。
 * 传进来的只有 [QyraTokens.Warn] 会被换档，其它强调色（Cyan / Seed）在白底本来就够，
 * 原样返回 —— 这样四个页面不用改一行就能一起被修好。
 */
@Composable
fun qyraStatusColor(base: Color = QyraTokens.Warn): Color =
    if (base == QyraTokens.Warn && qyraSurfaceIsLight()) QyraTokens.WarnOnLight else base

private val DarkScheme = darkColorScheme(
    primary = QyraTokens.Seed,
    onPrimary = Color.White,
    secondary = QyraTokens.Cyan,
    onSecondary = Color(0xFF04222A),
    background = QyraTokens.DarkBg,
    onBackground = QyraTokens.OnDark,
    surface = QyraTokens.DarkBgAlt,
    onSurface = QyraTokens.OnDark,
    surfaceVariant = Color(0xFF171D2C),
    onSurfaceVariant = QyraTokens.OnDarkVariant,
    outline = QyraTokens.OutlineDark,
    outlineVariant = QyraTokens.OutlineDark,
    error = QyraTokens.Danger,
)

private val LightScheme = lightColorScheme(
    primary = QyraTokens.Seed,
    onPrimary = Color.White,
    secondary = Color(0xFF0E93A8),
    onSecondary = Color.White,
    background = QyraTokens.LightBg,
    onBackground = QyraTokens.OnLight,
    surface = Color.White,
    onSurface = QyraTokens.OnLight,
    surfaceVariant = Color(0xFFEFF2F9),
    onSurfaceVariant = QyraTokens.OnLightVariant,
    outline = QyraTokens.OutlineLight,
    outlineVariant = QyraTokens.OutlineLight,
    error = QyraTokens.Danger,
)

private val QyraShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(QyraTokens.RadiusSm),
    medium = RoundedCornerShape(QyraTokens.RadiusMd),
    large = RoundedCornerShape(QyraTokens.RadiusLg),
    extraLarge = RoundedCornerShape(QyraTokens.RadiusXl),
)

private val QyraTypography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        titleLarge = TextStyle(
            fontSize = 19.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleMedium = TextStyle(
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
        bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
        labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.3.sp),
    )
}

/**
 * 应用主题。[dark] 由用户在设置里显式指定；传 null 跟随系统。
 */
@Composable
fun QyraTheme(
    dark: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val useDark = dark ?: isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = if (useDark) DarkScheme else LightScheme,
        shapes = QyraShapes,
        typography = QyraTypography,
    ) {
        CompositionLocalProvider(
            LocalQyraDensity provides QyraDensity.Phone,
            content = content,
        )
    }
}
