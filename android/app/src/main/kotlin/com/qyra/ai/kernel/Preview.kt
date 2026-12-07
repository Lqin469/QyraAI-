package com.qyra.ai.kernel

import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 开发直显状态机。
 *
 * `phase` 只有 4 条合法边（IDLE→GENERATING_UI→AWAITING_CONFIRM→DEVELOPING_BACKEND→IDLE，
 * 外加 AWAITING_CONFIRM→GENERATING_UI 表示"直接改 UI 不改变阶段语义"）；
 * `mode` 表达**触摸事件归属**，不是视图开关。
 */
object PreviewEdges {
    val PHASES = listOf("IDLE", "GENERATING_UI", "AWAITING_CONFIRM", "DEVELOPING_BACKEND")
    val MODES = listOf("INTERACT", "PICK", "DRAW")
    val EDGES: Map<String, List<String>> = linkedMapOf(
        "IDLE" to listOf("GENERATING_UI"),
        "GENERATING_UI" to listOf("AWAITING_CONFIRM"),
        "AWAITING_CONFIRM" to listOf("DEVELOPING_BACKEND", "GENERATING_UI"),
        "DEVELOPING_BACKEND" to listOf("IDLE")
    )
}

class PreviewService(
    private val store: Store,
    private val bus: EventBus,
    private val workspace: File,
    private val pollMs: Long = 250,
    private val debounceMs: Long = 150
) {
    private class Watch(
        val sessionId: String,
        var rel: String,
        var lastKey: String? = null,
        var candidateKey: String? = null,
        var lastEmitAt: Long = 0,
        var lastEmitKey: String? = null
    )

    private val watches = HashMap<String, Watch>()
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        thread = Thread({
            while (running.get()) {
                try {
                    tick()
                } catch (e: Exception) {
                    // 监听失败不拖垮内核
                }
                try {
                    Thread.sleep(pollMs)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }, "qyra-preview-watch").apply { isDaemon = true }
        thread?.start()
    }

    fun stop() {
        running.set(false)
        thread?.interrupt()
    }

    private fun tick() {
        val snapshot: List<Watch> = synchronized(watches) { watches.values.toList() }
        for (w in snapshot) {
            val f = File(workspace, w.rel)
            if (!f.exists()) continue
            val key = "${f.lastModified()}:${f.length()}"
            synchronized(w) {
                if (key != w.lastKey) {
                    if (key == w.candidateKey) {
                        // 双次确认：连续两次读到相同的 (mtime,size) 才认为写完
                        w.lastKey = key
                        w.candidateKey = null
                        val now = System.currentTimeMillis()
                        if (w.lastEmitKey != key && now - w.lastEmitAt >= debounceMs) {
                            w.lastEmitAt = now
                            w.lastEmitKey = key
                            emitRefresh(w.sessionId, w.rel, "watcher")
                        }
                    } else {
                        w.candidateKey = key
                    }
                }
            }
        }
    }

    fun emitRefresh(sessionId: String, rel: String, reason: String) {
        bus.append(sessionId, "item", null) { seq ->
            J.obj().apply {
                put("seq", seq)
                put("type", "preview.refresh")
                put("payload", J.obj().apply {
                    put("path", rel)
                    put("entry", rel)
                    put("reason", reason)
                    put("merged", true)
                })
            }
        }
    }

    fun get(sessionId: String): J.O {
        val s = store.getSession(sessionId) ?: fail("biz.not_found", "会话不存在：$sessionId")
        return s.obj("preview") ?: store.defaultPreview()
    }

    fun setPhase(sessionId: String, to: String, reason: String?): J.O {
        val s = store.getSession(sessionId) ?: fail("biz.not_found", "会话不存在：$sessionId")
        val preview = s.obj("preview") ?: store.defaultPreview()
        val from = preview.str("phase") ?: "IDLE"
        if (to !in PreviewEdges.PHASES) fail("biz.invalid_args", "未知阶段：$to")
        if (from == to) {
            preview.put("updatedAt", Instant.now().toString())
            s.put("preview", preview)
            store.saveSession(s)
            return preview
        }
        val allowed = PreviewEdges.EDGES[from] ?: emptyList()
        if (to !in allowed) {
            fail(
                "policy.invalid_phase_transition",
                "预览阶段不可从 $from 迁移到 $to",
                "from" to J.S(from), "to" to J.S(to)
            )
        }
        preview.put("phase", to)
        preview.put("updatedAt", Instant.now().toString())
        s.put("preview", preview)
        store.saveSession(s)
        bus.append(sessionId, "item", null) { seq ->
            J.obj().apply {
                put("seq", seq)
                put("type", "preview.phase")
                put("payload", J.obj().apply {
                    put("from", from); put("to", to); put("reason", reason)
                })
            }
        }
        store.audit(J.obj().apply {
            put("kind", "phase"); put("sessionId", sessionId)
            put("from", from); put("to", to); put("at", Instant.now().toString())
        })
        return preview
    }

    fun setMode(sessionId: String, mode: String): J.O {
        if (mode !in PreviewEdges.MODES) fail("biz.invalid_mode", "预览模式不合法：$mode")
        val s = store.getSession(sessionId) ?: fail("biz.not_found", "会话不存在：$sessionId")
        val preview = s.obj("preview") ?: store.defaultPreview()
        val from = preview.str("mode") ?: "INTERACT"
        preview.put("mode", mode)
        preview.put("updatedAt", Instant.now().toString())
        s.put("preview", preview)
        store.saveSession(s)
        bus.append(sessionId, "item", null) { seq ->
            J.obj().apply {
                put("seq", seq)
                put("type", "preview.mode")
                put("payload", J.obj().apply { put("from", from); put("to", mode) })
            }
        }
        return preview
    }

    fun open(sessionId: String, relRaw: String): J.O {
        val s = store.getSession(sessionId) ?: fail("biz.not_found", "会话不存在：$sessionId")
        val abs = PathGate.resolve(relRaw, workspace)
        val rel = abs.relativeTo(workspace.canonicalFile).path.replace(File.separatorChar, '/')
        val preview = s.obj("preview") ?: store.defaultPreview()
        preview.put("entry", rel)
        preview.put("updatedAt", Instant.now().toString())
        s.put("preview", preview)
        store.saveSession(s)
        synchronized(watches) {
            watches[sessionId] = Watch(sessionId, rel)
        }
        return preview
    }

    fun entryOf(sessionId: String): String? = get(sessionId).str("entry")

    fun workspaceDir(): File = workspace
}
