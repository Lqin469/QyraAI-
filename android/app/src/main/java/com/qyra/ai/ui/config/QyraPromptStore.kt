package com.qyra.ai.ui.config

import android.content.Context

/**
 * 一条提示词片段（2.9.1）。
 *
 * 与「技能」的区别不是玩法而是**用途**：
 * · 技能是"一整套活儿"（审查、定位、写命令），带开关、有内置示例、可整段复用；
 * · 提示词是"一句话的常用件"（"先给结论"、"标注不确定"、"用中文回答"），
 *   没有内置、没有开关，纯自己攒，攒多了就是一叠便利贴。
 *
 * 两者都只做一件事：**把正文插进输入框**，不做隐式拼接。理由同 [QyraSkill]——
 * 用户看不见的 system 消息，出了问题永远查不出来。
 */
data class QyraPrompt(
    val id: String,
    val name: String,
    val body: String,
)

/**
 * 提示词表编码。
 *
 * 与 [QyraSkillCodec] 同一套思路（记录分隔 `\u001E` / 字段分隔 `\u001F` + 反斜杠转义），
 * 不复用同一份代码是因为字段数不同：这里只有 id / name / body 三段，
 * 将来加字段（作用域、排序）也不会和技能的格式纠缠在一起。
 */
object QyraPromptCodec {

    private const val RECORD = '\u001E'
    private const val FIELD = '\u001F'

    fun encode(items: List<QyraPrompt>): String = items.joinToString(RECORD.toString()) { prompt ->
        listOf(
            escape(prompt.id),
            escape(prompt.name),
            escape(prompt.body),
        ).joinToString(FIELD.toString())
    }

    /** 宽容解析：一条坏记录只丢它自己。空正文视为无效（插进去也是空的）。 */
    fun decode(raw: String?): List<QyraPrompt> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.split(RECORD).mapNotNull { record ->
            val parts = record.split(FIELD)
            if (parts.size < 3) return@mapNotNull null
            val id = unescape(parts[0])
            val name = unescape(parts[1])
            val body = unescape(parts[2])
            if (id.isEmpty() || name.isEmpty() || body.isEmpty()) return@mapNotNull null
            QyraPrompt(id = id, name = name, body = body)
        }
    }

    private fun escape(text: String): String = text
        .replace("\\", "\\\\")
        .replace(RECORD.toString(), "\\r")
        .replace(FIELD.toString(), "\\f")

    private fun unescape(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    '\\' -> { out.append('\\'); i += 2 }
                    'r' -> { out.append(RECORD); i += 2 }
                    'f' -> { out.append(FIELD); i += 2 }
                    else -> { out.append(c); i++ }
                }
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}

/** 提示词库读写。存 SharedPreferences：几十条纯文本的量级，与技能同一套机制。 */
class QyraPromptStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): List<QyraPrompt> =
        QyraPromptCodec.decode(prefs.getString(KEY_PROMPTS, null))

    fun save(items: List<QyraPrompt>) {
        prefs.edit().putString(KEY_PROMPTS, QyraPromptCodec.encode(items)).apply()
    }

    private companion object {
        const val PREFS = "qyra_prompts"
        const val KEY_PROMPTS = "prompts"
    }
}
