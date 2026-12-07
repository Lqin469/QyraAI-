package com.qyra.ai.kernel

/**
 * 最小 JSON 实现（解析 + 序列化）。
 *
 * 内核不用 org.json：它是 android.jar 里的桩实现，JVM 单测会抛 "not mocked"。
 * 自己实现一份 ~250 行，单测与真机走同一条代码路径。
 */
sealed class J {
    object Null : J()
    data class B(val v: Boolean) : J()
    data class N(val v: Double) : J()
    data class S(val v: String) : J()
    class A(val items: MutableList<J> = mutableListOf()) : J()
    class O(val map: LinkedHashMap<String, J> = LinkedHashMap()) : J()

    // ---- 读 ----
    fun obj(key: String): O? = (this as? O)?.map?.get(key) as? O
    fun arr(key: String): A? = (this as? O)?.map?.get(key) as? A
    fun has(key: String): Boolean = (this as? O)?.map?.containsKey(key) == true
    fun raw(key: String): J? = (this as? O)?.map?.get(key)

    fun str(key: String, def: String? = null): String? = when (val v = raw(key)) {
        is S -> v.v
        is N -> if (v.v == v.v.toLong().toDouble()) v.v.toLong().toString() else v.v.toString()
        is B -> v.v.toString()
        else -> def
    }

    fun int(key: String, def: Int): Int = when (val v = raw(key)) {
        is N -> v.v.toInt()
        is S -> v.v.toIntOrNull() ?: def
        else -> def
    }

    fun long(key: String, def: Long): Long = when (val v = raw(key)) {
        is N -> v.v.toLong()
        is S -> v.v.toLongOrNull() ?: def
        else -> def
    }

    fun bool(key: String, def: Boolean = false): Boolean = when (val v = raw(key)) {
        is B -> v.v
        is S -> v.v.equals("true", true)
        else -> def
    }

    fun strings(key: String): List<String> = (arr(key)?.items ?: emptyList()).mapNotNull { (it as? S)?.v }

    fun asString(): String = (this as? S)?.v ?: ""
    fun asO(): O? = this as? O
    fun asA(): A? = this as? A

    // ---- 写 ----
    fun put(key: String, v: J?): O {
        val o = this as O
        o.map[key] = v ?: Null
        return o
    }

    fun put(key: String, v: String?): O = put(key, if (v == null) Null else S(v))
    fun put(key: String, v: Number?): O = put(key, if (v == null) Null else N(v.toDouble()))
    fun put(key: String, v: Boolean?): O = put(key, if (v == null) Null else B(v))

    fun add(v: J): A {
        val a = this as A
        a.items.add(v)
        return a
    }

    fun toJson(): String = StringBuilder().also { write(it) }.toString()

    private fun write(sb: StringBuilder) {
        when (this) {
            is Null -> sb.append("null")
            is B -> sb.append(if (v) "true" else "false")
            is N -> sb.append(if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString())
            is S -> escape(sb, v)
            is A -> {
                sb.append('[')
                items.forEachIndexed { i, j -> if (i > 0) sb.append(','); j.write(sb) }
                sb.append(']')
            }
            is O -> {
                sb.append('{')
                var first = true
                for ((k, j) in map) {
                    if (!first) sb.append(',')
                    first = false
                    escape(sb, k); sb.append(':'); j.write(sb)
                }
                sb.append('}')
            }
        }
    }

    companion object {
        private fun escape(sb: StringBuilder, s: String) {
            sb.append('"')
            for (c in s) {
                when (c) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
                }
            }
            sb.append('"')
        }

        fun of(vararg pairs: Pair<String, J?>): O {
            val o = O()
            for ((k, v) in pairs) o.map[k] = v ?: Null
            return o
        }

        fun obj(): O = O()
        fun arr(): A = A()
        fun strings(list: Collection<String>): A = A(list.map { S(it) as J }.toMutableList())
        fun nums(list: Collection<Number>): A = A(list.map { N(it.toDouble()) as J }.toMutableList())

        fun parse(text: String): J {
            val p = Parser(text)
            val v = p.value()
            p.skipWs()
            if (!p.eof()) throw IllegalArgumentException("trailing data at ${p.pos}")
            return v
        }

        fun tryParse(text: String): J? = try {
            parse(text)
        } catch (e: Exception) {
            null
        }
    }

    private class Parser(val s: String) {
        var pos = 0
        fun eof() = pos >= s.length
        fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun value(): J {
            skipWs()
            if (eof()) throw IllegalArgumentException("unexpected end")
            return when (val c = s[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> S(string())
                't' -> { expect("true"); B(true) }
                'f' -> { expect("false"); B(false) }
                'n' -> { expect("null"); Null }
                else -> if (c == '-' || c.isDigit()) number() else throw IllegalArgumentException("bad char '$c' at $pos")
            }
        }

        fun expect(word: String) {
            if (!s.startsWith(word, pos)) throw IllegalArgumentException("expect $word at $pos")
            pos += word.length
        }

        fun obj(): O {
            val o = O()
            pos++ // {
            skipWs()
            if (!eof() && s[pos] == '}') { pos++; return o }
            while (true) {
                skipWs()
                val k = string()
                skipWs()
                if (eof() || s[pos] != ':') throw IllegalArgumentException("expect ':' at $pos")
                pos++
                o.map[k] = value()
                skipWs()
                if (eof()) throw IllegalArgumentException("unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return o }
                    else -> throw IllegalArgumentException("expect ',' or '}' at $pos")
                }
            }
        }

        fun arr(): A {
            val a = A()
            pos++ // [
            skipWs()
            if (!eof() && s[pos] == ']') { pos++; return a }
            while (true) {
                a.items.add(value())
                skipWs()
                if (eof()) throw IllegalArgumentException("unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return a }
                    else -> throw IllegalArgumentException("expect ',' or ']' at $pos")
                }
            }
        }

        fun string(): String {
            if (s[pos] != '"') throw IllegalArgumentException("expect string at $pos")
            pos++
            val sb = StringBuilder()
            while (true) {
                if (eof()) throw IllegalArgumentException("unterminated string")
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        val e = s[pos++]
                        when (e) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                sb.append(s.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("bad escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        fun number(): N {
            val start = pos
            if (!eof() && s[pos] == '-') pos++
            while (!eof() && (s[pos].isDigit() || s[pos] == '.' || s[pos] == 'e' || s[pos] == 'E' || s[pos] == '+' || s[pos] == '-')) pos++
            return N(s.substring(start, pos).toDouble())
        }
    }
}
