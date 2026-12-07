package com.qyra.ai.kernel

import java.io.File
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 内核装配与回合编排。
 *
 * 一次回合：用户消息 → 助手流式 → 工具调用（决策/审批）→ 执行 → 产物 → 预览刷新 → end。
 * 工具终态不变量：每个 tool.call 恰好 1 条 tool.result（ok/failed/denied），失败也要发。
 */
class Kernel(val root: File) {

    val store = Store(root)
    val bus = EventBus(root)
    val registry = ToolRegistry()
    val approvals = ApprovalEngine(store, bus)
    val artifacts = ArtifactStore(store, bus)
    val preview = PreviewService(store, bus, store.workspaceRoot())
    val hosts = HostService(store, bus)
    val plugins = PluginService(store, bus, hosts)

    private val continuations = ConcurrentHashMap<String, (Boolean) -> Unit>()
    private val callSeq = AtomicInteger(0)
    private val turnSeq = AtomicInteger(0)
    private val msgSeq = AtomicInteger(0)

    init {
        BuiltinTools.install(registry)
        preview.start()
        for (s in store.listSessions()) s.str("id")?.let { bus.restore(it) }
    }

    // ---------------- 能力探测 ----------------

    fun health(): J.O {
        val hs = hosts.list()
        return J.obj().apply {
            put("ok", true)
            put("value", J.obj().apply {
                put("kernel", KERNEL_VERSION)
                put("contract", CONTRACT)
                put("uptimeMs", System.currentTimeMillis() - startedAt)
                put("engine", J.obj().apply { put("kind", "mock"); put("ready", true) })
                put("hosts", J.obj().apply {
                    put("ready", hs.count { it.str("state") == "ready" })
                    put("degraded", hs.count { it.str("state") == "degraded" })
                    put("disconnected", hs.count { it.str("state") == "disconnected" })
                })
            })
        }
    }

    fun capabilities(): J.O {
        val tools = J.arr()
        registry.list().forEach { tools.add(it.json()) }
        val (contributions, views) = plugins.snapshot()
        val hostArr = J.arr()
        hosts.list().forEach { hostArr.add(it) }
        return J.obj().apply {
            put("ok", true)
            put("value", J.obj().apply {
                put("envelope", J.obj().apply {
                    put("contract", CONTRACT)
                    put("kernel", KERNEL_VERSION)
                    put("generatedAt", Instant.now().toString())
                })
                put("tools", tools)
                put("views", views)
                put("contributions", contributions)
                put("hosts", hostArr)
                put("features", J.obj().apply {
                    put("modes", J.strings(listOf("DENY", "PLAN", "ASK", "AUTO")))
                    put("capabilities", J.strings(Policy.CAPABILITIES))
                    put("itemTypes", J.strings(ITEM_TYPES))
                    put("events", J.obj().apply {
                        put("transport", "sse")
                        put("frames", J.strings(listOf("open", "item", "end", "cancel", "error")))
                        put("resume", "Last-Event-ID")
                        put("heartbeatMs", 15000)
                    })
                    put("preview", J.obj().apply {
                        put("phases", J.strings(PreviewEdges.PHASES))
                        put("modes", J.strings(PreviewEdges.MODES))
                        val edges = J.arr()
                        PreviewEdges.EDGES.forEach { (from, to) ->
                            edges.add(J.obj().apply { put("from", from); put("to", J.strings(to)) })
                        }
                        put("edges", edges)
                        put("refresh", J.obj().apply {
                            put("strategy", "double-confirm"); put("pollMs", 250); put("debounceMs", 150)
                        })
                    })
                    put("approval", J.obj().apply {
                        put("patterns", true); put("timeoutMs", 120000); put("rememberable", true)
                        put("decisions", J.strings(listOf("allow_once", "allow_prefix", "deny")))
                    })
                    put("hosts", J.obj().apply {
                        put("states", J.strings(listOf("disconnected", "connecting", "ready", "degraded")))
                        put("transitions", J.obj().apply {
                            hosts.TRANSITIONS.forEach { (k, v) -> put(k, J.strings(v)) }
                        })
                    })
                    put("plugins", J.obj().apply {
                        put("contributionKinds", J.strings(listOf("view", "panel", "action", "settings")))
                    })
                    put("audit", J.obj().apply {
                        put("kinds", J.strings(listOf("decision", "invoke", "approval", "artifact", "phase", "mode", "host", "plugin", "env")))
                    })
                    put("limits", J.obj().apply {
                        put("maxRpcBytes", 8388608); put("maxArtifactBytes", 268435456)
                        put("eventBuffer", 2000); put("maxProjectNameLength", 64)
                    })
                    put("engine", J.obj().apply { put("kind", "mock"); put("ready", true) })
                })
            })
        }
    }

    // ---------------- 工具调用 ----------------

    private fun toolContext(sessionId: String): ToolContext {
        val s = store.getSession(sessionId) ?: fail("biz.not_found", "会话不存在：$sessionId")
        return ToolContext(sessionId, store.workspaceRoot(), store, artifacts, s.str("boundRel"))
    }

    /** 执行工具并**必定**发一条 tool.result；失败时先发帧再抛。 */
    fun executeTool(
        sessionId: String,
        d: ToolDescriptor,
        args: J.O,
        callId: String,
        turnId: String?
    ): J.O {
        val started = System.currentTimeMillis()
        val ctx = toolContext(sessionId)
        return try {
            // 闸门与 handler 同层（D1：否则批准后闸门失败会丢终态）
            val guarded = if ("shell.exec" == d.name) {
                PathGate.guardCommand(args, ctx.workspace)
                PathGate.guard(args, ctx.workspace)
            } else {
                PathGate.guard(args, ctx.workspace)
            }
            val result = d.handler(guarded, ctx)
            bus.append(sessionId, "item", turnId) { seq ->
                J.obj().apply {
                    put("seq", seq); put("type", "tool.result")
                    put("payload", J.obj().apply {
                        put("callId", callId); put("status", "ok")
                        put("summary", "${d.name} 完成")
                        put("durationMs", System.currentTimeMillis() - started)
                    })
                }
            }
            store.audit(J.obj().apply {
                put("kind", "invoke"); put("sessionId", sessionId); put("toolName", d.name)
                put("callId", callId); put("status", "ok"); put("at", Instant.now().toString())
            })
            result
        } catch (e: QyraException) {
            bus.append(sessionId, "item", turnId) { seq ->
                J.obj().apply {
                    put("seq", seq); put("type", "tool.result")
                    put("payload", J.obj().apply {
                        put("callId", callId); put("status", "failed")
                        put("summary", e.message ?: e.code)
                        put("errorCode", e.code)
                        put("durationMs", System.currentTimeMillis() - started)
                    })
                }
            }
            store.audit(J.obj().apply {
                put("kind", "invoke"); put("sessionId", sessionId); put("toolName", d.name)
                put("callId", callId); put("status", "failed"); put("errorCode", e.code)
                put("at", Instant.now().toString())
            })
            throw e
        } catch (e: Exception) {
            bus.append(sessionId, "item", turnId) { seq ->
                J.obj().apply {
                    put("seq", seq); put("type", "tool.result")
                    put("payload", J.obj().apply {
                        put("callId", callId); put("status", "failed")
                        put("summary", e.message ?: "执行异常"); put("errorCode", "biz.internal")
                        put("durationMs", System.currentTimeMillis() - started)
                    })
                }
            }
            throw QyraException("biz.internal", e.message ?: "执行异常")
        }
    }

    fun invokeTool(sessionId: String, toolName: String, argsRaw: J.O, turnId: String?): J.O {
        val s = store.getSession(sessionId) ?: fail("biz.not_found", "会话不存在：$sessionId")
        val d = registry.get(toolName) ?: fail("biz.unknown_tool", "工具未注册：$toolName")
        val mode = Mode.parse(s.str("mode"))
        val cls = Policy.classify(d.capabilities.toSet())
        if (cls != ToolClass.READ) hosts.assertWritable(s.str("hostId"))

        var decision = Policy.decide(mode, cls, d.permissionPolicy)
        if (decision.decision == "ASK" && approvals.isRemembered(d.name, argsRaw)) {
            decision = Policy.D("ALLOW", null)
        }
        val callId = "c_" + callSeq.incrementAndGet()
        val argsPreview = previewOf(argsRaw)

        if (decision.decision == "DENY") {
            emitToolCall(sessionId, turnId, callId, d, argsPreview, "DENY", null)
            bus.append(sessionId, "item", turnId) { seq ->
                J.obj().apply {
                    put("seq", seq); put("type", "tool.result")
                    put("payload", J.obj().apply {
                        put("callId", callId); put("status", "denied")
                        put("summary", Codes.text(decision.code!!)); put("errorCode", decision.code)
                        put("durationMs", 0)
                    })
                }
            }
            store.audit(J.obj().apply {
                put("kind", "decision"); put("sessionId", sessionId); put("toolName", d.name)
                put("mode", mode.name); put("decision", "DENY"); put("code", decision.code)
                put("at", Instant.now().toString())
            })
            fail(decision.code!!, null, "callId" to J.S(callId), "decision" to J.S("DENY"))
        }

        if (decision.decision == "ASK") {
            val pending = approvals.create(sessionId, callId, d.name, argsRaw, d.capabilities)
            emitToolCall(sessionId, turnId, callId, d, argsPreview, "ASK", pending.id)
            bus.append(sessionId, "item", turnId) { seq ->
                J.obj().apply {
                    put("seq", seq); put("type", "approval.requested")
                    put("payload", pending.json())
                }
            }
            store.audit(J.obj().apply {
                put("kind", "approval"); put("sessionId", sessionId); put("toolName", d.name)
                put("pendingId", pending.id); put("decision", "ASK")
                put("at", Instant.now().toString())
            })
            return J.obj().apply {
                put("status", "approval_required")
                put("callId", callId)
                put("pendingId", pending.id)
                put("decision", "ASK")
                put("decisionCode", "policy.approval_required")
            }
        }

        emitToolCall(sessionId, turnId, callId, d, argsPreview, "ALLOW", null)
        store.audit(J.obj().apply {
            put("kind", "decision"); put("sessionId", sessionId); put("toolName", d.name)
            put("mode", mode.name); put("decision", "ALLOW")
            put("at", Instant.now().toString())
        })
        val result = executeTool(sessionId, d, argsRaw, callId, turnId)
        return J.obj().apply {
            put("status", "ok")
            put("callId", callId)
            put("decision", "ALLOW")
            put("result", result)
        }
    }

    private fun emitToolCall(
        sessionId: String,
        turnId: String?,
        callId: String,
        d: ToolDescriptor,
        argsPreview: String,
        decision: String,
        pendingId: String?
    ) {
        bus.append(sessionId, "item", turnId) { seq ->
            J.obj().apply {
                put("seq", seq)
                put("type", "tool.call")
                put("payload", J.obj().apply {
                    put("callId", callId)
                    put("toolName", d.name)
                    put("capabilities", J.strings(d.capabilities))
                    put("decision", decision)
                    put("pendingId", pendingId)
                    put("argsPreview", argsPreview)
                    put("startedAt", Instant.now().toString())
                })
            }
        }
    }

    // ---------------- 审批 ----------------

    fun respondApproval(sessionId: String, pendingId: String, decision: String): J.O {
        if (decision !in listOf("allow_once", "allow_prefix", "deny")) {
            fail("biz.invalid_args", "decision 必须是 allow_once / allow_prefix / deny")
        }
        val p = approvals.take(sessionId, pendingId)
        bus.append(sessionId, "item", null) { seq ->
            J.obj().apply {
                put("seq", seq); put("type", "approval.resolved")
                put("payload", J.obj().apply {
                    put("pendingId", pendingId); put("decision", decision); put("by", "user")
                })
            }
        }
        store.audit(J.obj().apply {
            put("kind", "approval"); put("sessionId", sessionId); put("pendingId", pendingId)
            put("decision", decision); put("at", Instant.now().toString())
        })

        if (decision == "deny") {
            bus.append(sessionId, "item", null) { seq ->
                J.obj().apply {
                    put("seq", seq); put("type", "tool.result")
                    put("payload", J.obj().apply {
                        put("callId", p.callId); put("status", "denied")
                        put("summary", "你拒绝了本次调用"); put("errorCode", "policy.denied_by_user")
                        put("durationMs", 0)
                    })
                }
            }
            continuations.remove(pendingId)?.invoke(false)
            return J.obj().apply {
                put("pendingId", pendingId); put("decision", decision); put("resumed", true)
            }
        }

        if (decision == "allow_prefix") approvals.remember(p.toolName, p.args)

        val d = registry.get(p.toolName) ?: fail("biz.unknown_tool", "工具已卸载：${p.toolName}")
        return try {
            val result = executeTool(sessionId, d, p.args, p.callId, null)
            continuations.remove(pendingId)?.invoke(true)
            J.obj().apply {
                put("pendingId", pendingId); put("decision", decision); put("resumed", true)
                put("executed", J.obj().apply { put("status", "ok"); put("value", result) })
            }
        } catch (e: QyraException) {
            continuations.remove(pendingId)?.invoke(false)
            throw QyraException(
                e.code, e.message,
                linkedMapOf(
                    "pendingId" to J.S(pendingId),
                    "decision" to J.S(decision),
                    "executed" to J.obj().apply { put("status", "failed"); put("errorCode", e.code) }
                )
            )
        }
    }

    // ---------------- 回合 ----------------

    fun startTurn(sessionId: String, text: String): J.O {
        val s = store.getSession(sessionId) ?: fail("biz.not_found", "会话不存在：$sessionId")
        if (text.isBlank()) fail("biz.invalid_args", "text 不能为空")
        hosts.assertWritable(s.str("hostId"))
        val turnId = "t_" + turnSeq.incrementAndGet()

        val userMsg = J.obj().apply {
            put("id", "m_" + msgSeq.incrementAndGet()); put("role", "user")
            put("text", text); put("at", Instant.now().toString())
        }
        store.appendMessage(sessionId, userMsg)
        bus.append(sessionId, "item", turnId) { seq ->
            J.obj().apply {
                put("seq", seq); put("type", "message.created")
                put("payload", J.obj().apply {
                    put("messageId", userMsg.str("id")); put("role", "user"); put("text", text)
                    put("at", userMsg.str("at"))
                })
            }
        }
        s.put("status", "running")
        store.saveSession(s)

        val acceptedSeq = bus.lastSeq(sessionId)
        Thread({ runTurn(sessionId, turnId, text) }, "qyra-turn-$turnId").apply { isDaemon = true }.start()

        return J.obj().apply { put("turnId", turnId); put("acceptedSeq", acceptedSeq) }
    }

    private fun runTurn(sessionId: String, turnId: String, text: String) {
        val asstId = "m_" + msgSeq.incrementAndGet()
        var phaseStarted = false
        try {
            val chunks = scriptChunks(text)
            bus.append(sessionId, "item", turnId) { seq ->
                J.obj().apply {
                    put("seq", seq); put("type", "message.created")
                    put("payload", J.obj().apply {
                        put("messageId", asstId); put("role", "assistant"); put("text", "")
                        put("at", Instant.now().toString())
                    })
                }
            }
            if (preview.get(sessionId).str("phase") == "IDLE") {
                preview.setPhase(sessionId, "GENERATING_UI", "turn")
                phaseStarted = true
            }

            var revision = 0
            val sb = StringBuilder()
            for (chunk in chunks) {
                sb.append(chunk)
                revision++
                bus.append(sessionId, "item", turnId) { seq ->
                    J.obj().apply {
                        put("seq", seq); put("type", "message.delta")
                        put("payload", J.obj().apply {
                            put("messageId", asstId); put("chunk", chunk); put("revision", revision)
                        })
                    }
                }
                Thread.sleep(45)
            }
            store.appendMessage(sessionId, J.obj().apply {
                put("id", asstId); put("role", "assistant"); put("text", sb.toString())
                put("at", Instant.now().toString())
            })

            // 工具调用：默认改 demo/index.html；含"点/tap"走设备控制
            val (toolName, args) = if (text.contains("点") || text.contains("tap")) {
                "device.tap" to J.obj().apply { put("x", 120); put("y", 640) }
            } else {
                "fs.write" to J.obj().apply {
                    put("path", "demo/index.html")
                    put("content", DEMO_PAGE_V2)
                }
            }

            val outcome = invokeTool(sessionId, toolName, args, turnId)
            when (outcome.str("status")) {
                "approval_required" -> {
                    val pid = outcome.str("pendingId")!!
                    continuations[pid] = { ok -> finishTurn(sessionId, turnId, asstId, revision, ok, phaseStarted) }
                }
                "ok" -> finishTurn(sessionId, turnId, asstId, revision, true, phaseStarted)
                else -> finishTurn(sessionId, turnId, asstId, revision, false, phaseStarted)
            }
        } catch (e: QyraException) {
            bus.append(sessionId, "item", turnId) { seq ->
                J.obj().apply {
                    put("seq", seq); put("type", "error")
                    put("payload", J.obj().apply {
                        put("code", e.code); put("message", e.message ?: ""); put("retryable", Codes.retryable(e.code))
                    })
                }
            }
            finishTurn(sessionId, turnId, asstId, 0, false, phaseStarted)
        } catch (e: Exception) {
            finishTurn(sessionId, turnId, asstId, 0, false, phaseStarted)
        }
    }

    private fun finishTurn(sessionId: String, turnId: String, asstId: String, revision: Int, ok: Boolean, phaseStarted: Boolean) {
        bus.append(sessionId, "item", turnId) { seq ->
            J.obj().apply {
                put("seq", seq); put("type", "message.completed")
                put("payload", J.obj().apply {
                    put("messageId", asstId); put("revision", revision)
                })
            }
        }
        if (ok && phaseStarted) {
            try {
                if (preview.get(sessionId).str("phase") == "GENERATING_UI") {
                    preview.setPhase(sessionId, "AWAITING_CONFIRM", "turn-done")
                }
            } catch (e: Exception) {
                // 阶段冲突不阻塞回合收尾
            }
        }
        bus.append(sessionId, "end", turnId) { seq ->
            J.obj().apply {
                put("seq", seq)
                put("payload", J.obj().apply {
                    put("turnId", turnId); put("reason", if (ok) "done" else "denied")
                })
            }
        }
        store.getSession(sessionId)?.let {
            it.put("status", "idle")
            store.saveSession(it)
        }
    }

    private fun scriptChunks(text: String): List<String> {
        val plan = if (text.contains("点") || text.contains("tap")) {
            "我先确认宿主是否提供设备控制能力。"
        } else {
            "我先看一下 demo/index.html 的结构，然后把按钮主色改成品牌色。"
        }
        return chunk(plan) + chunk("这一步需要写入工作区文件，按当前模式会先请求你的许可。")
    }

    private fun chunk(s: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < s.length) {
            val step = 6 + (i % 5)
            out.add(s.substring(i, minOf(s.length, i + step)))
            i += step
        }
        return out
    }

    private fun previewOf(args: J.O): String {
        val o = J.obj()
        for ((k, v) in args.map) {
            when {
                k == "content" -> o.put(k, "…（${(v as? J.S)?.v?.length ?: 0} 字符）")
                k == "contentBase64" -> o.put(k, "…（base64 已省略）")
                else -> o.put(k, v)
            }
        }
        return o.toJson()
    }

    // ---------------- 导出与演示种子 ----------------

    fun exportSession(sessionId: String): J.O {
        val s = store.getSession(sessionId) ?: fail("biz.not_found", "会话不存在：$sessionId")
        val frames = bus.snapshotFrames(sessionId).map { it.json() as J }
        val arr = J.A(frames.toMutableList())
        val arts = J.arr()
        store.listArtifacts(sessionId = sessionId).forEach { arts.add(it) }
        return J.obj().apply {
            put("bundle", J.obj().apply {
                put("session", s); put("events", arr); put("artifacts", arts)
            })
        }
    }

    /** 演示种子：示例项目（灰主色）+ 示例会话 + 示例插件视图。 */
    fun seedDemo(): String {
        val dir = File(store.workspaceRoot(), "demo").apply { mkdirs() }
        val page = File(dir, "index.html")
        if (!page.exists()) page.writeText(DEMO_PAGE_V1, Charsets.UTF_8)

        plugins.register(
            "demo",
            J.A(mutableListOf(J.obj().apply {
                put("kind", "view"); put("id", "hello"); put("title", "示例视图卡")
            } as J)),
            J.A(mutableListOf(J.obj().apply {
                put("viewId", "demo.hello"); put("title", "示例视图卡")
                put("entry", "index.html")
                put("capabilities", J.arr())
                put("requiresApproval", false)
            } as J))
        )
        val viewDir = File(plugins.viewsRoot("demo"), "hello").apply { mkdirs() }
        val viewFile = File(viewDir, "index.html")
        if (!viewFile.exists()) viewFile.writeText(
            "<!doctype html><meta charset='utf-8'><style>body{font:14px system-ui;background:#0f1115;color:#e6e9ef;padding:16px}</style>" +
                "<h3>示例视图卡</h3><p>这张卡片由插件 <code>demo</code> 声明，资源来自插件声明根。</p>",
            Charsets.UTF_8
        )

        val existing = store.listSessions().firstOrNull { it.str("title") == "示例：改主色" }
        if (existing != null) return existing.str("id")!!

        val s = store.createSession("示例：改主色", mode = "ASK")
        val sid = s.str("id")!!
        if (store.workspaceRoot().let { File(it, "demo/index.html").exists() }) {
            preview.open(sid, "demo/index.html")
        }
        return sid
    }

    companion object {
        const val CONTRACT = "qyra-contract/1"
        const val KERNEL_VERSION = "qyra-android/1.0.0"
        private val startedAt = System.currentTimeMillis()

        val ITEM_TYPES = listOf(
            "message.created", "message.delta", "message.completed",
            "tool.call", "tool.result", "approval.requested", "approval.resolved",
            "artifact.created", "preview.phase", "preview.mode", "preview.refresh",
            "host.state", "plugin.view"
        )

        val DEMO_PAGE_V1 = """
<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>QyraAI Demo</title>
<style>
  :root{--brand:#6b7280}
  body{margin:0;font:15px/1.6 system-ui,-apple-system,"Segoe UI",sans-serif;background:#0f1115;color:#e6e9ef;
       min-height:100vh;display:flex;align-items:center;justify-content:center}
  .card{background:#171a21;border:1px solid #262b36;border-radius:16px;padding:28px;max-width:420px;width:calc(100% - 48px)}
  h1{font-size:20px;margin:0 0 8px}
  p{color:#9aa4b2;margin:0 0 20px}
  .btn{background:var(--brand);color:#fff;border:0;border-radius:10px;padding:12px 20px;font-size:15px;cursor:pointer}
  .btn:hover{filter:brightness(1.08)}
  .meta{margin-top:18px;font:12px ui-monospace,monospace;color:#6b7280}
</style>
</head>
<body>
  <div class="card">
    <h1>QyraAI 预览</h1>
    <p>这是 AI 正在改的页面。右侧三模式可以把"改这里"指给模型。</p>
    <button class="btn" id="cta">主按钮</button>
    <div class="meta">主色 #6b7280 · 等待 AI 修改</div>
  </div>
</body>
</html>
""".trimIndent()

        val DEMO_PAGE_V2 = """
<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>QyraAI Demo</title>
<style>
  :root{--brand:#2f6fed}
  body{margin:0;font:15px/1.6 system-ui,-apple-system,"Segoe UI",sans-serif;background:#0f1115;color:#e6e9ef;
       min-height:100vh;display:flex;align-items:center;justify-content:center}
  .card{background:#171a21;border:1px solid #262b36;border-radius:16px;padding:28px;max-width:420px;width:calc(100% - 48px)}
  h1{font-size:20px;margin:0 0 8px}
  p{color:#9aa4b2;margin:0 0 20px}
  .btn{background:var(--brand);color:#fff;border:0;border-radius:10px;padding:12px 20px;font-size:15px;cursor:pointer}
  .btn:hover{filter:brightness(1.08)}
  .meta{margin-top:18px;font:12px ui-monospace,monospace;color:#6b7280}
</style>
</head>
<body>
  <div class="card">
    <h1>QyraAI 预览</h1>
    <p>这是 AI 正在改的页面。右侧三模式可以把"改这里"指给模型。</p>
    <button class="btn" id="cta">主按钮</button>
    <div class="meta">主色 #2f6fed · 由 AI 修改</div>
  </div>
</body>
</html>
""".trimIndent()
    }
}
