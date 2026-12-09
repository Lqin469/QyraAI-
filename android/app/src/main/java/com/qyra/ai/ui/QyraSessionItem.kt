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
    /**
     * 是否置顶（2.8）。置顶的排在最前、单独一组。
     *
     * 置顶状态由 Dart 持久化（它是会话数据的一部分），宿主只负责分组与显示。
     */
    val pinned: Boolean = false,
    /**
     * 正文摘要（2.8）：最后一条用户消息压成一行、截断到 80 字。
     *
     * 为什么宿主也拿一份：搜索要支持"按内容找"，而正文只存在 Dart 侧。
     * 每次都发一条通道消息去问 Dart「这个关键词命中哪些会话」会在每个按键上
     * 往返一次，输入法下光速打字就会排队；推送时顺手带一行摘要，
     * 宿主本地就能过滤并显示命中片段，零往返。
     */
    val excerpt: String = "",
)

/**
 * 会话分组（2.8）。
 *
 * 分组只在**宿主**做，Dart 仍然只按 `updatedAt` 倒序给一整张表 ——
 * 排序规则只有一处，分组只是把它切成段，不会出现"两边各排一次、谁在前面看谁先跑"。
 */
data class QyraSessionGroup(val label: String, val items: List<QyraSessionItem>)

/**
 * 把清单切成「置顶 / 今天 / 昨天 / 7 天内 / 30 天内 / 更早」。
 *
 * 六档而不是"今天 / 更早"两档：会话最多留 30 条，两档会让"更早"里堆 25 条，
 * 分组等于没做；而五档时间粒度与人的记忆方式对得上（昨天、上周、上个月）。
 *
 * 空组不出现 —— 一个只有标题没有内容的组，看起来像加载失败。
 * 组内顺序**保持传入顺序**，不重排：Dart 已经按 updatedAt 倒序排好。
 */
fun groupSessions(
    items: List<QyraSessionItem>,
    now: Long = System.currentTimeMillis(),
): List<QyraSessionGroup> {
    if (items.isEmpty()) return emptyList()
    val pinned = items.filter { it.pinned }
    val rest = items.filterNot { it.pinned }

    // 时间边界都按**日历日**算，不按"往前推 N×24 小时"：跨零点之后没有人会说
    // "昨天是 3 小时前"。今天的起点 = 今天 00:00。
    val todayStart = startOfDay(now)
    val yesterdayStart = todayStart - DAY_MS
    val weekStart = todayStart - 6 * DAY_MS
    val monthStart = todayStart - 29 * DAY_MS

    val buckets = linkedMapOf<String, MutableList<QyraSessionItem>>(
        "今天" to mutableListOf(),
        "昨天" to mutableListOf(),
        "7 天内" to mutableListOf(),
        "30 天内" to mutableListOf(),
        "更早" to mutableListOf(),
    )
    for (item in rest) {
        val label = when {
            item.updatedAt <= 0L -> "更早"
            item.updatedAt >= todayStart -> "今天"
            item.updatedAt >= yesterdayStart -> "昨天"
            item.updatedAt >= weekStart -> "7 天内"
            item.updatedAt >= monthStart -> "30 天内"
            else -> "更早"
        }
        buckets.getValue(label).add(item)
    }

    val groups = mutableListOf<QyraSessionGroup>()
    if (pinned.isNotEmpty()) groups.add(QyraSessionGroup("置顶", pinned))
    for ((label, bucket) in buckets) {
        if (bucket.isNotEmpty()) groups.add(QyraSessionGroup(label, bucket))
    }
    return groups
}

/**
 * 关键词是否命中这条会话。命中范围是**标题 + 正文摘要**。
 *
 * 为什么不让空查询命中一切：调用方本来就会在空查询时原样返回整张表，
 * 这里再返回 true 只是让"有没有过滤"这件事变得看不出来。
 */
fun QyraSessionItem.matches(query: String): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    return title.contains(q, ignoreCase = true) || excerpt.contains(q, ignoreCase = true)
}

/**
 * 命中片段：标题没命中但正文命中时，副标题换成摘要里那一小段。
 *
 * 返回 null 表示"标题已经命中"，调用方照常显示时间与条数 ——
 * 两处都说命中会把 44dp 的行塞满，反而看不到最该看的那一行。
 */
fun QyraSessionItem.matchedExcerpt(query: String): String? {
    val q = query.trim()
    if (q.isEmpty()) return null
    if (title.contains(q, ignoreCase = true)) return null
    val index = excerpt.indexOf(q, ignoreCase = true)
    if (index < 0) return null
    // 命中处前后各留 8 个字符：只看 "…keyword…" 而没有上下文，用户还得自己回忆。
    val start = (index - 8).coerceAtLeast(0)
    val end = (index + q.length + 8).coerceAtMost(excerpt.length)
    val core = excerpt.substring(start, end)
    return (if (start > 0) "…" else "") + core + (if (end < excerpt.length) "…" else "")
}

/** 今天 00:00 的时间戳（按本机时区）。 */
private fun startOfDay(now: Long): Long {
    val calendar = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return calendar.timeInMillis
}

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
