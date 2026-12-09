package com.qyra.ai.ui.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 技能表编解码。
 *
 * 这套自定义分隔符格式的唯一风险是"正文里恰好出现了分隔符/反斜杠"，
 * 而它出错的表现极其隐蔽：技能还在，只是后半段不见了。所以往返测试必须带
 * 换行、引号、反斜杠这些真实提示词里会出现的东西。
 */
class QyraSkillCodecTest {

    private fun skill(
        id: String = "s1",
        name: String = "代码审查",
        summary: String = "按严重程度列出问题",
        prompt: String = "请审查下面的代码",
        builtin: Boolean = false,
        enabled: Boolean = true,
    ) = QyraSkill(id, name, summary, prompt, builtin, enabled)

    @Test
    fun `往返保留全部字段`() {
        val input = listOf(
            skill(id = "a", name = "甲", summary = "一", prompt = "第一段\n第二段"),
            skill(id = "b", name = "乙", summary = "二", prompt = "另一段", builtin = true, enabled = false),
        )
        val decoded = QyraSkillCodec.decode(QyraSkillCodec.encode(input))
        assertEquals(input, decoded)
    }

    @Test
    fun `正文里的引号与反斜杠不会被吃掉`() {
        // 提示词里写「不要用 \"\"」和正则 \\s 都是常见写法。
        val tricky = """他说："别用 `\\s+` 这种写法"，然后换了一行。"""
        val decoded = QyraSkillCodec.decode(QyraSkillCodec.encode(listOf(skill(prompt = tricky))))
        assertEquals(tricky, decoded.single().prompt)
    }

    @Test
    fun `正文里的分隔字符也能安全往返`() {
        // 用户从别处粘来的文本里带 \u001E / \u001F 是极小概率，但一旦发生
        // 不转义就会把一条拆成两条假记录。
        val weird = "前\u001E中\u001F后"
        val decoded = QyraSkillCodec.decode(QyraSkillCodec.encode(listOf(skill(prompt = weird))))
        assertEquals(1, decoded.size)
        assertEquals(weird, decoded.single().prompt)
    }

    @Test
    fun `坏记录只丢自己`() {
        // 只有 3 个字段（少 prompt）：这条丢掉，其余照读。
        val raw = listOf(
            QyraSkillCodec.encode(listOf(skill(id = "good"))),
            "only\u001Fthree\u001Ffields",
        ).joinToString("\u001E")
        val decoded = QyraSkillCodec.decode(raw)
        assertEquals(listOf("good"), decoded.map { it.id })
    }

    @Test
    fun `空输入返回空表`() {
        assertTrue(QyraSkillCodec.decode(null).isEmpty())
        assertTrue(QyraSkillCodec.decode("").isEmpty())
    }

    @Test
    fun `缺启用位的老数据默认启用`() {
        // 只有 4 段（id/name/summary/prompt）：不能因为缺字段就让技能变成停用。
        val raw = "x\u001F名\u001F摘要\u001F正文"
        val decoded = QyraSkillCodec.decode(raw).single()
        assertTrue(decoded.enabled)
        assertFalse(decoded.builtin)
    }

    @Test
    fun `内置库三条都填全了`() {
        // 内置技能是"开箱即用"的承诺：任何一条缺正文，设置页就会出现一个点开是空的技能。
        for (item in QyraSkillStore.builtin) {
            assertTrue(item.id.isNotBlank())
            assertTrue(item.name.isNotBlank())
            assertTrue(item.summary.isNotBlank())
            assertTrue(item.prompt.isNotBlank())
            assertTrue(item.builtin)
            assertTrue(item.enabled)
        }
        assertEquals(3, QyraSkillStore.builtin.size)
        // id 不能重复：重复会让"改启停"同时改到两条。
        assertEquals(
            QyraSkillStore.builtin.size,
            QyraSkillStore.builtin.map { it.id }.toSet().size,
        )
    }
}
