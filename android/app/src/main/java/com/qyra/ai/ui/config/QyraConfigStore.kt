package com.qyra.ai.ui.config

import android.content.Context
import com.qyra.ai.ui.QyraMode

/**
 * 可选的模型名。
 *
 * **全部是占位项**：本版没有任何真实 API 调用，模型名只用于让面板具备完整的
 * 形态与持久化链路。接入真实接口时这张表要换成「后端实际提供的模型 id + 显示名」，
 * 不要在这里硬编造能力（上下文长度、价格等）。
 */
val QyraModelOptions = listOf(
    "DeepSeek-V3",
    "DeepSeek-R1",
    "GPT-4o",
    "Claude Sonnet",
)

/**
 * 「模型与参数」面板的全部可持久化字段。
 *
 * 做成不可变 data class 而不是一堆散落的状态：保存时一次性 `copy` 出快照，
 * 面板里改到一半的值不会污染已保存的配置（取消/关闭即丢弃）。
 */
data class QyraConfig(
    val mode: QyraMode = QyraMode.DeepSeek,
    val model: String = QyraModelOptions.first(),
    /** 0.0 精确 ↔ 2.0 创造。 */
    val temperature: Float = 0.7f,
    /** 0.0 ↔ 1.0，核采样。 */
    val topP: Float = 0.95f,
    val maxTokens: Int = 4096,
    val contextLength: Int = 65536,
    val apiKey: String = "",
    val baseUrl: String = "https://api.deepseek.com",
)

/**
 * 配置读写。
 *
 * 只用 SharedPreferences：这些值要同步读（首帧就要拿到上次的模式，晚一帧会闪一下
 * 默认配色），DataStore 是异步的、要挂协程，对这个体量不划算。
 *
 * **未加密**：API Key 明文存在应用私有目录的 XML 里（`MODE_PRIVATE`）。root 设备、
 * 备份、`adb backup` 都能取到。面板里必须如实写明这一点，不要因为界面上有个
 * 闪电动效就暗示"已加密"。
 */
class QyraConfigStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): QyraConfig {
        val defaults = QyraConfig()
        return QyraConfig(
            mode = QyraMode.fromId(prefs.getString(KEY_MODE, null)),
            model = prefs.getString(KEY_MODEL, null)?.takeIf { it.isNotBlank() } ?: defaults.model,
            // 越界值一律夹回合法区间：改过 sp 文件、旧版本遗留、手滑都可能造成脏数据。
            temperature = prefs.getFloat(KEY_TEMPERATURE, defaults.temperature).coerceIn(0f, 2f),
            topP = prefs.getFloat(KEY_TOP_P, defaults.topP).coerceIn(0f, 1f),
            maxTokens = prefs.getInt(KEY_MAX_TOKENS, defaults.maxTokens).coerceIn(1, 1_000_000),
            contextLength = prefs.getInt(KEY_CONTEXT_LENGTH, defaults.contextLength)
                .coerceIn(1, 10_000_000),
            apiKey = prefs.getString(KEY_API_KEY, null) ?: defaults.apiKey,
            baseUrl = prefs.getString(KEY_BASE_URL, null)?.takeIf { it.isNotBlank() } ?: defaults.baseUrl,
        )
    }

    fun save(config: QyraConfig) {
        prefs.edit()
            .putString(KEY_MODE, config.mode.id)
            .putString(KEY_MODEL, config.model)
            .putFloat(KEY_TEMPERATURE, config.temperature)
            .putFloat(KEY_TOP_P, config.topP)
            .putInt(KEY_MAX_TOKENS, config.maxTokens)
            .putInt(KEY_CONTEXT_LENGTH, config.contextLength)
            .putString(KEY_API_KEY, config.apiKey)
            .putString(KEY_BASE_URL, config.baseUrl)
            .apply()
    }

    /**
     * 只写 `mode` 这一个键。
     *
     * 模式是**单选、即时生效**的动作（点一下整页配色就变了），不该等用户再按「保存」；
     * 否则"改了模式 → 关面板 → 重启"会莫名其妙回到旧模式，而界面上从没暗示过
     * 这一步还需要额外保存。
     */
    fun saveMode(mode: QyraMode) {
        prefs.edit().putString(KEY_MODE, mode.id).apply()
    }

    private companion object {
        const val PREFS = "qyra_config"

        // 键名保持 snake_case：与后续 Dart / 原生侧交换的 JSON 字段同名，
        // 免得将来多一层映射最容易出错的地方。
        const val KEY_MODE = "mode"
        const val KEY_MODEL = "model"
        const val KEY_TEMPERATURE = "temperature"
        const val KEY_TOP_P = "top_p"
        const val KEY_MAX_TOKENS = "max_tokens"
        const val KEY_CONTEXT_LENGTH = "context_length"
        const val KEY_API_KEY = "api_key"
        const val KEY_BASE_URL = "base_url"
    }
}
