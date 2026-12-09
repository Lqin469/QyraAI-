package com.qyra.ai.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.statusDot
import com.qyra.ai.ui.sessionCardHairline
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
 * 状态标签：一个点 + 一句事实。不能用的链路配黄点，能用的配绿点。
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
                        color = mode.statusDot(),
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

/**
 * 删除会话的确认弹窗。
 *
 * 为什么删除一定要二次确认：消息只存在本机、没有云端回收站，误触一次就是永久的。
 * 抽屉里删除键和整行只隔 44dp，手指划一下就点得到 —— 这一层确认是唯一的兜底。
 *
 * 文案写**会话标题**而不写"该会话"：列表里可能有两条标题一样的会话，
 * 弹窗里必须说清删的是哪一条，否则用户点了"删除"还在猜。标题加粗是唯一的强调，
 * 不再加图标/红色标题 —— 红字标题会把整个弹窗染成"灾难现场"，而这里只是一次删除。
 *
 * 两个页面（抽屉 / 会话页）共用：删除是同一件事，两处弹窗长得不一样会让人
 * 以为是两种不同后果。
 */
@Composable
fun QyraDeleteSessionDialog(
    title: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(QyraTokens.RadiusMd),
        // 走 surface 实底：弹窗浮在渐变页面上，半透明底会让背后的列表标题透上来。
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "删除这条会话？",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Text(
                text = buildAnnotatedString {
                    append("「")
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(title) }
                    append("」及其消息会从本机删除，不可撤销。")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            // 只有按钮文字是 error 色：删除入口要能被一眼认出来，但不需要整块红底。
            TextButton(onClick = onConfirm) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

/**
 * 会话行：抽屉与会话页共用的**同一个**组件。
 *
 * 为什么必须是同一个：这两处是同一份 `sessions` 表的两扇窗，用户会在"抽屉里点一下、
 * 跳到会话页看见它排第一"。行高、选中描边、删除键位置只要有一处不同，
 * 切过去就像换了个列表。
 *
 * 材质遵循 2.5：**选中**才是实底 [QyraTokens.SurfaceCard] + 1dp 满色描边，**未选中**是
 * 透明底 + 发丝线 —— 选中靠"描边 + 实底"两件事一起说，不靠加 alpha：
 * `surface.copy(alpha=…)` 叠在渐变页面上，每张卡的底色都会跟着背后的渐变漂一格，
 * 一排看下来像"每张颜色都不一样"；而紫 #7A5CFF 半透明描边压在深底上只有 2:1 出头，
 * 抗锯齿一糊就跌破 3:1，所以描边给满色。
 *
 * 2.8 两处结构变化：
 * · **行尾的 × 删掉了**，改为 [onLongPress] 打开动作面板 —— 理由见 [QyraSessionActionSheet]；
 * · 多了一个 [pinned] 图钉与 [query] 高亮。高亮只用"加粗 + 模式色"，
 *   不铺底色：整行底色一变，选中态（实底 + 描边）就分不出来了。
 *
 * 语义仍是一组单选（Role.RadioButton + selected）：这是"选中其中一条"，不是换页。
 * 用 combinedClickable 而不是 selectable 是为了接长按 —— selectable 没有长按槽位，
 * 而这两个手势必须共用同一个 pointerInput，拆成两层必然互相抢事件。
 */
@Composable
fun QyraSessionRow(
    title: String,
    /** 副标题（时间 · N 条）。由调用方拼好：抽屉和列表页要的信息量可能不同。 */
    subtitle: String,
    selected: Boolean,
    mode: QyraMode,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    /** 长按：打开动作面板。null = 这一处不支持长按（例如多选态里由 tick 接管）。 */
    onLongPress: (() -> Unit)? = null,
    /**
     * 固定行高。抽屉是 48 的通栏列表（高度必须统一，否则滚动时行会跳）；
     * 会话页给 null，按内距自然撑开 —— 那里是卡片，高度跟着字号走更稳。
     */
    height: Dp? = null,
    pinned: Boolean = false,
    /** 搜索关键词：标题里命中的那一段加粗染色。空串 = 不高亮。 */
    query: String = "",
    /** 行尾自定义内容（多选态放勾选圈）。传了就不再画图钉以外的任何东西。 */
    trailing: @Composable (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(QyraTokens.RadiusSm)
    Row(
        modifier = modifier
            .fillMaxWidth()
            // 高度放在手势之前：热区必须覆盖整行，不能只包住文字。
            .then(if (height != null) Modifier.height(height) else Modifier)
            .clip(shape)
            .background(if (selected) scheme.surface else Color.Transparent, shape)
            .border(
                width = 1.dp,
                color = if (selected) mode.colors.last() else sessionCardHairline(),
                shape = shape,
            )
            .combinedClickable(
                role = Role.RadioButton,
                onClick = onOpen,
                // 长按的动作名带上标题：读屏在列表里连听 30 个"更多操作"时，
                // 只有标题能区分按的是哪一条。
                onLongClickLabel = "更多操作：$title",
                onLongClick = onLongPress,
            )
            .semantics { this.selected = selected }
            .padding(
                start = QyraTokens.GapMd,
                // 固定行高（抽屉 48）时不能再加纵向内距：48 - 18 只剩 30，
                // 两行字要被切、行尾的热区还会被压成 30dp。
                top = if (height == null) 9.dp else 0.dp,
                end = QyraTokens.GapXs,
                bottom = if (height == null) 9.dp else 0.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 模式色点：7dp 的渐变点，一眼看出这条会话属于哪条执行链路。
        // 不用图标 —— 抽屉里 30 行全画同一个气泡图标，除了占地方什么也没说。
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(Brush.linearGradient(mode.colors), RoundedCornerShape(50)),
        )
        Spacer(Modifier.width(QyraTokens.GapSm))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (pinned) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        // 图钉是状态不是动作：读屏已经在副标题里听得到分组，
                        // 这里不重复念，只留给视觉。
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = mode.colors.last(),
                    )
                    Spacer(Modifier.width(3.dp))
                }
                Text(
                    text = highlightMatch(title, query, mode.colors.last()),
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = subtitle,
                fontFamily = MonoFont,
                fontSize = 10.5.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) {
            // 多选态：不再画任何"行尾动作"，勾选圈是唯一可点的目标。
            trailing()
        }
    }
}

/**
 * 把标题里命中 [query] 的片段染成模式色并加粗。
 *
 * 只改字色与字重、不改字号：一行 13.5sp 里塞两种字号会让基线跳动，
 * 看起来像排版出错。问空串或没命中时原样返回 —— 用 AnnotatedString 走一遍空高亮
 * 在长列表里是纯浪费。
 */
private fun highlightMatch(text: String, query: String, accent: Color): AnnotatedString {
    val q = query.trim()
    if (q.isEmpty()) return AnnotatedString(text)
    val index = text.indexOf(q, ignoreCase = true)
    if (index < 0) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text.substring(0, index))
        withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) {
            append(text.substring(index, index + q.length))
        }
        append(text.substring(index + q.length))
    }
}
