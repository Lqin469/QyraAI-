package com.qyra.ai.ui.config

import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/**
 * 模型表 —— **可以是内置两项，也可以是 `GET {base}/models` 拉回来的真实列表**。
 *
 * 为什么做成一个全局可替换的表，而不是让每个下拉框各自持有列表：
 * 「设置 → 连接与密钥」里点一次「测试连接」，模型表就该在**所有**用到它的地方
 * 同时生效（设置页的下拉、「模型与参数」面板的下拉、抽屉快捷卡的第二行）。
 * 三处各拿一份副本的话，用户会看到"设置里能选 R1、面板里只有 V3"。
 *
 * 单例可变状态在这里是合适的：它不是 UI 状态，是一份从远端取回的**能力清单**，
 * 和配置本身一样属于"进程级共享事实"。写入只发生在 [install]，读走 [all]，
 * 用 `@Volatile` 保证读线程能看到最新一次写入。
 */
object QyraModels {

    /**
     * 内置兜底表。
     *
     * 只在两种情况用：还没拉过（新装 / 没填密钥）、以及拉取失败时的回退。
     * **不是**白名单 —— 拉回来的 id 一律照收，用户接自建网关跑 llama 也认。
     */
    val builtin: List<QyraModelOption> = listOf(
        QyraModelOption("deepseek-chat", "DeepSeek-V3"),
        QyraModelOption("deepseek-reasoner", "DeepSeek-R1（推理）"),
    )

    @Volatile
    private var current: List<QyraModelOption> = builtin

    /** 当前生效的表。永远非空（最差也是 [builtin]）。 */
    fun all(): List<QyraModelOption> = current

    /** 是否已从远端拉到过真实列表（决定界面上要不要提示"先测一次连接"）。 */
    fun isRemote(): Boolean = current !== builtin

    /**
     * 装一份新表。空表视为"没拉到"，直接回退到内置两项 ——
     * 让下拉框变空比让它显示两个已知值更糟：用户会以为模型全没了。
     */
    fun install(models: List<QyraModelOption>) {
        current = if (models.isEmpty()) builtin else models
    }

    /** id → 显示名。拉回来的 id 若没有友好名，就原样显示 id（诚实好过编一个名字）。 */
    fun label(id: String): String =
        all().firstOrNull { it.id == id }?.label ?: friendlyName(id) ?: id

    /**
     * 把存下来的 id 校正到当前表里。
     *
     * 认不出的一律回落到第一个 —— 请求里发一个不存在的模型名会直接 400，
     * 而用户看到的只是一句"请求失败"，很难联想到是模型名过期了。
     */
    fun normalize(id: String?): String {
        val trimmed = id?.trim().orEmpty()
        if (trimmed.isEmpty()) return all().first().id
        return all().firstOrNull { it.id == trimmed }?.id ?: all().first().id
    }

    /** 少数常见 id 给个顺眼的名字；其余不猜。 */
    private fun friendlyName(id: String): String? = when (id) {
        "deepseek-chat" -> "DeepSeek-V3"
        "deepseek-reasoner" -> "DeepSeek-R1（推理）"
        else -> null
    }
}

/**
 * 一次"测试连接"的结果。
 *
 * 成功时**顺带带回模型列表**，因为连通性就是靠 `GET /models` 验的 ——
 * 同一个请求既证明密钥可用，又拿到了模型清单，没必要让用户点两次。
 */
sealed interface QyraModelProbe {
    data class Ok(
        val models: List<QyraModelOption>,
        val elapsedMs: Long,
    ) : QyraModelProbe

    data class Fail(val message: String) : QyraModelProbe
}

/**
 * 模型列表拉取（OpenAI 兼容的 `GET {base}/models`）。
 *
 * 为什么用 [HttpURLConnection] 而不是引 OkHttp：
 * 整个工程的联网只在这一处 + Dart 侧的流式请求，多一个网络库就多一份随
 * compileSdk / 引擎升级要跟着动的依赖；这个请求是一次性、小响应、无重定向需求。
 *
 * 为什么解析用正则而不是 `org.json`：`org.json` 在 JVM 单元测试里是空壳
 * （android.jar 的 stub，调用直接抛 `not mocked`），而"从一堆 id 里挑出字符串"
 * 这件事用两条正则就能覆盖 OpenAI / Ollama / 纯数组三种真实格式，且可以脱离
 * Android 跑单测。这里只取 `id` / `name` 两个字段，不解析嵌套结构，正则够用。
 */
object QyraModelCatalog {

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 15_000

    /** 响应体上限：正常只有几 KB，8 MB 只是防止对端塞一个大文件把内存吃光。 */
    private const val MAX_BODY_BYTES = 8 * 1024 * 1024

    /**
     * 拼 `{base}/models`。
     *
     * 三种写法都要能用：`https://api.deepseek.com`、`.../v1`、以及用户直接粘了
     * 一条完整的 `.../models`。**不自动补 `/v1`** —— 自建网关常常就是没有 `/v1`，
     * 擅自补一段只会 404。
     */
    fun modelsUrl(baseUrl: String): String {
        var base = baseUrl.trim()
        if (base.isEmpty()) base = QyraConfig().baseUrl
        while (base.endsWith("/")) base = base.substring(0, base.length - 1)
        if (base.endsWith("/models")) return base
        return "$base/models"
    }

    /**
     * 从响应体里抽模型 id。纯函数，无 Android 依赖，可单测。
     *
     * 覆盖三种真实格式：
     * · OpenAI 系 `{"object":"list","data":[{"id":"deepseek-chat",…}]}`
     * · Ollama   `{"models":[{"name":"llama3:8b",…}]}`
     * · 纯数组   `["a","b"]`
     *
     * 顺序保持响应里的顺序（`LinkedHashSet` 去重），不排序：厂商把主推模型放前面
     * 是有意的，按字母排会把 `deepseek-chat` 排到 `deepseek-reasoner` 后面。
     */
    fun parse(raw: String): List<String> {
        val ids = LinkedHashSet<String>()
        for (match in ID_PATTERN.findAll(raw)) {
            val id = match.groupValues[1].trim()
            if (id.isNotEmpty()) ids.add(id)
        }
        if (ids.isEmpty()) {
            for (match in NAME_PATTERN.findAll(raw)) {
                val id = match.groupValues[1].trim()
                if (id.isNotEmpty()) ids.add(id)
            }
        }
        // 第三种：顶层就是字符串数组（`["a","b"]`，部分自建网关/代理这么返回）。
        //
        // 只在**前两条都空了、且响应里没有 id/name 键**时才走这一条：
        // 否则 `{"object":"list"}` 这种键值会被当成模型名，界面上会冒出 "list" 这种条目。
        if (ids.isEmpty()) {
            val body = raw.trim()
            if (body.startsWith("[") && !body.contains("\"id\"") && !body.contains("\"name\"")) {
                for (match in STRING_PATTERN.findAll(body)) {
                    val id = match.groupValues[1].trim()
                    if (id.isNotEmpty()) ids.add(id)
                }
            }
        }
        return ids.toList()
    }

    /** id 列表 → 下拉项。空列表原样返回，让调用方决定回退。 */
    fun toOptions(ids: List<String>): List<QyraModelOption> =
        ids.map { QyraModelOption(id = it, label = QyraModels.label(it)) }

    /**
     * 同步拉一次。**不要在主线程序上调用** —— 用 [probeAsync]。
     *
     * 失败一律收敛成一句中文，不带堆栈、不带英文异常名：这行字会直接显示在设置页上。
     */
    fun probe(baseUrl: String, apiKey: String): QyraModelProbe {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return QyraModelProbe.Fail("还没有填 API Key")
        }
        val url = modelsUrl(baseUrl)
        val started = System.currentTimeMillis()
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Authorization", "Bearer $key")
                setRequestProperty("Accept", "application/json")
            }
            val code = connection.responseCode
            val body = readBody(connection, code)
            if (code !in 200..299) {
                QyraModelProbe.Fail(httpMessage(code, body))
            } else {
                val ids = parse(body)
                if (ids.isEmpty()) {
                    // 200 但一个模型都没解析出来：多半不是 OpenAI 兼容端点
                    // （比如把 chat 网页地址填进了 Base URL）。
                    QyraModelProbe.Fail("连上了，但响应里没有模型列表（$url 不是 OpenAI 兼容端点？）")
                } else {
                    QyraModelProbe.Ok(
                        models = toOptions(ids),
                        elapsedMs = System.currentTimeMillis() - started,
                    )
                }
            }
        } catch (error: SocketTimeoutException) {
            QyraModelProbe.Fail("请求超时（${CONNECT_TIMEOUT_MS / 1000} 秒），检查网络或 Base URL")
        } catch (error: UnknownHostException) {
            QyraModelProbe.Fail("域名解析失败，检查 Base URL 的写法")
        } catch (error: Exception) {
            QyraModelProbe.Fail("连不上：${error.message ?: error::class.java.simpleName}")
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    /**
     * 后台跑一次，结果回到主线程。
     *
     * 用裸 [Thread] 而不是协程：这个类在 `ui.config` 包里被一个 composable 直接调用，
     * 引入 `CoroutineScope` 就要处理生命周期取消；一次 15 秒封顶的短请求，
     * 守护线程 + 主线程 Handler 是最小实现。回调只写 Compose 状态，不碰 View。
     */
    fun probeAsync(
        baseUrl: String,
        apiKey: String,
        onResult: (QyraModelProbe) -> Unit,
    ) {
        val main = Handler(Looper.getMainLooper())
        Thread {
            val result = probe(baseUrl, apiKey)
            main.post { onResult(result) }
        }.apply {
            name = "qyra-model-probe"
            isDaemon = true
        }.start()
    }

    private fun readBody(connection: HttpURLConnection, code: Int): String {
        val stream = runCatching {
            if (code in 200..299) connection.inputStream else connection.errorStream
        }.getOrNull() ?: return ""
        return runCatching {
            stream.use { input ->
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_BODY_BYTES) break
                    buffer.write(chunk, 0, read)
                }
                buffer.toString("UTF-8")
            }
        }.getOrDefault("")
    }

    /** 状态码 → 用户能照着做的一句话。 */
    private fun httpMessage(code: Int, body: String): String {
        val head = when (code) {
            400 -> "请求被拒（400），检查 Base URL 是否指向 OpenAI 兼容端点"
            401 -> "密钥无效或已过期（401），重新粘一次"
            402 -> "账户余额不足（402），充值后再试"
            403 -> "这个密钥没有权限（403）"
            404 -> "找不到 /models 端点（404），Base URL 可能多了或少了路径"
            429 -> "请求太频繁（429），等几秒再试"
            in 500..599 -> "服务端错误（$code），稍后重试"
            else -> "请求失败（$code）"
        }
        val hint = serverHint(body)
        return if (hint.isEmpty()) head else "$head：$hint"
    }

    /** 从错误体里抠 `error.message` 补在后面；不是 JSON 就什么都不加。 */
    private fun serverHint(body: String): String {
        val match = MESSAGE_PATTERN.find(body) ?: return ""
        val message = match.groupValues[1].trim()
        if (message.isEmpty()) return ""
        return if (message.length <= 80) message else message.take(80) + "…"
    }

    // `"id"\s*:\s*"…"` —— 只认字符串形式的 id，`"id":0` 这类不看。
    private val ID_PATTERN = Regex("\"id\"\\s*:\\s*\"([^\"]*)\"")
    private val NAME_PATTERN = Regex("\"name\"\\s*:\\s*\"([^\"]*)\"")
    private val STRING_PATTERN = Regex("\"([^\"]*)\"")
    private val MESSAGE_PATTERN = Regex("\"message\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
}
