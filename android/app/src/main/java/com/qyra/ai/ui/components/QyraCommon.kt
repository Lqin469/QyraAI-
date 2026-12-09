package com.qyra.ai.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.theme.MonoFont
import com.qyra.ai.ui.theme.QyraTokens
import com.qyra.ai.ui.theme.qyraStatusColor
import kotlin.math.cos
import kotlin.math.sin

/**
 * 品牌标识（Compose 版）：渐变圆角底板 + 环形 Q + 终端插入符。
 *
 * 与 Flutter 侧 QyraMark 同一几何：环半径 0.225s、笔画 0.075s、缺口 24°、
 * 尾钩 1.95 倍环半径。两边画法不同、观感必须一致。
 */
@Composable
fun QyraBrandMark(size: Dp = 36.dp, plate: Boolean = true) {
    Canvas(modifier = Modifier.size(size)) {
        val s = this.size.minDimension
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val ringRadius = s * 0.225f
        val stroke = s * 0.075f

        if (plate) {
            drawRoundRect(
                brush = QyraTokens.Gradient,
                size = Size(s, s),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(s * 0.29f),
            )
        }

        val gap = 24f * (Math.PI.toFloat() / 180f)
        drawArc(
            color = Color.White,
            startAngle = -90f + (gap / 2f) * (180f / Math.PI.toFloat()),
            sweepAngle = 360f - (gap) * (180f / Math.PI.toFloat()),
            useCenter = false,
            topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
            size = Size(ringRadius * 2, ringRadius * 2),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )

        val angle = -Math.PI / 2 - gap / 2
        val tailStart = Offset(
            center.x + (cos(angle) * ringRadius).toFloat(),
            center.y + (sin(angle) * ringRadius).toFloat(),
        )
        val tailEnd = Offset(
            center.x + (cos(angle) * ringRadius * 1.95f).toFloat(),
            center.y + (sin(angle) * ringRadius * 1.95f).toFloat(),
        )
        drawLine(Color.White, tailStart, tailEnd, strokeWidth = stroke, cap = StrokeCap.Round)

        val c = Offset(center.x - s * 0.012f, center.y + s * 0.01f)
        val caret = Path().apply {
            moveTo(c.x - s * 0.045f, c.y - s * 0.05f)
            lineTo(c.x + s * 0.03f, c.y)
            lineTo(c.x - s * 0.045f, c.y + s * 0.05f)
        }
        drawPath(
            path = caret,
            color = Color(0xFF9FF6FF),
            style = Stroke(width = s * 0.052f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/** 页面标题：主标题 + 一行说明。所有页面统一用它，避免各页各写一套。 */
@Composable
fun QyraPageHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = QyraTokens.GapLg, vertical = QyraTokens.GapMd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(QyraTokens.GapMd))
            trailing()
        }
    }
}

/**
 * 状态标签：一个点 + 一句事实。"未接管"必须是黄点，不许装成绿点。
 *
 * 颜色默认走 [qyraStatusColor]：浅色主题下 `Warn` 在白底只有 1.9:1（等于没画），
 * 会自动换成深金 [QyraTokens.WarnOnLight]。调用方（工作台 / 终端 / 会话 / 参数面板）
 * 仍然照旧传 `QyraTokens.Warn`，换档在这一层统一发生 —— 四个页面一行都不用改。
 */
@Composable
fun QyraStatusPill(
    text: String,
    color: Color = qyraStatusColor(),
    mono: Boolean = false,
) {
    // 传 Warn 时按主题换档；其它强调色（Cyan / Seed）在白底够看，原样用。
    val dotColor = qyraStatusColor(color)
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = androidx.compose.foundation.BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(7.dp)) { drawCircle(color = dotColor) }
            Spacer(Modifier.width(6.dp))
            Text(
                text = text,
                fontSize = 11.5.sp,
                fontFamily = if (mono) MonoFont else null,
                fontWeight = if (mono) FontWeight.Medium else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 通用卡片：细线 + 实底，不用阴影（层次靠表面亮度差，不靠投影）。 */
@Composable
fun QyraCard(
    modifier: Modifier = Modifier,
    padding: Dp = QyraTokens.GapLg,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(QyraTokens.RadiusMd),
        // 2.5：由 surface@0.72 改成实底。72% 的卡片叠在渐变页面上，四角的颜色会跟着
        // 页面渐变漂一格，一排卡片并排时看起来"每张底色都不一样"——这正是用户说的
        // "配色杂乱"。改成实底后所有卡片同色，边界交给发丝线。
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline),
        content = {
            Column(modifier = Modifier.padding(padding)) { content() }
        },
    )
}

/** 键值行：左侧灰标签、右侧等宽值。工作台/设置里大量复用。 */
@Composable
fun QyraKeyValue(key: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            fontSize = 12.5.sp,
            fontFamily = MonoFont,
            color = valueColor,
        )
    }
}

/**
 * 运行模式单选行：左侧色条 + 名称 + 真实状态 + 说明 + 选中对勾。
 *
 * 为什么做成公共组件：2.3 起「运行模式」从设置页搬进「模型与参数」面板，
 * 而两处（以及将来的引导页）都必须是**同一个**视觉，复制一份就一定会走样。
 * 选中态只加描边与浅底、不整行染色 —— 模式色已经用在顶栏和气泡上了。
 */
@Composable
fun QyraModeOption(mode: QyraMode, selected: Boolean, onSelect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        color = if (selected) {
            scheme.surfaceVariant.copy(alpha = 0.55f)
        } else {
            Color.Transparent
        },
        border = BorderStroke(
            0.8.dp,
            if (selected) mode.colors.last().copy(alpha = 0.7f) else scheme.outline,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左侧色条：模式色的最小化表达，比整行染色克制。
            Box(
                modifier = Modifier
                    .size(width = 4.dp, height = 30.dp)
                    .background(Brush.linearGradient(mode.colors), RoundedCornerShape(2.dp)),
            )
            Spacer(Modifier.width(QyraTokens.GapMd))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = mode.label,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.width(QyraTokens.GapSm))
                    Text(
                        text = mode.status,
                        fontFamily = MonoFont,
                        fontSize = 10.5.sp,
                        color = QyraTokens.Warn,
                    )
                }
                Text(
                    text = mode.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (selected) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = "已选中",
                    modifier = Modifier.size(18.dp),
                    tint = mode.colors.last(),
                )
            }
        }
    }
}
