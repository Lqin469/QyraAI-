package com.qyra.ai.kernel

import java.io.File

/**
 * 路径闸门：9 个参数名一律按工作区根校验，越界即 policy.write_out_of_bounds。
 *
 * 与上游的实现差异（有意为之）：**取消 EXECUTE_COMMANDS 豁免**。
 * 命令类工具必须给 cwd，且 cwd 必须在工作区内；`shell.exec` 只接受 argv[]，不接受 shell 字符串。
 */
object PathGate {

    val KEYS = setOf("path", "file", "dir", "source", "target", "root", "cwd", "workdir", "destination")

    private const val CONTAINER = "/root/workspace"

    fun normalize(raw: String): String {
        val p = raw.trim()
        if (p.isEmpty()) fail("biz.invalid_args", "路径不能为空")
        if (p.contains('\u0000')) fail("biz.invalid_args", "路径包含非法字符")
        return when {
            p == "~" || p == "~/" -> ""
            p == "~/workspace" || p == "~/workspace/" -> ""
            p.startsWith("~/workspace/") -> p.removePrefix("~/workspace/")
            p.startsWith("~/") -> p.removePrefix("~/")
            p == CONTAINER || p == "$CONTAINER/" -> ""
            p.startsWith("$CONTAINER/") -> p.removePrefix("$CONTAINER/")
            else -> p
        }
    }

    fun isInside(root: File, candidate: File): Boolean {
        val r = root.canonicalFile
        val c = try {
            candidate.canonicalFile
        } catch (e: Exception) {
            return false
        }
        return c.path == r.path || c.path.startsWith(r.path + File.separator)
    }

    /** 解析并校验；合法则返回绝对路径，越界抛 policy.write_out_of_bounds。 */
    fun resolve(raw: String, root: File): File {
        val norm = normalize(raw)
        val f = if (File(norm).isAbsolute) File(norm) else File(root, norm)
        if (!isInside(root, f)) {
            fail(
                "policy.write_out_of_bounds",
                "路径越界：$raw 不在工作区内",
                "path" to J.S(raw)
            )
        }
        return f.canonicalFile
    }

    /** 校验并改写：把所有路径参数统一成相对工作区根的路径，避免工具拿到越界值。 */
    fun guard(args: J.O, root: File): J.O {
        val out = J.obj()
        for ((k, v) in args.map) {
            if (k in KEYS && v is J.S) {
                val abs = resolve(v.v, root)
                val rel = abs.relativeTo(root.canonicalFile).path.replace(File.separatorChar, '/')
                out.put(k, rel)
            } else {
                out.put(k, v)
            }
        }
        return out
    }

    /** 命令类工具：必须给 cwd（缺省=工作区根），且 argv 必须是非空字符串数组。 */
    fun guardCommand(args: J.O, root: File): File {
        // 先验 cwd：越界必须报 write_out_of_bounds（而不是被 argv 校验抢先报 invalid_args）
        val cwdRaw = args.str("cwd")
        val cwd = when {
            cwdRaw.isNullOrBlank() -> root.canonicalFile
            cwdRaw.contains("&&") || cwdRaw.contains(";") || cwdRaw.contains("|") ->
                fail("biz.invalid_args", "cwd 不能包含 shell 组合符")
            else -> resolve(cwdRaw, root)
        }
        val argv = args.arr("argv") ?: fail("biz.invalid_args", "shell.exec 只接受 argv[] 数组，不接受 shell 字符串")
        if (argv.items.isEmpty()) fail("biz.invalid_args", "argv 不能为空")
        argv.items.forEachIndexed { i, v ->
            if (v !is J.S) fail("biz.invalid_args", "argv[$i] 必须是字符串")
        }
        return cwd
    }
}
