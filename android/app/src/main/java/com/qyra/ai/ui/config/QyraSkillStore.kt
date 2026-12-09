package com.qyra.ai.ui.config

/**
 * 一个技能包（2.8）。
 *
 * 它到底是什么：**一段可复用的提示词模板**，名字 + 一句话说明 + 正文。
 * 不是 dsh-Go 那种 npm 插件 —— 那种插件跑在主机 Node 引擎里、由 App 渲染 JSON 视图，
 * 手机上既没有 Node 也没有那个渲染器。这里做的是"不依赖任何运行时也能真用"的那一半：
 * 装进来、开/关、一键把正文塞进输入框。
 *
 * 为什么用模板而不是"自动拼 system prompt"：用户点完能看到、能改、能删掉两句再发，
 * 而偷偷加进请求体的 system 消息是不可见的 —— 出了问题永远查不出来。
 */
data class QyraSkill(
    val id: String,
    val name: String,
    val summary: String,
    val prompt: String,
    /** 内置技能不可删除，只能停用。 */
    val builtin: Boolean = false,
    /** 停用后不出现在"可插入"的列表里，但仍然占位可恢复。 */
    val enabled: Boolean = true,
)

/**
 * 技能表编码。
 *
 * 用 `\u001E`（记录分隔）/ `\u001F`（字段分隔）而不是 JSON：
 * 提示词正文是多行中文，JSON 要转义换行与引号，而转义手写出错的表现是
 * "技能里的某一段消失"——最难发现的那种 bug。分隔符只要求正文里不出现这两个
 * 不可打印字符，编码时再把反斜杠转义掉就万无一失，而且这个格式**可单测**。
 */
object QyraSkillCodec {

    private const val RECORD = '\u001E'
    private const val FIELD = '\u001F'

    fun encode(items: List<QyraSkill>): String = items.joinToString(RECORD.toString()) { skill ->
        listOf(
            escape(skill.id),
            escape(skill.name),
            escape(skill.summary),
            escape(skill.prompt),
            if (skill.builtin) "1" else "0",
            if (skill.enabled) "1" else "0",
        ).joinToString(FIELD.toString())
    }

    /** 宽容解析：任何一条坏记录只丢它自己，不连累整张表。 */
    fun decode(raw: String?): List<QyraSkill> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.split(RECORD).mapNotNull { record ->
            val parts = record.split(FIELD)
            if (parts.size < 4) return@mapNotNull null
            val id = unescape(parts[0])
            val name = unescape(parts[1])
            val prompt = unescape(parts[3])
            if (id.isEmpty() || name.isEmpty() || prompt.isEmpty()) return@mapNotNull null
            QyraSkill(
                id = id,
                name = name,
                summary = unescape(parts[2]),
                prompt = prompt,
                builtin = parts.getOrNull(4) == "1",
                // 缺第 6 段的老数据默认启用：宁可多出一个能用的技能，也不要它悄悄消失。
                enabled = parts.getOrNull(5) != "0",
            )
        }
    }

    // 只转义反斜杠与两个分隔符：其余字符（含换行、引号、emoji）原样保留。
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

/**
 * 技能库读写。
 *
 * 存 SharedPreferences：与配置同一套机制，量级（几条到几十条文本）也合适。
 * **内置技能不落盘**，只落"用户改过的那几项状态"（启停）与自定义技能 ——
 * 把内置提示词也存一份的话，下次改文案就永远改不动已装用户的旧副本。
 */
class QyraSkillStore(context: android.content.Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("qyra_skills", android.content.Context.MODE_PRIVATE)

    /** 完整列表 = 内置（叠加启停状态）+ 自定义。 */
    fun load(): List<QyraSkill> {
        val saved = QyraSkillCodec.decode(prefs.getString(KEY_SKILLS, null))
        val savedById = saved.associateBy { it.id }
        val merged = ArrayList<QyraSkill>(builtin.size + saved.size)
        for (skill in builtin) {
            // 内置项只认"用户是否停用"，其余字段一律用当前代码里的版本。
            merged.add(skill.copy(enabled = savedById[skill.id]?.enabled ?: true))
        }
        merged.addAll(saved.filterNot { it.builtin || builtin.any { b -> b.id == it.id } })
        return merged
    }

    fun save(items: List<QyraSkill>) {
        // 内置项只存 id + enabled，正文永远从代码读（见 load 的注释）。
        val toPersist = items.map { skill ->
            if (skill.builtin) {
                QyraSkill(
                    id = skill.id,
                    name = skill.name,
                    summary = skill.summary,
                    prompt = skill.prompt,
                    builtin = true,
                    enabled = skill.enabled,
                )
            } else {
                skill
            }
        }
        prefs.edit().putString(KEY_SKILLS, QyraSkillCodec.encode(toPersist)).apply()
    }

    companion object {
        private const val KEY_SKILLS = "skills"

        /**
         * 内置技能。
         *
         * 三条都选"用户每天真的会做、而模型不提醒就容易漏"的事：
         * 审查代码、定位报错、写终端命令。提示词写得具体（要求先给结论、要求标出
         * 不确定的地方），因为模板的价值全在"它比你自己随口一问更严谨"。
         */
        val builtin: List<QyraSkill> = listOf(
            QyraSkill(
                id = "builtin-review",
                name = "代码审查",
                summary = "按严重程度列出问题，先说结论",
                prompt = "请审查下面这段代码，按严重程度从高到低列出问题。"
                    + "每条给出：问题、为什么是问题、怎么改。"
                    + "不确定的地方明确标「待确认」，不要猜。最后用一句话给总体结论。",
                builtin = true,
            ),
            QyraSkill(
                id = "builtin-debug",
                name = "报错定位",
                summary = "从现象推到根因，给最小复现",
                prompt = "我在下面贴了报错和上下文。请先判断最可能的根因（不要罗列所有可能），"
                    + "再给出验证这个判断的最小步骤，最后给修复方案。"
                    + "如果信息不够定位，直接说缺哪一项，不要编。",
                builtin = true,
            ),
            QyraSkill(
                id = "builtin-shell",
                name = "终端命令",
                summary = "把需求翻成一条能直接跑的命令",
                prompt = "请把下面的需求翻译成一条可以直接在 Android 的 sh 里跑的命令。"
                    + "先给命令本身，再逐段解释每个参数的作用，最后说明它在什么情况下会失败。"
                    + "不要用 bash 专有语法（这台机器上只有 sh）。",
                builtin = true,
            ),
        )
    }
}
