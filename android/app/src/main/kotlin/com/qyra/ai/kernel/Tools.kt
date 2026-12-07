package com.qyra.ai.kernel

import java.io.File
import java.util.concurrent.TimeUnit

class ToolDescriptor(
    val name: String,
    val description: String,
    val parameters: J.O,
    val permissionPolicy: String,
    val capabilities: List<String>,
    val handler: (J.O, ToolContext) -> J.O
) {
    fun json(): J.O = J.obj().apply {
        put("name", name)
        put("description", description)
        put("parameters", parameters)
        put("permissionPolicy", permissionPolicy)
        put("capabilities", J.strings(capabilities))
    }
}

class ToolContext(
    val sessionId: String,
    val workspace: File,
    val store: Store,
    val artifacts: ArtifactStore,
    val boundRel: String?
)

class ToolRegistry {

    private val tools = LinkedHashMap<String, ToolDescriptor>()

    private val nameRe = Regex("^[a-z][a-zA-Z0-9]*\\.[a-z][a-zA-Z0-9_]*$")

    @Synchronized
    fun register(d: ToolDescriptor) {
        if (!nameRe.matches(d.name)) fail("biz.invalid_tool_descriptor", "工具名不合法：${d.name}")
        if (d.description.isBlank()) fail("biz.invalid_tool_descriptor", "工具描述不能为空：${d.name}")
        if (d.permissionPolicy != "AUTO_APPROVE" && d.permissionPolicy != "ASK") {
            fail("biz.invalid_tool_descriptor", "permissionPolicy 非法：${d.permissionPolicy}")
        }
        if (d.capabilities.isEmpty()) fail("biz.invalid_tool_descriptor", "能力声明不能为空：${d.name}")
        for (c in d.capabilities) if (c !in Policy.CAPABILITIES) {
            fail("biz.invalid_tool_descriptor", "未知能力：$c")
        }
        // D8：声明了路径参数却没声明工作区能力 = 想绕闸门
        val hasPathArg = d.parameters.map.keys.any { it in PathGate.KEYS }
        val hasWorkspaceCap = "READ_WORKSPACE" in d.capabilities || "WRITE_WORKSPACE" in d.capabilities
        if (hasPathArg && !hasWorkspaceCap) {
            fail("biz.invalid_tool_descriptor", "含路径参数却未声明工作区能力：${d.name}")
        }
        if (tools.containsKey(d.name)) fail("biz.duplicate_tool", "同名工具已注册：${d.name}")
        tools[d.name] = d
    }

    @Synchronized
    fun get(name: String): ToolDescriptor? = tools[name]

    @Synchronized
    fun list(): List<ToolDescriptor> = tools.values.toList()

    @Synchronized
    fun names(): List<String> = tools.keys.toList()
}

object BuiltinTools {

    fun install(registry: ToolRegistry) {
        registry.register(
            ToolDescriptor(
                "fs.read", "读取工作区内的文本文件",
                J.of(
                    "path" to J.of("type" to J.S("STRING"), "required" to J.B(true), "description" to J.S("工作区内相对路径")),
                    "offset" to J.of("type" to J.S("NUMBER"), "required" to J.B(false), "description" to J.S("起始字符偏移")),
                    "limit" to J.of("type" to J.S("NUMBER"), "required" to J.B(false), "description" to J.S("最多读取字符数"))
                ),
                "AUTO_APPROVE", listOf("READ_WORKSPACE")
            ) { args, ctx ->
                val path = args.str("path") ?: fail("biz.invalid_args", "缺少参数：path")
                val f = PathGate.resolve(path, ctx.workspace)
                if (!f.exists() || f.isDirectory) fail("biz.not_found", "文件不存在：$path")
                val text = f.readText(Charsets.UTF_8)
                val offset = args.int("offset", 0).coerceAtLeast(0)
                val limit = args.int("limit", 20000).coerceAtLeast(0)
                val slice = text.drop(offset).take(limit)
                J.obj().apply {
                    put("path", path)
                    put("content", slice)
                    put("size", text.length)
                    put("truncated", offset + limit < text.length)
                }
            }
        )

        registry.register(
            ToolDescriptor(
                "fs.list", "列出工作区内目录条目",
                J.of("path" to J.of("type" to J.S("STRING"), "required" to J.B(false), "description" to J.S("目录，默认根")))
                , "AUTO_APPROVE", listOf("READ_WORKSPACE")
            ) { args, ctx ->
                val dir = PathGate.resolve(args.str("path") ?: "", ctx.workspace)
                if (!dir.isDirectory) fail("biz.not_found", "目录不存在：${args.str("path")}")
                val items = J.arr()
                dir.listFiles()?.sortedBy { it.name }?.forEach { f ->
                    items.add(J.obj().apply {
                        put("name", f.name)
                        put("type", if (f.isDirectory) "dir" else "file")
                        put("size", if (f.isDirectory) 0L else f.length())
                    })
                }
                J.obj().apply { put("path", (args.str("path") ?: ".")); put("entries", items) }
            }
        )

        registry.register(
            ToolDescriptor(
                "fs.write", "写入工作区文件（覆盖）",
                J.of(
                    "path" to J.of("type" to J.S("STRING"), "required" to J.B(true), "description" to J.S("工作区内相对路径")),
                    "content" to J.of("type" to J.S("STRING"), "required" to J.B(true), "description" to J.S("文本内容"))
                ),
                "ASK", listOf("WRITE_WORKSPACE")
            ) { args, ctx ->
                val path = args.str("path") ?: fail("biz.invalid_args", "缺少参数：path")
                val content = args.str("content") ?: fail("biz.invalid_args", "缺少参数：content")
                val f = PathGate.resolve(path, ctx.workspace)
                f.parentFile?.mkdirs()
                val bytes = content.toByteArray(Charsets.UTF_8)
                f.writeBytes(bytes)
                val project = ctx.boundRel?.takeIf { it.isNotBlank() } ?: "workspace"
                val artifact = try {
                    ctx.artifacts.save(project, f.name, bytes, ctx.sessionId, source = "fs.write")
                } catch (e: QyraException) {
                    null
                }
                J.obj().apply {
                    put("path", path)
                    put("bytes", bytes.size)
                    put("artifact", artifact)
                }
            }
        )

        registry.register(
            ToolDescriptor(
                "fs.edit", "在工作区文件内查找并替换",
                J.of(
                    "path" to J.of("type" to J.S("STRING"), "required" to J.B(true), "description" to J.S("工作区内相对路径")),
                    "find" to J.of("type" to J.S("STRING"), "required" to J.B(true), "description" to J.S("原文本")),
                    "replace" to J.of("type" to J.S("STRING"), "required" to J.B(true), "description" to J.S("新文本"))
                ),
                "ASK", listOf("WRITE_WORKSPACE")
            ) { args, ctx ->
                val path = args.str("path") ?: fail("biz.invalid_args", "缺少参数：path")
                val find = args.str("find") ?: fail("biz.invalid_args", "缺少参数：find")
                val replace = args.str("replace") ?: fail("biz.invalid_args", "缺少参数：replace")
                val f = PathGate.resolve(path, ctx.workspace)
                if (!f.exists()) fail("biz.not_found", "文件不存在：$path")
                val text = f.readText(Charsets.UTF_8)
                if (!text.contains(find)) fail("biz.not_found", "未找到待替换文本")
                val out = text.replaceFirst(find, replace)
                f.writeText(out, Charsets.UTF_8)
                J.obj().apply {
                    put("path", path)
                    put("changed", text.length - out.length)
                    put("bytes", out.toByteArray().size)
                }
            }
        )

        registry.register(
            ToolDescriptor(
                "shell.exec", "在工作区内执行命令（只接受 argv[]，不接受 shell 字符串）",
                J.of(
                    "argv" to J.of("type" to J.S("ARRAY"), "required" to J.B(true), "description" to J.S("命令与参数数组")),
                    "cwd" to J.of("type" to J.S("STRING"), "required" to J.B(false), "description" to J.S("工作目录，必须在工作区内")),
                    "timeoutMs" to J.of("type" to J.S("NUMBER"), "required" to J.B(false), "description" to J.S("超时毫秒"))
                ),
                "ASK", listOf("EXECUTE_COMMANDS", "WRITE_WORKSPACE")
            ) { args, ctx ->
                val cwd = PathGate.guardCommand(args, ctx.workspace)
                val argv = args.strings("argv")
                val timeout = args.long("timeoutMs", 30_000L).coerceIn(500L, 120_000L)
                val pb = ProcessBuilder(argv).directory(cwd).redirectErrorStream(true)
                val proc = pb.start()
                val out = proc.inputStream.bufferedReader().readText()
                val done = proc.waitFor(timeout, TimeUnit.MILLISECONDS)
                if (!done) proc.destroyForcibly()
                J.obj().apply {
                    put("argv", J.strings(argv))
                    put("cwd", cwd.absolutePath)
                    put("exitCode", if (done) proc.exitValue() else -1)
                    put("timedOut", !done)
                    put("output", out.take(20000))
                }
            }
        )

        registry.register(
            ToolDescriptor(
                "search.grep", "在工作区内按正则搜索文本",
                J.of(
                    "pattern" to J.of("type" to J.S("STRING"), "required" to J.B(true), "description" to J.S("正则")),
                    "path" to J.of("type" to J.S("STRING"), "required" to J.B(false), "description" to J.S("搜索起点")),
                    "limit" to J.of("type" to J.S("NUMBER"), "required" to J.B(false), "description" to J.S("最多条数"))
                ),
                "AUTO_APPROVE", listOf("READ_WORKSPACE")
            ) { args, ctx ->
                val pattern = args.str("pattern") ?: fail("biz.invalid_args", "缺少参数：pattern")
                val regex = try {
                    Regex(pattern)
                } catch (e: Exception) {
                    fail("biz.invalid_args", "正则不合法：${e.message}")
                }
                val start = PathGate.resolve(args.str("path") ?: "", ctx.workspace)
                val limit = args.int("limit", 50).coerceIn(1, 500)
                val hits = J.arr()
                var count = 0
                val rootPath = ctx.workspace.canonicalPath
                start.walkTopDown().forEach { f ->
                    if (count >= limit || !f.isFile) return@forEach
                    if (f.length() > 512 * 1024) return@forEach
                    f.useLines { lines ->
                        lines.forEachIndexed { idx, line ->
                            if (count < limit && regex.containsMatchIn(line)) {
                                hits.add(J.obj().apply {
                                    put("file", f.canonicalPath.removePrefix(rootPath).trimStart(File.separatorChar))
                                    put("line", idx + 1)
                                    put("text", line.take(300))
                                })
                                count++
                            }
                        }
                    }
                }
                J.obj().apply { put("pattern", pattern); put("matches", hits); put("count", count) }
            }
        )

        registry.register(
            ToolDescriptor(
                "todo.write", "写入会话待办清单",
                J.of("items" to J.of("type" to J.S("ARRAY"), "required" to J.B(true), "description" to J.S("待办项")))
                , "ASK", listOf("MODIFY_TODO_STATE")
            ) { args, ctx ->
                val items = args.arr("items") ?: fail("biz.invalid_args", "缺少参数：items")
                val f = File(ctx.store.root, "sessions/${ctx.sessionId}/todos.json")
                ctx.store.writeJson(f, items)
                J.obj().apply { put("count", items.items.size); put("items", items) }
            }
        )

        registry.register(
            ToolDescriptor(
                "device.screen", "读取设备屏幕控件树（本期无执行，委托壳）",
                J.of("format" to J.of("type" to J.S("STRING"), "required" to J.B(false), "description" to J.S("输出格式")))
                , "AUTO_APPROVE", listOf("READ_DEVICE_SCREEN")
            ) { args, _ ->
                J.obj().apply {
                    put("available", false)
                    put("note", "宿主未提供设备控制能力，读屏由壳代理实现")
                    put("format", args.str("format") ?: "text")
                }
            }
        )

        registry.register(
            ToolDescriptor(
                "device.tap", "点击设备坐标（本期无执行，委托壳）",
                J.of(
                    "x" to J.of("type" to J.S("NUMBER"), "required" to J.B(true), "description" to J.S("横坐标")),
                    "y" to J.of("type" to J.S("NUMBER"), "required" to J.B(true), "description" to J.S("纵坐标"))
                ),
                "ASK", listOf("CONTROL_DEVICE")
            ) { _, _ ->
                fail("perm.device_control_unavailable", "宿主未提供设备控制能力（需无障碍/Shizuku/ADB）")
            }
        )
    }
}
