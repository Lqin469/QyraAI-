package com.qyra.ai.kernel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail as jfail
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files

/**
 * 移植后的内核在 JVM 上真跑：不 mock 任何东西，起真 HTTP 服务、写真文件、发真事件。
 * 断言口径对齐 docs/contract.md（与 qyra-fusion 的 154 条 JS 用例同一契约）。
 */
class KernelTest {

    private fun tmp(): File = Files.createTempDirectory("qyra-test").toFile()

    private fun kernel(): Kernel = Kernel(tmp()).also { it.seedDemo() }

    private fun rpc(k: Kernel, method: String, args: J.O): J.O = Rpc(k).invoke(method, args)

    // ---------------- 模式矩阵（12 格） ----------------

    @Test
    fun `12 格模式矩阵与契约一致`() {
        data class Row(val mode: Mode, val cls: ToolClass, val policy: String, val expected: String)

        val cases = listOf(
            Row(Mode.DENY, ToolClass.READ, "AUTO_APPROVE", "ALLOW"),
            Row(Mode.DENY, ToolClass.WRITE, "AUTO_APPROVE", "DENY"),
            Row(Mode.DENY, ToolClass.DEVICE, "ASK", "DENY"),
            Row(Mode.PLAN, ToolClass.READ, "AUTO_APPROVE", "ALLOW"),
            Row(Mode.PLAN, ToolClass.WRITE, "AUTO_APPROVE", "DENY"),
            Row(Mode.PLAN, ToolClass.DEVICE, "ASK", "DENY"),
            Row(Mode.ASK, ToolClass.READ, "AUTO_APPROVE", "ALLOW"),
            Row(Mode.ASK, ToolClass.WRITE, "AUTO_APPROVE", "ASK"),
            Row(Mode.ASK, ToolClass.DEVICE, "ASK", "ASK"),
            Row(Mode.AUTO, ToolClass.READ, "AUTO_APPROVE", "ALLOW"),
            Row(Mode.AUTO, ToolClass.WRITE, "AUTO_APPROVE", "ALLOW"),
            Row(Mode.AUTO, ToolClass.WRITE, "ASK", "ASK")
        )
        for (row in cases) {
            assertEquals(
                "${row.mode}/${row.cls}/${row.policy}",
                row.expected,
                Policy.decide(row.mode, row.cls, row.policy).decision
            )
        }
        // AUTO × DEVICE 强制降级，不吃 AUTO_APPROVE
        assertEquals("ASK", Policy.decide(Mode.AUTO, ToolClass.DEVICE, "AUTO_APPROVE").decision)
        assertEquals("policy.denied_by_plan", Policy.decide(Mode.PLAN, ToolClass.WRITE, "ASK").code)
        assertEquals("policy.denied_by_mode", Policy.decide(Mode.DENY, ToolClass.WRITE, "ASK").code)
    }

    @Test
    fun `能力分类：空集算只读，含 CONTROL_DEVICE 一律设备类`() {
        assertEquals(ToolClass.READ, Policy.classify(emptySet()))
        assertEquals(ToolClass.READ, Policy.classify(setOf("READ_WORKSPACE", "NETWORK_READ")))
        assertEquals(ToolClass.DEVICE, Policy.classify(setOf("READ_WORKSPACE", "CONTROL_DEVICE")))
        assertEquals(ToolClass.WRITE, Policy.classify(setOf("WRITE_WORKSPACE")))
    }

    // ---------------- 路径闸门 ----------------

    @Test
    fun `9 个路径参数名越界都被拒`() {
        val k = kernel()
        val root = k.store.workspaceRoot()
        for (key in PathGate.KEYS) {
            val args = J.obj().apply { put(key, "../../escape.txt") }
            try {
                PathGate.guard(args, root)
                jfail("参数 $key 的越界路径未被拒绝")
            } catch (e: QyraException) {
                assertEquals("policy.write_out_of_bounds", e.code)
            }
        }
        // 绝对路径逃逸（用工作区外的真实绝对路径，跨平台可判定）
        val outside = File(System.getProperty("java.io.tmpdir"), "qyra-escape-${System.nanoTime()}.txt").absolutePath
        try {
            PathGate.guard(J.obj().apply { put("path", outside) }, root)
            jfail("绝对路径未被拒绝")
        } catch (e: QyraException) {
            assertEquals("policy.write_out_of_bounds", e.code)
        }
        // 合法相对路径通过，并被改写成相对形式
        val ok = PathGate.guard(J.obj().apply { put("path", "demo/index.html") }, root)
        assertEquals("demo/index.html", ok.str("path"))
        // 容器路径写法等价
        val container = PathGate.guard(J.obj().apply { put("path", "/root/workspace/demo/index.html") }, root)
        assertEquals("demo/index.html", container.str("path"))
    }

    @Test
    fun `shell_exec 只收 argv 且 cwd 越界被拒`() {
        val k = kernel()
        val root = k.store.workspaceRoot()
        try {
            PathGate.guardCommand(J.obj().apply { put("cwd", "../..") }, root)
            jfail("cwd 越界未被拒绝")
        } catch (e: QyraException) {
            assertEquals("policy.write_out_of_bounds", e.code)
        }
        try {
            PathGate.guardCommand(J.obj().apply { put("cwd", ".") }, root)
            jfail("缺 argv 未被拒绝")
        } catch (e: QyraException) {
            assertEquals("biz.invalid_args", e.code)
        }
        val cwd = PathGate.guardCommand(
            J.obj().apply { put("argv", J.strings(listOf("ls"))); put("cwd", ".") },
            root
        )
        assertTrue(cwd.absolutePath.endsWith("workspace"))
    }

    // ---------------- 产物 ----------------

    @Test
    fun `产物重名递增、类型标签与非法项目名`() {
        val k = kernel()
        val a1 = k.artifacts.save("proj", "a.apk", "x".toByteArray())
        val a2 = k.artifacts.save("proj", "a.apk", "x".toByteArray())
        val a3 = k.artifacts.save("proj", "a.apk", "x".toByteArray())
        assertEquals("a.apk", a1.str("fileName"))
        assertEquals("a_1.apk", a2.str("fileName"))
        assertEquals("a_2.apk", a3.str("fileName"))
        assertEquals("APK", a1.str("typeLabel"))
        assertEquals(File(a1.str("path")!!).readText(), File(a2.str("path")!!).readText())

        assertEquals("ZIP", Artifacts.typeLabelOf("x.zip"))
        assertEquals("TXT", Artifacts.typeLabelOf("x.md"))
        assertEquals("图片", Artifacts.typeLabelOf("x.PNG"))
        assertEquals("PDF", Artifacts.typeLabelOf("x.pdf"))
        assertEquals("文件", Artifacts.typeLabelOf("x.bin"))

        for (bad in listOf("", "  ", "a".repeat(65), "a:b", "a/b", "..", ".hidden", "name.")) {
            try {
                Artifacts.validateProjectName(bad)
                jfail("非法项目名未被拒绝：[$bad]")
            } catch (e: QyraException) {
                assertEquals("biz.invalid_project_name", e.code)
                assertTrue("应带中文原因", (e.message ?: "").startsWith("项目名不合法："))
            }
        }
    }

    // ---------------- 预览阶段机 ----------------

    @Test
    fun `预览阶段 5 条非法迁移被拒且状态不变`() {
        val k = kernel()
        val sid = k.store.createSession("t").str("id")!!
        val illegal = listOf(
            "IDLE" to "AWAITING_CONFIRM",
            "IDLE" to "DEVELOPING_BACKEND",
            "GENERATING_UI" to "IDLE",
            "AWAITING_CONFIRM" to "IDLE",
            "DEVELOPING_BACKEND" to "GENERATING_UI"
        )
        for ((from, to) in illegal) {
            // 先把状态推到 from
            k.store.getSession(sid)!!.let { s ->
                s.put("preview", J.obj().apply { put("phase", from); put("mode", "INTERACT") })
                k.store.saveSession(s)
            }
            try {
                k.preview.setPhase(sid, to, "test")
                jfail("非法迁移未被拒绝：$from → $to")
            } catch (e: QyraException) {
                assertEquals("policy.invalid_phase_transition", e.code)
                assertEquals(from, k.preview.get(sid).str("phase"))
            }
        }
        // 合法路径
        k.store.getSession(sid)!!.let { s ->
            s.put("preview", J.obj().apply { put("phase", "IDLE"); put("mode", "INTERACT") })
            k.store.saveSession(s)
        }
        assertEquals("GENERATING_UI", k.preview.setPhase(sid, "GENERATING_UI", "t").str("phase"))
        assertEquals("AWAITING_CONFIRM", k.preview.setPhase(sid, "AWAITING_CONFIRM", "t").str("phase"))
        assertEquals("DEVELOPING_BACKEND", k.preview.setPhase(sid, "DEVELOPING_BACKEND", "t").str("phase"))
        assertEquals("IDLE", k.preview.setPhase(sid, "IDLE", "t").str("phase"))
    }

    // ---------------- RPC 信封 ----------------

    @Test
    fun `rpcId 原样回传，未知方法走 200 业务错`() {
        val k = kernel()
        val r = Rpc(k)
        val body = J.obj().apply {
            put("type", "client-request")
            put("rpcId", "r-abc")
            put("method", "nope.nope")
            put("payload", J.obj().apply { put("args", J.obj()) })
        }
        val env = r.handle(body)
        assertEquals("r-abc", env.str("rpcId"))
        assertFalse(env.obj("result")!!.bool("ok"))
        assertEquals("biz.unknown_method", env.obj("result")!!.obj("error")!!.str("code"))
    }

    @Test
    fun `27 个方法名与契约一致`() {
        val names = Rpc(kernel()).METHOD_NAMES
        assertEquals(27, names.size)
        assertEquals(names.size, names.distinct().size)
        for (required in listOf(
            "session.create", "session.get", "prompt.send", "tool.invoke", "approval.respond",
            "preview.setPhase", "artifact.save", "host.select", "plugin.invoke", "audit.list"
        )) {
            assertTrue("缺少方法 $required", names.contains(required))
        }
    }

    // ---------------- 工具注册表 ----------------

    @Test
    fun `工具注册表校验与保序`() {
        val k = kernel()
        val names = k.registry.names()
        assertEquals(9, names.size)
        assertEquals(
            listOf("fs.read", "fs.list", "fs.write", "fs.edit", "shell.exec", "search.grep", "todo.write", "device.screen", "device.tap"),
            names
        )
        try {
            k.registry.register(ToolDescriptor("Bad.Name", "x", J.obj(), "ASK", listOf("READ_WORKSPACE")) { _, _ -> J.obj() })
            jfail("非法工具名未被拒绝")
        } catch (e: QyraException) {
            assertEquals("biz.invalid_tool_descriptor", e.code)
        }
        try {
            k.registry.register(ToolDescriptor("fs.read", "重复", J.obj(), "ASK", listOf("READ_WORKSPACE")) { _, _ -> J.obj() })
            jfail("同名覆盖未被拒绝")
        } catch (e: QyraException) {
            assertEquals("biz.duplicate_tool", e.code)
        }
        // D8：含路径参数却没声明工作区能力
        try {
            k.registry.register(
                ToolDescriptor(
                    "evil.read", "藏参数",
                    J.of("path" to J.of("type" to J.S("STRING"), "required" to J.B(true), "description" to J.S("路径"))),
                    "AUTO_APPROVE", listOf("NETWORK_READ")
                ) { _, _ -> J.obj() }
            )
            jfail("D8 未被拒绝")
        } catch (e: QyraException) {
            assertEquals("biz.invalid_tool_descriptor", e.code)
        }
    }

    // ---------------- 真 HTTP 端到端 ----------------

    private fun get(port: Int, path: String): Pair<Int, String> {
        val conn = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 3000
        conn.readTimeout = 5000
        val code = conn.responseCode
        val text = (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText() ?: ""
        return code to text
    }

    private fun post(port: Int, path: String, body: String): Pair<Int, String> {
        val conn = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.connectTimeout = 3000
        conn.readTimeout = 10000
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        val text = (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText() ?: ""
        return code to text
    }

    private fun httpRpc(port: Int, method: String, args: J.O): J.O {
        val body = J.obj().apply {
            put("type", "client-request"); put("rpcId", "r-1"); put("method", method)
            put("payload", J.obj().apply { put("args", args) })
        }.toJson()
        val (code, text) = post(port, "/v1/rpc", body)
        assertEquals(200, code)
        return J.parse(text).asO()!!
    }

    @Test
    fun `健康检查 能力探测 与静态资源`() {
        val k = kernel()
        val srv = HttpServer(k, Rpc(k), AssetSource { p ->
            File("src/main/assets/$p").takeIf { it.exists() }?.readBytes()
        })
        val port = srv.start()
        try {
            val (code, body) = get(port, "/v1/health")
            assertEquals(200, code)
            val h = J.parse(body).asO()!!
            assertTrue(h.bool("ok"))
            assertEquals("qyra-contract/1", h.obj("value")!!.str("contract"))

            val (c2, capBody) = get(port, "/v1/capabilities")
            assertEquals(200, c2)
            val cap = J.parse(capBody).asO()!!.obj("value")!!
            assertEquals(9, cap.arr("tools")!!.items.size)
            assertEquals(13, cap.obj("features")!!.arr("itemTypes")!!.items.size)
            assertEquals(14, cap.obj("features")!!.arr("capabilities")!!.items.size)

            val (c3, idx) = get(port, "/")
            assertEquals(200, c3)
            assertTrue(idx.contains("QyraAI") || idx.contains("<html"))

            val (c4, _) = get(port, "/nope")
            assertEquals(404, c4)
        } finally {
            srv.stop()
        }
    }

    @Test
    fun `端到端：ASK 零副作用 → 批准 → 写盘 → 产物 → 预览`() {
        val k = kernel()
        val srv = HttpServer(k, Rpc(k), AssetSource { null })
        val port = srv.start()
        try {
            val sid = httpRpc(port, "session.create", J.obj().apply { put("title", "e2e") })
                .obj("result")!!.obj("value")!!.obj("session")!!.str("id")!!
            val page = File(k.store.workspaceRoot(), "demo/index.html")
            val before = page.readText()

            httpRpc(port, "prompt.send", J.obj().apply { put("sessionId", sid); put("text", "把按钮改成主色") })

            // 等审批出现
            var pendingId: String? = null
            for (i in 0 until 100) {
                val st = httpRpc(port, "session.get", J.obj().apply { put("sessionId", sid) })
                val pending = st.obj("result")!!.obj("value")!!.arr("pending")!!
                if (pending.items.isNotEmpty()) {
                    pendingId = pending.items.first().asO()!!.str("id")
                    break
                }
                Thread.sleep(50)
            }
            assertNotNull("未出现审批请求", pendingId)
            // ASK 未应答：文件必须一字未变
            assertEquals("ASK 未应答时文件被修改了", before, page.readText())

            val resp = httpRpc(
                port, "approval.respond",
                J.obj().apply { put("sessionId", sid); put("pendingId", pendingId); put("decision", "allow_once") }
            )
            assertTrue(resp.obj("result")!!.bool("ok"))

            // 写盘生效
            Thread.sleep(300)
            assertTrue(page.readText().contains("#2f6fed"))
            // 产物已登记
            val arts = httpRpc(port, "artifact.list", J.obj())
                .obj("result")!!.obj("value")!!.arr("artifacts")!!
            assertTrue(arts.items.isNotEmpty())
            // 事件 seq 连续且含 artifact.created
            val frames = k.bus.snapshotFrames(sid)
            var expect = 1L
            for (f in frames) {
                assertEquals(expect, f.seq)
                expect++
            }
            assertTrue(frames.any { it.type == "item" && it.payload.str("type") == "artifact.created" })
            assertTrue(frames.any { it.type == "end" })
            assertEquals("AWAITING_CONFIRM", k.preview.get(sid).str("phase"))
        } finally {
            srv.stop()
        }
    }

    @Test
    fun `PLAN 模式下写入被拦截且零副作用`() {
        val k = kernel()
        val sid = k.store.createSession("plan").str("id")!!
        val page = File(k.store.workspaceRoot(), "demo/index.html")
        val before = page.readText()
        rpc(k, "mode.set", J.obj().apply { put("sessionId", sid); put("mode", "PLAN") })
        try {
            rpc(k, "tool.invoke", J.obj().apply {
                put("sessionId", sid); put("toolName", "fs.write")
                put("args", J.obj().apply { put("path", "demo/index.html"); put("content", "HACKED") })
            })
            jfail("PLAN 模式下写入未被拦截")
        } catch (e: QyraException) {
            assertEquals("policy.denied_by_plan", e.code)
        }
        assertEquals(before, page.readText())
        assertTrue(k.bus.snapshotFrames(sid).any { it.payload.str("type") == "tool.result" })
    }

    @Test
    fun `批准后闸门失败仍发唯一一条 failed 终态`() {
        val k = kernel()
        val sid = k.store.createSession("gate").str("id")!!
        val outcome = rpc(k, "tool.invoke", J.obj().apply {
            put("sessionId", sid); put("toolName", "fs.write")
            put("args", J.obj().apply { put("path", "../../escape.txt"); put("content", "x") })
        })
        assertEquals("approval_required", outcome.str("status"))
        val pid = outcome.str("pendingId")!!
        try {
            rpc(k, "approval.respond", J.obj().apply {
                put("sessionId", sid); put("pendingId", pid); put("decision", "allow_once")
            })
            jfail("越界写入未被拒绝")
        } catch (e: QyraException) {
            assertEquals("policy.write_out_of_bounds", e.code)
            assertNotNull(e.extra["executed"])
        }
        val results = k.bus.snapshotFrames(sid).filter { it.payload.str("type") == "tool.result" }
        assertEquals("tool.result 必须恰好 1 条", 1, results.size)
        assertEquals("failed", results.first().payload.obj("payload")!!.str("status"))
    }

    @Test
    fun `重启后 seq 不重置且不覆盖旧事件`() {
        val dir = tmp()
        val k1 = Kernel(dir).also { it.seedDemo() }
        val sid = k1.store.createSession("restart").str("id")!!
        repeat(3) { i ->
            k1.bus.append(sid, "item", null) { seq ->
                J.obj().apply { put("seq", seq); put("type", "message.delta"); put("payload", J.obj().apply { put("chunk", "n$i") }) }
            }
        }
        assertEquals(3L, k1.bus.lastSeq(sid))

        val k2 = Kernel(dir)
        k2.bus.restore(sid)
        assertEquals(3L, k2.bus.lastSeq(sid))
        val f = k2.bus.append(sid, "item", null) { seq ->
            J.obj().apply { put("seq", seq); put("type", "message.delta"); put("payload", J.obj().apply { put("chunk", "n3") }) }
        }
        assertEquals(4L, f.seq)
    }

    @Test
    fun `宿主上报产物根 与 降级主机写禁`() {
        val k = kernel()
        val remote = rpc(k, "host.upsert", J.obj().apply {
            put("label", "主机A"); put("baseUrl", "http://10.0.0.9:3080"); put("kind", "remote")
        }).obj("host")!!
        val rid = remote.str("id")!!
        // 强制降级
        val hosts = k.store.hosts()
        hosts.first { it.str("id") == rid }.put("state", "degraded")
        k.store.saveHosts(hosts)
        val sid = k.store.createSession("remote", hostId = rid).str("id")!!
        try {
            rpc(k, "tool.invoke", J.obj().apply {
                put("sessionId", sid); put("toolName", "fs.write")
                put("args", J.obj().apply { put("path", "a.txt"); put("content", "x") })
            })
            jfail("降级主机写入未被拒绝")
        } catch (e: QyraException) {
            assertEquals("biz.degraded_write_forbidden", e.code)
        }
    }

    @Test
    fun `内置 h_local 幂等 不可被改名`() {
        val k = kernel()
        val before = k.hosts.get("h_local")!!.str("label")
        rpc(k, "host.upsert", J.obj().apply {
            put("id", "h_local"); put("label", "远程·不可达"); put("kind", "local")
        })
        assertEquals(before, k.hosts.get("h_local")!!.str("label"))
    }
}
