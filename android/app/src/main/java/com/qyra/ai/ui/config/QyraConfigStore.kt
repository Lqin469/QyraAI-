package com.qyra.ai.ui.config

import android.content.Context
import com.qyra.ai.ui.QyraMode

/**
 * 可选的模型。
 *
 * 2.5 起这不再是占位项：`id` 就是发给接口的真实模型名，`label` 才是给人看的名字。
 * 两者必须分开 —— 面板上写「DeepSeek-V3」，请求里必须发 `deepseek-chat`，
 * 拿显示名去请求会直接 400。
 *
 * 2.8 起这张表**不再写死**：设置页点一次「测试连接」，就用 `GET {base}/models`
 * 拉回真实列表覆盖它（见 [QyraModels]）。内置两项只是"还没拉过 / 拉失败"的兜底。
 */
data class QyraModelOption(val id: String, val label: String)

/**
 * 当前生效的模型表。**读的是 [QyraModels.all]**，不是一个固定的 val ——
 * 拉取成功后所有下拉框会自动看到新列表，不需要谁去手动刷新。
 */
val QyraModelOptions: List<QyraModelOption> get() = QyraModels.all()

/**
 * 2.4 存的是显示名（"DeepSeek-V3"），2.5 存 id。
 *
 * 老用户的 sp 里留着旧值，不做映射的话下拉框会是空的、请求里也会发一个不存在的模型名。
 * 认不出的值统一回落到默认模型，不保留脏数据。
 */
fun migrateModelId(stored: String): String {
    val byId = QyraModelOptions.firstOrNull { it.id == stored }
    if (byId != null) return byId.id
    val byLabel = QyraModelOptions.firstOrNull { it.label == stored || it.label.startsWith(stored) }
    if (byLabel != null) return byLabel.id
    // 2.8：拉回来的真实列表里可能就有用户上次选的模型，先按 id 认一遍再回落。
    return QyraModels.normalize(stored)
}

/** 模型 id → 显示名；认不出就原样显示（用户可能手填了别的 id）。 */
fun modelLabel(id: String): String = QyraModels.label(id)

/**
 * 「模型与参数」面板的全部可持久化字段。
 *
 * 做成不可变 data class 而不是一堆散落的状态：保存时一次性 `copy` 出快照，
 * 面板里改到一半的值不会污染已保存的配置（取消/关闭即丢弃）。
 */
data class QyraConfig(
    val mode: QyraMode = QyraMode.AiQyll,
    val model: String = QyraModelOptions.first().id,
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
        // **先装模型表再解析 config**：`migrateModelId` 要拿当前表去校验存下来的
        // 模型 id，顺序反了就会把一个明明有效的 id（拉回来过的）判成脏数据。
        QyraModels.install(loadModels())
        return QyraConfig(
            mode = QyraMode.fromId(prefs.getString(KEY_MODE, null)),
            model = migrateModelId(
                prefs.getString(KEY_MODEL, null)?.takeIf { it.isNotBlank() } ?: defaults.model,
            ),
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

    /**
     * 外观偏好：0 跟随系统 / 1 强制深 / 2 强制浅。
     *
     * 与模型配置分开存：外观是"看一眼就会改"的显示项，和密钥放在一起只是历史巧合；
     * 单独一对读写方法也让 MainActivity 不必为了记住深浅色去碰 QyraConfig。
     */
    fun loadThemeMode(): Int = prefs.getInt(KEY_THEME_MODE, 1).coerceIn(0, 2)

    fun saveThemeMode(mode: Int) {
        prefs.edit().putInt(KEY_THEME_MODE, mode.coerceIn(0, 2)).apply()
    }

    /**
     * 已拉取的模型 id 列表。空 = 从没拉过（新装 / 没填密钥 / 拉取一直失败）。
     *
     * 只存 id 不存 label：label 是**由 id 推出来的**（[QyraModels.label]），
     * 存两份迟早不一致 —— 改一次友好名就要重写一遍历史数据。
     */
    fun loadModels(): List<QyraModelOption> {
        val raw = prefs.getString(KEY_MODELS, null)?.takeIf { it.isNotBlank() } ?: return emptyList()
        // 逗号分隔而不是 JSON：id 里不会有逗号（厂商的命名习惯决定），
        // 省掉一次 encode/decode，也就少一处能把列表读成空的失败点。
        val ids = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (ids.isEmpty()) return emptyList()
        return ids.map { QyraModelOption(id = it, label = QyraModels.label(it)) }
    }

    /** 拉取成功后落盘。空列表视为"清空"，不写脏数据。 */
    fun saveModels(models: List<QyraModelOption>) {
        val ids = models.map { it.id }.filter { it.isNotBlank() }
        prefs.edit().putString(KEY_MODELS, ids.joinToString(",")).apply()
        QyraModels.install(models)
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
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_MODELS = "models"
    }
}
