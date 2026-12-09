package com.qyra.ai.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.qyra.ai.ui.theme.QyraTokens
import com.qyra.ai.ui.theme.qyraSurfaceIsLight
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 一条会话。
 *
 * 数据全部来自 Dart（消息也只存在 Dart 侧），宿主不持有正文 —— 这里只有列表要用的
 * 五个字段：谁、标题、什么时候动的、有几条、属于哪条执行链路。
 *
 * 放在 `ui` 包而不是 `QyraRoot.kt` 里，是因为抽屉与会话页要用**同一个**类型：
 * 这两处是同一份数据的两扇窗，各定义一份必然会在字段上走样。
 *
 * 字段名与 Dart 侧 `sessions` 推送的 map 键一一对应（id/title/updatedAt/count/modeId），
 * 但**不**带 `modeId` 那种字符串：映射在宿主入口一次性做完，UI 层只认枚举。
 */
data class QyraSessionItem(
    val id: String,
    val title: String,
    /** 毫秒时间戳；0 表示 Dart 没给出可用值（见 [formatSessionWhen]）。 */
    val updatedAt: Long,
    /** 这条会话里的消息条数。 */
    val count: Int,
    val mode: QyraMode,
)

/**
 * 时间标签：刚刚 / N 分钟前 / N 小时前 / 昨天 / MM-dd / 未知。
 *
 * 为什么不用 `DateUtils.getRelativeTimeSpanString`：它给的是「3 天前」这种越来越长的
 * 句子，而这一格只有 10.5sp 宽、要和「· N 条」挤在同一行，超过四个字就被 ellipsis。
 * 超过一天直接落成日期，宽度反而稳定。
 *
 * 顺序有讲究：「N 小时前」排在「昨天」之前 —— 今天 10 点看昨晚 23 点的会话，
 * 说「11 小时前」比「昨天」更有用；只有跨过 24 小时之后「昨天」才不歧义。
 */
internal fun formatSessionWhen(ms: Long, now: Long = System.currentTimeMillis()): String {
    if (ms <= 0L) return "未知"
    val diff = now - ms
    // 时钟回拨 / Dart 的时间戳比本机快，都会让 diff 变负：按"刚刚"处理，不显示负数。
    if (diff < MINUTE_MS) return "刚刚"
    if (diff < HOUR_MS) return "${diff / MINUTE_MS} 分钟前"
    if (diff < DAY_MS) return "${diff / HOUR_MS} 小时前"
    if (isYesterday(ms, now)) return "昨天"
    return SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(ms))
}

/**
 * 会话卡的发丝线。
 *
 * 深色直接给 [QyraTokens.HairlineDark]（白 10%）；浅色必须换成 `onSurface@10%` ——
 * 白线画在白卡上等于没画，卡片边界会整片消失。两档合在一个函数里，
 * 抽屉与会话页才不会一处深一处浅。
 */
@Composable
internal fun sessionCardHairline(): Color = if (qyraSurfaceIsLight()) {
    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
} else {
    QyraTokens.HairlineDark
}

/** 昨天的判断按**日历日**而不是「往前推 24 小时」：跨零点之后没有人会说"昨天是 1 小时前"。 */
private fun isYesterday(ms: Long, now: Long): Boolean {
    val then = Calendar.getInstance().apply { timeInMillis = ms }
    // 用 Calendar.add(DAY_OF_YEAR, -1) 而不是减 86400000：夏令时那天只有 23 小时，
    // 直接减毫秒会算到前天或今天去。add 走的是日历语义。
    val yesterday = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -1)
    }
    return then.get(Calendar.YEAR) == yesterday.get(Calendar.YEAR) &&
        then.get(Calendar.DAY_OF_YEAR) == yesterday.get(Calendar.DAY_OF_YEAR)
}

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 3_600_000L
private const val DAY_MS = 86_400_000L
