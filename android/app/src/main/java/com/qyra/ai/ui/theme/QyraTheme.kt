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
