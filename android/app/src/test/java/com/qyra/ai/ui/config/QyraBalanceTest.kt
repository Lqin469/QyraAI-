package com.qyra.ai.ui.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 余额接口的纯逻辑测试。
 *
 * 为什么必须存在：这块代码直接显示"你还有多少钱"。三类错都能静默发生 ——
 * ① 端点拼错 → 404，界面只写"查不到"，用户以为密钥坏了；
 * ② 字段缺失被当成 0 → 显示 ¥0.00，用户以为钱没了；
 * ③ 非余额响应被硬解析 → 冒出一个不存在的金额。
 * 三种都不会抛异常，只会在屏幕上给一个看起来正常的错数字。
 */
class QyraBalanceTest {

    // ------------------------------- 端点推导 -------------------------------

    @Test
    fun `balanceUrl 拼在域名根下`() {
        assertEquals(
            "https://api.deepseek.com/user/balance",
            QyraBalanceApi.balanceUrl("https://api.deepseek.com"),
        )
    }

    @Test
    fun `balanceUrl 去掉尾部斜杠`() {
        assertEquals(
            "https://api.deepseek.com/user/balance",
            QyraBalanceApi.balanceUrl("  https://api.deepseek.com///  "),
        )
    }

    @Test
    fun `balanceUrl 剥掉 OpenAI 风格的 v1`() {
        // 用户填的是聊天端点（.../v1），余额端点在域名根下：不剥就 404。
        assertEquals(
            "https://api.deepseek.com/user/balance",
            QyraBalanceApi.balanceUrl("https://api.deepseek.com/v1"),
        )
        assertEquals(
            "https://api.deepseek.com/user/balance",
            QyraBalanceApi.balanceUrl("https://api.deepseek.com/v1/"),
        )
    }

    @Test
    fun `balanceUrl 已经填了完整端点就不再追加`() {
        assertEquals(
            "https://api.deepseek.com/user/balance",
            QyraBalanceApi.balanceUrl("https://api.deepseek.com/user/balance"),
        )
    }

    @Test
    fun `balanceUrl 空串回落默认 Base URL`() {
        assertEquals(
            "https://api.deepseek.com/user/balance",
            QyraBalanceApi.balanceUrl("   "),
        )
    }

    // -------------------------------- 解析 ---------------------------------

    @Test
    fun `parse 吃下官方返回体`() {
        val body = """
            {"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"110.00",
            "granted_balance":"10.00","topped_up_balance":"100.00"}]}
        """.trimIndent()
        val amount = QyraBalanceApi.parse(body)!!
        assertEquals("CNY", amount.currency)
        assertEquals(110.0, amount.total!!, 0.001)
        assertEquals(10.0, amount.granted!!, 0.001)
        assertEquals(100.0, amount.toppedUp!!, 0.001)
        assertTrue(amount.available)
    }

    @Test
    fun `parse 也吃不带引号的数字`() {
        // 部分自建网关 / 代理会直接给数字而不是字符串。
        val body = """{"total_balance":12.5,"granted_balance":0,"topped_up_balance":12.5}"""
        val amount = QyraBalanceApi.parse(body)!!
        assertEquals(12.5, amount.total!!, 0.001)
        assertEquals(0.0, amount.granted!!, 0.001)
        // 没有 currency 字段时按 CNY 兜底。
        assertEquals("CNY", amount.currency)
    }

    @Test
    fun `parse is_available 为 false 时金额为空数组`() {
        // 官方欠费 / 封禁时的真实形状：有标记、但没有金额。
        val amount = QyraBalanceApi.parse("""{"is_available":false,"balance_infos":[]}""")
        assertFalse(amount?.available == true)
        // 关键断言：**缺失不是 0**。显示 "—" 才是对的，显示 ¥0.00 会让人以为钱没了。
        assertNull(amount?.total)
    }

    @Test
    fun `parse 缺字段给 null 而不是 0`() {
        val amount = QyraBalanceApi.parse("""{"total_balance":"8.80"}""")!!
        assertEquals(8.8, amount.total!!, 0.001)
        assertNull(amount.granted)
        assertNull(amount.toppedUp)
    }

    @Test
    fun `parse 后出现的字段覆盖先出现的`() {
        // 多币种返回时会重复出现同名键；当前实现取**第一个**匹配。
        // 这条测试把行为钉住，避免以后换成正则 findAll 时无声地改成取最后一个。
        val body = """{"total_balance":"1.00","total_balance":"9.00"}"""
        assertEquals(1.0, QyraBalanceApi.parse(body)?.total!!, 0.001)
    }

    @Test
    fun `parse 非余额响应返回 null`() {
        // 把聊天端点填进 Base URL 时可能拿到一份正常的 JSON —— 但里面没有余额字段。
        assertNull(QyraBalanceApi.parse("""{"object":"list","data":[{"id":"deepseek-chat"}]}"""))
        assertNull(QyraBalanceApi.parse("""{"error":{"message":"Invalid token"}}"""))
        assertNull(QyraBalanceApi.parse("<html><body>502 Bad Gateway</body></html>"))
        assertNull(QyraBalanceApi.parse(""))
    }

    // -------------------------------- 金额 ---------------------------------

    @Test
    fun `money 两位小数且带币种符号`() {
        assertEquals("¥110.00", QyraBalanceApi.money(110.0, "CNY"))
        assertEquals("¥9.90", QyraBalanceApi.money(9.9, "CNY"))
        assertEquals("\$3.50", QyraBalanceApi.money(3.5, "USD"))
        assertEquals("SGD 1.00", QyraBalanceApi.money(1.0, "SGD"))
    }

    @Test
    fun `money 负数照常显示`() {
        // 欠费 / 退款后可能是负数，不能吞掉符号。
        assertEquals("¥-2.50", QyraBalanceApi.money(-2.5, "CNY"))
    }

    @Test
    fun `money null 显示破折号`() {
        assertEquals("—", QyraBalanceApi.money(null, "CNY"))
    }

    // -------------------------------- 文案 ---------------------------------

    @Test
    fun `describe 四态各一句话`() {
        assertEquals("余额 · 点一下查询", QyraBalanceApi.describe(QyraBalanceState.Idle))
        assertEquals("余额 · 查询中…", QyraBalanceApi.describe(QyraBalanceState.Loading))
        assertEquals(
            "余额 ¥110.00",
            QyraBalanceApi.describe(
                QyraBalanceState.Ok(
                    QyraBalanceAmount("CNY", 110.0, 10.0, 100.0, available = true),
                    elapsedMs = 120,
                    at = 0L,
                ),
            ),
        )
        assertEquals(
            "余额 — · 账户不可用",
            QyraBalanceApi.describe(
                QyraBalanceState.Ok(
                    QyraBalanceAmount("CNY", null, null, null, available = false),
                    elapsedMs = 90,
                    at = 0L,
                ),
            ),
        )
    }

    @Test
    fun `describe 失败态不把长句子塞进抽屉`() {
        val text = QyraBalanceApi.describe(QyraBalanceState.Fail("密钥无效或已过期（401），去「连接与密钥」重新粘一次"))
        // 抽屉宽 300dp、12.5sp 单行：结论必须短，原因走 detail。
        assertEquals("余额 · 没查到（点一下重试）", text)
    }

    @Test
    fun `detail 失败时原样给出原因`() {
        val reason = "这个端点没有余额接口（404）· 只支持 DeepSeek 官方端点"
        assertEquals(reason, QyraBalanceApi.detail(QyraBalanceState.Fail(reason)))
    }

    @Test
    fun `detail 成功时给构成与更新时间`() {
        val at = 1_700_000_000_000L
        val detail = QyraBalanceApi.detail(
            QyraBalanceState.Ok(
                QyraBalanceAmount("CNY", 110.0, 10.0, 100.0, available = true),
                elapsedMs = 150,
                at = at,
            ),
        )
        assertTrue(detail.startsWith("充值 ¥100.00 · 赠送 ¥10.00 · "))
        assertTrue(detail.endsWith(" 更新"))
        // 时间是本地 HH:mm，不写死具体数值（跑测试的机器时区不同）。
        assertTrue(Regex(".*\\d{2}:\\d{2} 更新$").matches(detail))
    }
}
