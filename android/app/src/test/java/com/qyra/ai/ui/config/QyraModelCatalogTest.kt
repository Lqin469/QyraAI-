package com.qyra.ai.ui.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模型列表拉取的纯逻辑测试。
 *
 * 为什么这些测试必须存在：解析用的是正则而不是 JSON 库（见 [QyraModelCatalog] 的注释），
 * 正则最容易在"多加一条规则"时静默漏掉一整类格式 —— 而线上表现只是
 * "点测试连接，模型下拉还是那两项"，没有任何报错。
 */
class QyraModelCatalogTest {

    @Test
    fun `modelsUrl 拼在基准路径后`() {
        assertEquals(
            "https://api.deepseek.com/models",
            QyraModelCatalog.modelsUrl("https://api.deepseek.com"),
        )
        assertEquals(
            "https://api.deepseek.com/v1/models",
            QyraModelCatalog.modelsUrl("https://api.deepseek.com/v1"),
        )
    }

    @Test
    fun `modelsUrl 去掉尾部斜杠且不重复补 models`() {
        assertEquals(
            "https://api.deepseek.com/models",
            QyraModelCatalog.modelsUrl("https://api.deepseek.com///"),
        )
        // 用户直接粘了完整端点：不能再补一次。
        assertEquals(
            "https://api.deepseek.com/models",
            QyraModelCatalog.modelsUrl("https://api.deepseek.com/models"),
        )
    }

    @Test
    fun `modelsUrl 空串回落到官方默认`() {
        assertEquals(
            "https://api.deepseek.com/models",
            QyraModelCatalog.modelsUrl("   "),
        )
    }

    @Test
    fun `parse 支持 OpenAI 的 data 数组`() {
        val raw = """
            {"object":"list","data":[
              {"id":"deepseek-chat","object":"model","owned_by":"deepseek"},
              {"id":"deepseek-reasoner","object":"model","owned_by":"deepseek"}
            ]}
        """.trimIndent()
        assertEquals(
            listOf("deepseek-chat", "deepseek-reasoner"),
            QyraModelCatalog.parse(raw),
        )
    }

    @Test
    fun `parse 支持 Ollama 的 name 字段`() {
        val raw = """{"models":[{"name":"qwen2.5:7b"},{"name":"llama3:8b"}]}"""
        assertEquals(listOf("qwen2.5:7b", "llama3:8b"), QyraModelCatalog.parse(raw))
    }

    @Test
    fun `parse 支持纯字符串数组`() {
        assertEquals(listOf("a", "b"), QyraModelCatalog.parse("""["a","b"]"""))
    }

    @Test
    fun `parse 去重且保持响应顺序`() {
        // 厂商把主推模型放前面是有意的，按字母排会把 chat 排到 reasoner 后面。
        val raw = """[{"id":"z-model"},{"id":"a-model"},{"id":"z-model"}]"""
        assertEquals(listOf("z-model", "a-model"), QyraModelCatalog.parse(raw))
    }

    @Test
    fun `parse 对非列表响应返回空`() {
        // HTML 错误页、{"error":...} 都不该被当成"有模型"，否则界面会显示 0 个模型的成功态。
        assertTrue(QyraModelCatalog.parse("<html>502 Bad Gateway</html>").isEmpty())
        assertTrue(QyraModelCatalog.parse("""{"error":{"message":"bad key"}}""").isEmpty())
        assertTrue(QyraModelCatalog.parse("").isEmpty())
    }

    @Test
    fun `toOptions 给已知 id 配友好名`() {
        val options = QyraModelCatalog.toOptions(listOf("deepseek-chat", "some-custom-model"))
        assertEquals("DeepSeek-V3", options[0].label)
        // 认不出的模型原样显示 id —— 编一个名字比显示 id 更误导。
        assertEquals("some-custom-model", options[1].label)
        assertEquals("deepseek-chat", options[0].id)
    }

    @Test
    fun `normalize 把过期 id 回落到第一个`() {
        // 纯净状态下表里只有内置两项，一个拉回来过的 id 应当被夹回默认值 ——
        // 请求里发不存在的模型名会直接 400，而界面只会说"请求失败"。
        QyraModels.install(emptyList())
        assertEquals("deepseek-chat", QyraModels.normalize("gpt-4o"))
        assertEquals("deepseek-reasoner", QyraModels.normalize("deepseek-reasoner"))
        assertEquals("deepseek-chat", QyraModels.normalize("  "))
    }
}
