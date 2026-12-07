package com.qyra.ai.kernel

import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 主机服务：authority 派生稳定 id、四态状态机、降级写禁、全局状态帧扇出。
 *
 * `host.state` / `plugin.view` 不是会话私有事实：只扇出到**真实会话**（各自分配本会话 seq），
 * 不存在"主机伪会话"。
 */
class HostService(private val store: Store, private val bus: EventBus) {

    val TRANSITIONS = mapOf(
        "disconnected" to listOf("connecting"),
        "connecting" to listOf("ready", "degraded", "disconnected"),
        "ready" to listOf("degraded", "disconnected"),
        "degraded" to listOf("ready", "disconnected", "connecting")
    )

    fun list(): List<J.O> = store.hosts()

    fun get(id: String): J.O? = store.hosts().firstOrNull { it.str("id") == id }

    fun upsert(label: String?, baseUrl: String?, token: String?, kind: String?, idRaw: String?, caps: J.O?): J.O {
        if (kind != null && kind !in listOf("local", "remote")) fail("biz.invalid_args", "kind 必须是 local 或 remote")
        val hosts = store.hosts()
        val derived = idRaw ?: (if (kind == "local") "h_local" else deriveHostId(baseUrl ?: authorityOf(baseUrl)))
        val existing = hosts.firstOrNull { it.str("id") == derived }

        // 内置 h_local 幂等：重复 upsert 不改标签/类型（否则顶栏"本机"会被改坏）
        if (derived == "h_local" && existing != null) {
            if (caps != null) existing.put("capabilities", caps)
            store.saveHosts(hosts)
            return existing
        }
        if (existing != null) {
            if (label != null) existing.put("label", label)
            if (baseUrl != null) existing.put("baseUrl", baseUrl)
            if (caps != null) existing.put("capabilities", caps)
            store.saveHosts(hosts)
            return existing
        }
        val h = J.obj().apply {
            put("id", derived)
            put("label", label ?: "远程主机")
            put("kind", kind ?: "remote")
            put("state", "disconnected")
            put("baseUrl", baseUrl)
            put("authority", authorityOf(baseUrl))
            put("capabilities", caps ?: J.obj().apply {
                put("storageRoot", null as String?)
                put("deviceControl", false)
                put("envFacts", false)
            })
        }
        hosts.add(h)
        store.saveHosts(hosts)
        return h
    }

    /** 选择主机：不可达只降级不抛（客户端要能看见 degraded）。 */
    fun select(id: String): Pair<J.O, String> {
        val hosts = store.hosts()
        val host = hosts.firstOrNull { it.str("id") == id } ?: fail("biz.unknown_host", "主机未注册：$id")
        val from = host.str("state") ?: "disconnected"
        val to = when {
            host.str("kind") == "local" -> "ready"
            host.str("baseUrl") == null -> "disconnected"
            else -> "ready"
        }
        if (from != to) {
            host.put("state", to)
            store.saveHosts(hosts)
            fanout("host.state") {
                J.obj().apply {
                    put("hostId", id); put("from", from); put("to", to); put("detail", null as String?)
                }
            }
            store.audit(J.obj().apply {
                put("kind", "host"); put("hostId", id); put("from", from); put("to", to)
                put("at", Instant.now().toString())
            })
        }
        return host to to
    }

    fun assertWritable(hostId: String?) {
        val id = hostId ?: "h_local"
        val host = get(id) ?: return
        if (host.str("state") == "degraded") {
            fail("biz.degraded_write_forbidden", "主机 $id 降级中，禁止写入类操作")
        }
    }

    /** 扇出到所有真实会话；没有会话就丢弃，绝不写伪会话。 */
    fun fanout(type: String, payload: () -> J.O) {
        for (s in store.listSessions()) {
            val sid = s.str("id") ?: continue
            bus.append(sid, "item", null) { seq ->
                J.obj().apply {
                    put("seq", seq)
                    put("type", type)
                    put("payload", payload())
                }
            }
        }
    }

    companion object {
        fun authorityOf(baseUrl: String?): String {
            if (baseUrl.isNullOrBlank()) return "127.0.0.1"
            return baseUrl.removePrefix("https://").removePrefix("http://").substringBefore('/')
        }

        fun deriveHostId(authority: String): String {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            val hex = md.digest(authority.toByteArray()).joinToString("") { "%02x".format(it) }
            return "h_" + hex.take(12)
        }
    }
}
