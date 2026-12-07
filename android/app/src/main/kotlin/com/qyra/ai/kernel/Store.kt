package com.qyra.ai.kernel

import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/**
 * 文件仓库：会话 / 消息 / 产物索引 / 主机 / 插件 / 审计。
 * 写入一律 tmp + rename（原子）；JSONL 只追加。
 */
class Store(val root: File) {

    private val sessionsDir = File(root, "sessions").apply { mkdirs() }
    private val artifactsDir = File(root, "artifacts").apply { mkdirs() }
    private val hostsFile = File(root, "hosts.json")
    private val pluginsFile = File(root, "plugins.json")
    private val artifactsFile = File(root, "artifacts.json")
    private val auditFile = File(root, "audit.jsonl")
    private val idSeq = AtomicInteger(0)

    private fun newId(prefix: String): String =
        prefix + "_" + java.lang.Long.toString(System.currentTimeMillis(), 36) + (idSeq.incrementAndGet() % 100)

    // ---------------- 通用读写 ----------------

    fun readJson(f: File): J.O? = if (f.exists()) J.tryParse(f.readText(Charsets.UTF_8))?.asO() else null

    fun writeJson(f: File, v: J) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(v.toJson(), Charsets.UTF_8)
        if (f.exists()) f.delete()
        if (!tmp.renameTo(f)) {
            f.writeText(v.toJson(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    // ---------------- 会话 ----------------

    private fun sessionFile(id: String) = File(sessionsDir, "$id/session.json")
    private fun messagesFile(id: String) = File(sessionsDir, "$id/messages.json")

    fun createSession(title: String?, hostId: String = "h_local", boundRel: String? = null, mode: String = "ASK"): J.O {
        val id = newId("s")
        val now = Instant.now().toString()
        val s = J.obj().apply {
            put("id", id)
            put("title", title ?: "新会话")
            put("hostId", hostId)
            put("boundRel", boundRel)
            put("mode", mode)
            put("status", "idle")
            put("createdAt", now)
            put("updatedAt", now)
            put("preview", defaultPreview())
        }
        writeJson(sessionFile(id), s)
        writeJson(messagesFile(id), J.arr())
        return s
    }

    fun defaultPreview(): J.O = J.obj().apply {
        put("phase", "IDLE")
        put("mode", "INTERACT")
        put("entry", null as String?)
        put("updatedAt", Instant.now().toString())
    }

    fun listSessions(hostId: String? = null): List<J.O> {
        val out = ArrayList<J.O>()
        sessionsDir.listFiles()?.sortedBy { it.name }?.forEach { dir ->
            val s = readJson(File(dir, "session.json")) ?: return@forEach
            if (hostId == null || s.str("hostId") == hostId) out.add(lite(s))
        }
        out.sortByDescending { it.str("updatedAt") ?: "" }
        return out
    }

    fun lite(s: J.O): J.O = J.obj().apply {
        put("id", s.str("id"))
        put("title", s.str("title"))
        put("hostId", s.str("hostId"))
        put("mode", s.str("mode"))
        put("status", s.str("status"))
        put("updatedAt", s.str("updatedAt"))
        put("phase", s.obj("preview")?.str("phase"))
    }

    fun getSession(id: String): J.O? = readJson(sessionFile(id))

    fun saveSession(s: J.O) {
        s.put("updatedAt", Instant.now().toString())
        writeJson(sessionFile(id = s.str("id")!!), s)
    }

    fun deleteSession(id: String) {
        val dir = File(sessionsDir, id)
        if (dir.exists()) dir.deleteRecursively()
    }

    fun sessionExists(id: String): Boolean = sessionFile(id).exists()

    fun appendMessage(sessionId: String, msg: J.O) {
        val f = messagesFile(sessionId)
        val arr = (readJson(f)?.asA()) ?: J.arr()
        arr.add(msg)
        writeJson(f, J.A(arr.items.takeLast(500).toMutableList()))
    }

    fun messages(sessionId: String, tail: Int = 200): List<J.O> {
        val arr = readJson(messagesFile(sessionId))?.asA() ?: return emptyList()
        return arr.items.mapNotNull { it.asO() }.takeLast(tail)
    }

    fun replaceMessages(sessionId: String, list: List<J.O>) {
        writeJson(messagesFile(sessionId), J.A(list.map { it as J }.toMutableList()))
    }

    // ---------------- 产物 ----------------

    fun artifactsRoot(): File = artifactsDir

    fun artifactIndex(): MutableList<J.O> {
        val o = readJson(artifactsFile) ?: J.obj().apply { put("items", J.arr()) }
        val arr = (o.arr("items") ?: J.arr())
        return arr.items.mapNotNull { it.asO() }.toMutableList()
    }

    fun addArtifact(a: J.O) {
        val list = artifactIndex()
        list.add(a)
        writeJson(artifactsFile, J.obj().apply { put("items", J.A(list.map { it as J }.toMutableList())) })
    }

    fun updateArtifact(id: String, patch: (J.O) -> Unit): J.O? {
        val list = artifactIndex()
        val hit = list.firstOrNull { it.str("id") == id } ?: return null
        patch(hit)
        writeJson(artifactsFile, J.obj().apply { put("items", J.A(list.map { it as J }.toMutableList())) })
        return hit
    }

    fun listArtifacts(project: String? = null, sessionId: String? = null): List<J.O> =
        artifactIndex().filter {
            (project == null || it.str("project") == project) &&
                (sessionId == null || it.str("sessionId") == sessionId)
        }

    fun findArtifact(id: String): J.O? = artifactIndex().firstOrNull { it.str("id") == id }

    // ---------------- 主机 ----------------

    fun hosts(): MutableList<J.O> {
        val o = readJson(hostsFile)
        val arr = o?.arr("items")
        if (arr == null || arr.items.isEmpty()) {
            val local = defaultHost()
            val list = mutableListOf(local)
            writeJson(hostsFile, J.obj().apply { put("items", J.A(list.map { it as J }.toMutableList())) })
            return list
        }
        return arr.items.mapNotNull { it.asO() }.toMutableList()
    }

    fun defaultHost(): J.O = J.obj().apply {
        put("id", "h_local")
        put("label", "本机")
        put("kind", "local")
        put("state", "ready")
        put("baseUrl", null as String?)
        put("authority", "127.0.0.1")
        put("capabilities", J.obj().apply {
            put("storageRoot", null as String?)
            put("deviceControl", false)
            put("envFacts", false)
        })
    }

    fun saveHosts(list: List<J.O>) {
        writeJson(hostsFile, J.obj().apply { put("items", J.A(list.map { it as J }.toMutableList())) })
    }

    // ---------------- 插件 ----------------

    fun plugins(): List<J.O> {
        val arr = readJson(pluginsFile)?.arr("items") ?: return emptyList()
        return arr.items.mapNotNull { it.asO() }
    }

    fun savePlugins(list: List<J.O>) {
        writeJson(pluginsFile, J.obj().apply { put("items", J.A(list.map { it as J }.toMutableList())) })
    }

    // ---------------- 审计 ----------------

    fun audit(entry: J.O) {
        auditFile.parentFile?.mkdirs()
        auditFile.appendText(entry.toJson() + "\n", Charsets.UTF_8)
    }

    fun auditList(sessionId: String?, kind: String?, limit: Int): List<J.O> {
        if (!auditFile.exists()) return emptyList()
        val out = ArrayList<J.O>()
        auditFile.forEachLine { line ->
            if (line.isNotBlank()) {
                val o = J.tryParse(line)?.asO() ?: return@forEachLine
                if (sessionId != null && o.str("sessionId") != sessionId) return@forEachLine
                if (kind != null && o.str("kind") != kind) return@forEachLine
                out.add(o)
            }
        }
        return out.takeLast(limit)
    }

    // ---------------- 工作区 ----------------

    fun workspaceRoot(): File = File(root, "workspace").apply { mkdirs() }
}
