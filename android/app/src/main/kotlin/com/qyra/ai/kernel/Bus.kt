package com.qyra.ai.kernel

import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue

/**
 * 会话事件总线。
 *
 * 三条硬规则（改这里之前先看 docs/contract.md §4.2）：
 * 1. 每会话 seq 单调、无空洞、从 1 开始；**先落 events.jsonl 再投递**。
 * 2. replay(from) 只回 seq > from；环形缓冲覆盖近期，更早的回落 JSONL 扫描。
 * 3. open 帧不属于总线（不带 id:），由 HTTP 层现场生成。
 */
class EventBus(private val root: File) {

    class Frame(
        val seq: Long,
        val sessionId: String,
        val turnId: String?,
        val type: String,
        val payload: J.O,
        val at: String
    ) {
        fun json(): J.O = J.obj().apply {
            put("seq", seq)
            put("sessionId", sessionId)
            put("turnId", turnId)
            put("type", type)
            put("payload", payload)
            put("at", at)
        }
    }

    class Subscriber(val sessionId: String, val queue: LinkedBlockingQueue<String> = LinkedBlockingQueue(4096))

    private class State {
        var lastSeq: Long = 0
        val ring = ArrayDeque<Frame>()
    }

    private val states = HashMap<String, State>()
    private val subs = CopyOnWriteArrayList<Subscriber>()

    private fun state(sessionId: String): State = synchronized(states) {
        states.getOrPut(sessionId) { State() }
    }

    private fun file(sessionId: String): File {
        val dir = File(root, "sessions/$sessionId")
        dir.mkdirs()
        return File(dir, "events.jsonl")
    }

    /** 启动时按 events.jsonl 回填 lastSeq —— 否则重启后 seq 归零并覆盖旧事件。 */
    fun restore(sessionId: String) {
        val f = file(sessionId)
        if (!f.exists()) return
        var max = 0L
        f.forEachLine { line ->
            if (line.isNotBlank()) {
                val o = J.tryParse(line)?.asO()
                val s = o?.long("seq", 0) ?: 0
                if (s > max) max = s
            }
        }
        val st = state(sessionId)
        synchronized(st) { if (max > st.lastSeq) st.lastSeq = max }
    }

    fun append(sessionId: String, type: String, turnId: String? = null, factory: (Long) -> J.O): Frame {
        val st = state(sessionId)
        val frame = synchronized(st) {
            val seq = st.lastSeq + 1
            val payload = factory(seq)
            val f = Frame(seq, sessionId, turnId, type, payload, Instant.now().toString())
            // 1) 先落盘
            FileOutputStream(file(sessionId), true).use { out ->
                out.write((f.json().toJson() + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            }
            st.lastSeq = seq
            st.ring.addLast(f)
            while (st.ring.size > RING) st.ring.removeFirst()
            f
        }
        // 2) 再投递
        val line = frame.json().toJson()
        for (s in subs) if (s.sessionId == sessionId) s.queue.offer(line)
        return frame
    }

    fun replay(sessionId: String, from: Long): List<String> {
        val st = state(sessionId)
        synchronized(st) {
            if (st.ring.isNotEmpty() && st.ring.first().seq <= from + 1) {
                return st.ring.filter { it.seq > from }.map { it.json().toJson() }
            }
        }
        val f = file(sessionId)
        if (!f.exists()) return emptyList()
        val out = ArrayList<String>()
        f.forEachLine { line ->
            if (line.isNotBlank()) {
                val o = J.tryParse(line)?.asO()
                if ((o?.long("seq", 0) ?: 0) > from) out.add(line)
            }
        }
        return out
    }

    fun lastSeq(sessionId: String): Long = synchronized(state(sessionId)) { state(sessionId).lastSeq }

    fun subscribe(sessionId: String): Subscriber {
        val s = Subscriber(sessionId)
        subs.add(s)
        return s
    }

    fun unsubscribe(s: Subscriber) {
        subs.remove(s)
    }

    fun closeSession(sessionId: String) {
        for (s in subs) if (s.sessionId == sessionId) s.queue.offer("__closed__")
        synchronized(states) { states.remove(sessionId) }
    }

    fun snapshotFrames(sessionId: String): List<Frame> = synchronized(state(sessionId)) {
        state(sessionId).ring.toList()
    }

    companion object {
        const val RING = 2000
    }
}
