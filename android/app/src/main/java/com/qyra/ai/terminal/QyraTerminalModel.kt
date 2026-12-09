package com.qyra.ai.terminal

import java.io.File

/**
 * 终端的数据模型与纯逻辑。
 *
 * 这个文件刻意不 import 任何 android.* / androidx.*：终端页的渲染与路径规则
 * 都能在 JVM 单测里直接跑，不必为一条 cd 规则启动模拟器。
 */

enum class QyraTermKind { Command, Output, Error, Meta }

data class QyraTermLine(val id: Long, val kind: QyraTermKind, val text: String)

data class QyraTermSnapshot(
    val cwdLabel: String,
    val running: Boolean,
    val lastExit: Int?,
    val lines: List<QyraTermLine>,
    val ready: Boolean,
    val unavailableReason: String?,
) {
    companion object {
        /** 上限存在的意义：`find /` 这种命令的输出能到几十万行，界面只留最近的。 */
        const val MAX_LINES = 400

        fun initial(cwdLabel: String = "~"): QyraTermSnapshot = QyraTermSnapshot(
            cwdLabel = cwdLabel,
            running = false,
            lastExit = null,
            lines = emptyList(),
            ready = true,
            unavailableReason = null,
        )
    }
}

object QyraTermPaths {

    /** rootDir 下的相对路径显示：rootDir 本身 → "~"；rootDir/a/b → "~/a/b"；不在 rootDir 下 → 绝对路径原样。 */
    fun renderCwd(rootDir: String, cwd: String): String {
        val rootPath = normalize(rootDir)
        val cwdPath = normalize(cwd)
        if (cwdPath == rootPath) return "~"
        val prefix = rootPath + File.separator
        if (!cwdPath.startsWith(prefix)) return cwd
        val rel = cwdPath.substring(prefix.length).replace(File.separatorChar, '/')
        return if (rel.isEmpty()) "~" else "~/$rel"
    }

    /** 解析 cd 的参数；结果必须是 rootDir 之内已存在的目录，否则 null。 */
    fun resolveCd(rootDir: String, cwd: String, arg: String): String? {
        val root = runCatching { File(rootDir).canonicalFile }.getOrNull() ?: return null
        val raw = arg.trim()
        return when {
            raw.isEmpty() || raw == "~" -> canonicalInside(root, root)
            // "~/" 与 "~/x" 都从 root 起算，和用户对 shell 的预期一致。
            raw.startsWith("~/") -> canonicalInside(root, File(root, raw.removePrefix("~/")))
            raw.startsWith("/") || File(raw).isAbsolute -> canonicalInside(root, File(raw))
            else -> {
                // 相对路径先做词法折叠：这样从 root 再往上 ".." 会被夹在 root，
                // 而不是 canonical 后跑到 root 之外被判定为非法。
                val folded = foldSegments(relativeSegments(root, cwd) + splitSegments(raw))
                canonicalInside(root, File(root, folded.joinToString(File.separator)))
            }
        }
    }

    private fun normalize(path: String): String {
        val abs = runCatching { File(path).absoluteFile.path }.getOrDefault(path)
        val trimmed = abs.trimEnd(File.separatorChar, '/')
        return if (trimmed.isEmpty()) abs else trimmed
    }

    private fun canonicalInside(root: File, target: File): String? {
        val canonical = runCatching { target.canonicalFile }.getOrNull() ?: return null
        if (!canonical.isDirectory) return null
        val rootPath = root.path
        return when {
            canonical.path == rootPath -> canonical.path
            canonical.path.startsWith(rootPath + File.separator) -> canonical.path
            else -> null
        }
    }

    private fun relativeSegments(root: File, cwd: String): List<String> {
        val cwdPath = runCatching { File(cwd).absoluteFile.path }.getOrDefault(cwd)
        val rel = when {
            cwdPath == root.path -> ""
            cwdPath.startsWith(root.path + File.separator) -> cwdPath.substring(root.path.length + 1)
            else -> ""
        }
        return rel.split(File.separatorChar).filter { it.isNotEmpty() && it != "." }
    }

    private fun splitSegments(raw: String): List<String> =
        raw.split('/', File.separatorChar).filter { it.isNotEmpty() && it != "." }

    /** "." 丢弃，".." 弹栈；已经到顶时忽略，等价于把越界路径夹到 root。 */
    private fun foldSegments(segments: List<String>): List<String> {
        val out = ArrayList<String>(segments.size)
        for (segment in segments) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1)
                else -> out.add(segment)
            }
        }
        return out
    }
}

/** 把字节流按行切开，保留不完整的尾巴。 */
class QyraLineSplitter {

    private val buffer = StringBuilder()

    fun push(chunk: String): List<String> {
        if (chunk.isEmpty()) return emptyList()
        buffer.append(chunk)
        val out = ArrayList<String>()
        var start = 0
        for (i in buffer.indices) {
            if (buffer[i] == '\n') {
                out.add(stripCr(buffer.substring(start, i)))
                start = i + 1
            }
        }
        if (start > 0) buffer.delete(0, start)
        return out
    }

    fun flush(): String? {
        if (buffer.isEmpty()) return null
        val rest = stripCr(buffer.toString())
        buffer.setLength(0)
        return rest
    }

    /** 网络/管道里 CRLF 很常见，界面不该出现行尾那个看不见的 \r。 */
    private fun stripCr(line: String): String =
        if (line.endsWith('\r')) line.substring(0, line.length - 1) else line
}

private val ANSI_CSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")

/**
 * 清掉控制字符再加进界面。
 *
 * 没有 PTY 就没有终端解析器，`echo -e '\e[31mred'` 里的转义序列会原样落到
 * Compose 文本里变成方块；这里统一丢弃，\t 展开成两个空格保证列对齐。
 */
fun sanitizeTermText(raw: String): String {
    val withoutAnsi = ANSI_CSI.replace(raw, "")
    val out = StringBuilder(withoutAnsi.length)
    for (ch in withoutAnsi) {
        when {
            ch == '\t' -> out.append("  ")
            ch == '\u007F' -> Unit
            ch < ' ' -> Unit
            else -> out.append(ch)
        }
    }
    return out.toString()
}
