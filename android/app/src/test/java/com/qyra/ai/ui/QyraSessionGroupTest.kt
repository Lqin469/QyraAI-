package com.qyra.ai.ui

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话分组的纯逻辑测试。
 *
 * 这一层值得测的原因是它**只算时间边界**：今天/昨天/7 天/30 天的分界线错一格，
 * 表现是"昨天聊的会话跑到『7 天内』里"，用户不会报 bug，只会觉得这列表乱。
 * 用固定的 `now` 注入，避免"跑测试的这一刻刚好跨零点"导致偶发失败。
 */
class QyraSessionGroupTest {

    private fun item(
        id: String,
        hoursAgo: Long,
        pinned: Boolean = false,
        title: String = "会话 $id",
        excerpt: String = "",
    ): QyraSessionItem = QyraSessionItem(
        id = id,
        title = title,
        updatedAt = NOW - hoursAgo * 3_600_000L,
        count = 2,
        mode = QyraMode.AiQyll,
        pinned = pinned,
        excerpt = excerpt,
    )

    @Test
    fun `置顶单独成组且排在第一位`() {
        val groups = groupSessions(
            listOf(item("a", 1), item("b", 100, pinned = true)),
            now = NOW,
        )
        assertEquals("置顶", groups.first().label)
        assertEquals(listOf("b"), groups.first().items.map { it.id })
    }

    @Test
    fun `今天和昨天按日历日切分`() {
        // NOW 取当天 12:00：1 小时前一定还在今天，30 小时前一定落在昨天。
        val groups = groupSessions(
            listOf(item("today", 1), item("yesterday", 30)),
            now = NOW,
        )
        val byLabel = groups.associateBy { it.label }
        assertEquals(listOf("today"), byLabel.getValue("今天").items.map { it.id })
        assertEquals(listOf("yesterday"), byLabel.getValue("昨天").items.map { it.id })
    }

    @Test
    fun `7 天内与 30 天内分开`() {
        val groups = groupSessions(
            listOf(item("d3", 3 * 24), item("d20", 20 * 24)),
            now = NOW,
        )
        val byLabel = groups.associateBy { it.label }
        assertEquals(listOf("d3"), byLabel.getValue("7 天内").items.map { it.id })
        assertEquals(listOf("d20"), byLabel.getValue("30 天内").items.map { it.id })
    }

    @Test
    fun `超过 30 天进更早`() {
        val groups = groupSessions(listOf(item("old", 200 * 24)), now = NOW)
        assertEquals("更早", groups.single().label)
    }

    @Test
    fun `时间戳为 0 的脏数据落到更早而不是消失`() {
        val dirty = QyraSessionItem(
            id = "dirty",
            title = "脏数据",
            updatedAt = 0L,
            count = 0,
            mode = QyraMode.AiQyll,
        )
        val groups = groupSessions(listOf(dirty), now = NOW)
        assertEquals(listOf("dirty"), groups.single().items.map { it.id })
        assertEquals("更早", groups.single().label)
    }

    @Test
    fun `空组不出现`() {
        // 只有今天有会话：不该出现"昨天 · 0"这种空标题，它看起来像加载失败。
        val groups = groupSessions(listOf(item("a", 1)), now = NOW)
        assertEquals(1, groups.size)
        assertTrue(groups.none { it.items.isEmpty() })
    }

    @Test
    fun `空清单返回空分组`() {
        assertTrue(groupSessions(emptyList(), now = NOW).isEmpty())
    }

    @Test
    fun `组内保持传入顺序不重排`() {
        // Dart 已按 updatedAt 倒序排好，宿主再排一次就会两套规则打架。
        val groups = groupSessions(
            listOf(item("first", 1), item("second", 2), item("third", 3)),
            now = NOW,
        )
        assertEquals(listOf("first", "second", "third"), groups.single().items.map { it.id })
    }

    @Test
    fun `搜索命中标题与正文`() {
        val target = item("a", 1, title = "gradle 构建失败", excerpt = "proguard 规则写错了")
        assertTrue(target.matches("gradle"))
        assertTrue(target.matches("proguard"))
        // 大小写不敏感：用户不会记得自己在哪打了大写。
        assertTrue(target.matches("GRADLE"))
        assertFalse(target.matches("kotlin"))
        // 空查询视为不过滤（真实调用方本来就会原样返回整张表）。
        assertTrue(target.matches("  "))
    }

    @Test
    fun `正文命中时给出片段而标题命中时不给`() {
        val target = item("a", 1, title = "构建问题", excerpt = "这次是 proguard 的规则写错了，keep 漏了一行")
        // 标题已命中：不再给片段，否则 44dp 的行里两处都在说"命中了"。
        assertNull(target.matchedExcerpt("构建"))
        val snippet = target.matchedExcerpt("proguard")
        assertTrue(snippet != null && snippet.contains("proguard"))
        assertNull(target.matchedExcerpt(""))
        assertNull(target.matchedExcerpt("完全无关的词"))
    }

    private companion object {
        /** 固定成"某天 12:00"，让今天/昨天的分界在任何时区都稳定。 */
        val NOW: Long = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}
