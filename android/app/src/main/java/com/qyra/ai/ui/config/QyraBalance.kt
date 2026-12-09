package com.qyra.ai.ui.config

import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 账户余额：服务商侧的真实余额（`GET {base}/user/balance`，Bearer 鉴权）。
 *
 * 为什么值得单独做一块：
 * 这个 App 的对话走的是用户自己的 API Key，**余额不足时接口回 402**，而界面上
 * 只会显示一句「余额不足」——用户没法在 App 里知道还剩多少、充值有没有到账。
 * 余额是唯一一个"用户自己看不见、却直接决定能不能说话"的数字。
 *
 * 口径必须写清楚（口径混掉比不显示更糟）：
 * · 这里查的是**账户级余额**，不是本机消耗；
 * · 本机「今日已用」是另一套估算（token × 单价），本轮没有做，也不假装有；
 * · 峰谷时段只影响**计费**，不影响这里的数字。
 *
 * 解析为什么用正则而不是 `org.json`：与 [QyraModelCatalog] 同一理由 ——
 * `org.json` 在 JVM 单元测试里是 android.jar 的空壳（调用直接抛 `not mocked`），
 * 而这块逻辑最需要单测（字段缺失、纯数字不带引号、`is_available:false` 这几种
 * 真实返回都要覆盖）。只取五个扁平字段，正则够用且能脱离 Android 跑。
 */
data class QyraBalanceAmount(
    /** 币种，缺省按 CNY（官方端点只返回 CNY；第三方端点可能给别的）。 */
    val currency: String,
    /** 总余额。**null 表示返回体里没有这个字段**，与"0 元"不是一回事。 */
    val total: Double?,
    val granted: Double?,
    val toppedUp: Double?,
    /** 账户是否可用。`is_available:false` 时金额通常为空数组。 */
    val available: Boolean,
)

/** 一次余额查询的状态。四态与界面上一一对应，不留"加载中但显示旧值"的暧昧态。 */
sealed interface QyraBalanceState {
    /** 还没查过（冷启动 / 从没点过）。 */
    data object Idle : QyraBalanceState

    /** 查询中。 */
    data object Loading : QyraBalanceState

    data class Ok(
        val amount: QyraBalanceAmount,
        val elapsedMs: Long,
        /** 查询完成时间（毫秒），界面上显示「HH:mm 更新」。 */
        val at: Long,
    ) : QyraBalanceState

    data class Fail(val message: String) : QyraBalanceState
}

/**
 * 余额接口的纯逻辑 + 一次请求。
 *
 * 联网部分与 [QyraModelCatalog.probe] 保持同一套写法（`HttpURLConnection`、
 * 双 15s 超时、错误收敛成一句中文），不引第二个网络库。
 */
object QyraBalanceApi {

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 15_000

    /** 响应体上限：正常几百字节，留 1 MB 只是防止对端塞大文件。 */
    private const val MAX_BODY_BYTES = 1024 * 1024

    /**
     * 拼 `{base}/user/balance`。
     *
     * 与沐云杪 `BalanceRepository.buildBalanceUrl` 同一语义：**剥掉末尾 `/v1`**。
     * 官方余额端点在域名根下（`https://api.deepseek.com/user/balance`），
     * 而用户填的 Base URL 常常是 `.../v1`（聊天端点在那儿）—— 不剥就会 404，
     * 而且 404 的提示看起来像"没有这个功能"，很难联想到是路径多了一段。
     */
    fun balanceUrl(baseUrl: String): String {
        var base = baseUrl.trim()
        if (base.isEmpty()) base = QyraConfig().baseUrl
        while (base.endsWith("/")) base = base.substring(0, base.length - 1)
        if (base.endsWith("/user/balance")) return base
        if (base.endsWith("/v1")) base = base.substring(0, base.length - "/v1".length)
        return "$base/user/balance"
    }

    /**
     * 从响应体里解析余额。纯函数，无 Android 依赖，可单测。
     *
     * 返回 null 表示"这根本不是余额响应"（HTML 错误页、`{"error":…}`、
     * 或者把聊天端点填进了 Base URL），由调用方给一句"端点不对"的提示 ——
     * 而不是显示一个 0 元让用户以为钱没了。
     */
    fun parse(raw: String): QyraBalanceAmount? {
        val marked = raw.contains("balance_infos") ||
            raw.contains("total_balance") ||
            raw.contains("is_available")
        if (!marked) return null
        return QyraBalanceAmount(
            currency = CURRENCY.find(raw)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
                ?: "CNY",
            total = number(TOTAL_PATTERN, raw),
            granted = number(GRANTED_PATTERN, raw),
            toppedUp = number(TOPPED_UP_PATTERN, raw),
            // 字段缺失按"可用"处理：老接口 / 第三方兼容端点常常没有这一项，
            // 因为缺一个布尔值就把账户判成不可用，会吓到人。
            available = AVAILABLE_PATTERN.find(raw)?.groupValues?.get(1)
                ?.equals("true", ignoreCase = true) ?: true,
        )
    }

    /**
     * 金额 → 界面文字。null 显示破折号（"没这个字段"不能被写成 ¥0.00）。
     *
     * 两位小数固定：余额是"越看越敏感"的数字，`¥110` 与 `¥110.00` 给人的确定感不同，
     * 而位数跳动（110.5 → 110.55）会让整行宽度抖动。
     */
    fun money(value: Double?, currency: String = "CNY"): String {
        if (value == null) return "—"
        val amount = String.format(Locale.US, "%.2f", value)
        return when (currency.trim().uppercase(Locale.US)) {
            "", "CNY", "RMB" -> "¥$amount"
            "USD" -> "\$$amount"
            "EUR" -> "€$amount"
            "JPY" -> "JP¥$amount"
            else -> "${currency.trim().uppercase(Locale.US)} $amount"
        }
    }

    /**
     * 抽屉里那一行（单行，禁止换行）。
     *
     * 刻意**不把失败原因放这里**：抽屉宽 300dp，`密钥无效或已过期（401），去
     * 「设置 → 连接与密钥」重新粘一次` 这类句子会撑成三行，把会话列表挤掉。
     * 抽屉只说"查没查到"，原因在设置页的余额卡里完整写。
     */
    fun describe(state: QyraBalanceState): String = when (state) {
        QyraBalanceState.Idle -> "余额 · 点一下查询"
        QyraBalanceState.Loading -> "余额 · 查询中…"
        is QyraBalanceState.Ok -> if (state.amount.available) {
            "余额 " + money(state.amount.total, state.amount.currency)
        } else {
            "余额 " + money(state.amount.total, state.amount.currency) + " · 账户不可用"
        }
        is QyraBalanceState.Fail -> "余额 · 没查到（点一下重试）"
    }

    /** 设置页余额卡的第二行：构成 + 更新时间；失败时是完整原因。 */
    fun detail(state: QyraBalanceState): String = when (state) {
        QyraBalanceState.Idle -> "查的是服务商账户余额，只支持 DeepSeek 官方端点"
        QyraBalanceState.Loading -> "正在向服务商查询…"
        is QyraBalanceState.Ok -> {
            val a = state.amount
            buildString {
                append("充值 ").append(money(a.toppedUp, a.currency))
                append(" · 赠送 ").append(money(a.granted, a.currency))
                append(" · ").append(clock(state.at)).append(" 更新")
            }
        }
        is QyraBalanceState.Fail -> state.message
    }

    /** 时间 → `HH:mm`。只用于"什么时候查的"，不带日期（当次会话内看的东西）。 */
    fun clock(at: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at))

    /**
     * 同步查一次。**不要在主线程序上调用** —— 用 [fetchAsync]。
     *
     * 失败一律收敛成一句中文、不带堆栈：这行字会直接贴在设置页上。
     */
    fun fetch(baseUrl: String, apiKey: String): QyraBalanceState {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return QyraBalanceState.Fail("还没有填 API Key")
        }
        val url = balanceUrl(baseUrl)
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
                QyraBalanceState.Fail(httpMessage(code, url))
            } else {
                val amount = parse(body)
                if (amount == null) {
                    QyraBalanceState.Fail("这个端点返回的不是余额数据（$url）")
                } else {
                    QyraBalanceState.Ok(
                        amount = amount,
                        elapsedMs = System.currentTimeMillis() - started,
                        at = System.currentTimeMillis(),
                    )
                }
            }
        } catch (error: SocketTimeoutException) {
            QyraBalanceState.Fail("请求超时（${CONNECT_TIMEOUT_MS / 1000} 秒），检查网络或 Base URL")
        } catch (error: UnknownHostException) {
            QyraBalanceState.Fail("域名解析失败，检查 Base URL 的写法")
        } catch (error: Exception) {
            QyraBalanceState.Fail("连不上：${error.message ?: error::class.java.simpleName}")
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    /**
     * 后台查一次，结果回到主线程。守护线程 + 主线程 Handler，理由同
     * [QyraModelCatalog.probeAsync]：一次封顶 15 秒的短请求，不值得为它引协程作用域。
     */
    fun fetchAsync(
        baseUrl: String,
        apiKey: String,
        onResult: (QyraBalanceState) -> Unit,
    ) {
        val main = Handler(Looper.getMainLooper())
        Thread {
            val result = fetch(baseUrl, apiKey)
            main.post { onResult(result) }
        }.apply {
            name = "qyra-balance"
            isDaemon = true
        }.start()
    }

    private fun number(pattern: Regex, raw: String): Double? =
        pattern.find(raw)?.groupValues?.get(1)?.toDoubleOrNull()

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

    /**
     * 状态码 → 用户能照着做的一句话。
     *
     * 404 单独写细：第三方兼容端点（硅基流动 / 阿里百炼 / 自建网关）**通常没有**
     * `/user/balance` 这个接口，这时候说"余额查询失败了"会让人以为是自己填错了密钥。
     */
    private fun httpMessage(code: Int, url: String): String = when (code) {
        400 -> "请求被拒（400），检查 Base URL 的写法"
        401 -> "密钥无效或已过期（401），去「连接与密钥」重新粘一次"
        402 -> "账户余额不足（402），充值后再查"
        403 -> "这个密钥没有权限（403）"
        404 -> "这个端点没有余额接口（404）· 只支持 DeepSeek 官方端点（$url）"
        429 -> "请求太频繁（429），等几秒再试"
        in 500..599 -> "服务端错误（$code），稍后重试"
        else -> "请求失败（$code）"
    }

    // 金额可能是字符串（官方是 `"110.00"`）也可能是数字（部分代理直接给 110.00）：
    // 引号写成可选的，两种都吃。负数是可能的（欠费），不排除。
    private val TOTAL_PATTERN = Regex("\"total_balance\"\\s*:\\s*\"?(-?[0-9]+(?:\\.[0-9]+)?)")
    private val GRANTED_PATTERN = Regex("\"granted_balance\"\\s*:\\s*\"?(-?[0-9]+(?:\\.[0-9]+)?)")
    private val TOPPED_UP_PATTERN = Regex("\"topped_up_balance\"\\s*:\\s*\"?(-?[0-9]+(?:\\.[0-9]+)?)")
    private val CURRENCY = Regex("\"currency\"\\s*:\\s*\"([^\"]*)\"")
    private val AVAILABLE_PATTERN = Regex("\"is_available\"\\s*:\\s*(true|false)")
}
