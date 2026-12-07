package com.qyra.ai.kernel

import java.util.Base64

/**
 * RPC 分发：单入口 POST /v1/rpc，方法名自带命名空间。
 * 业务失败一律 HTTP 200 + result.ok:false；rpcId 原样回传。
 */
class Rpc(private val k: Kernel) {

    val METHOD_NAMES = listOf(
        "session.create", "session.list", "session.get", "session.delete", "session.export",
        "prompt.send", "mode.set",
        "tool.list", "tool.invoke",
        "approval.list", "approval.respond", "approval.revokePrefix", "approval.listPrefixes",
        "preview.get", "preview.open", "preview.setPhase", "preview.setMode",
        "artifact.list", "artifact.save", "artifact.archive",
        "host.list", "host.upsert", "host.select",
        "env.report", "plugin.register", "plugin.invoke", "audit.list"
    )

    fun handle(body: J.O): J.O {
        val rpcId = body.str("rpcId")
        val method = body.str("method")
            ?: return errorEnvelope(rpcId, QyraException("transport.bad_request", "缺少 method"))
        val args = body.obj("payload")?.obj("args") ?: J.obj()
        return try {
            val value = invoke(method, args)
            J.obj().apply {
                put("type", "server-response")
                put("rpcId", rpcId)
                put("result", J.obj().apply { put("ok", true); put("value", value) })
            }
        } catch (e: QyraException) {
            errorEnvelope(rpcId, e)
        } catch (e: Exception) {
            errorEnvelope(rpcId, QyraException("biz.internal", e.message ?: "内核内部错误"))
        }
    }

    private fun errorEnvelope(rpcId: String?, e: QyraException): J.O {
        val extra = LinkedHashMap<String, J?>()
        for ((key, v) in e.extra) extra[key] = v
        return J.obj().apply {
            put("type", "server-response")
            put("rpcId", rpcId)
            put("result", J.obj().apply {
                put("ok", false)
                put("error", Codes.error(e.code, e.message, extra))
            })
        }
    }

    fun invoke(method: String, a: J.O): J.O = when (method) {

        // ---------- 会话 ----------
        "session.create" -> {
            val title = a.str("title")
            val hostId = a.str("hostId") ?: "h_local"
            if (hostId != "h_local" && k.hosts.get(hostId) == null) fail("biz.unknown_host", "主机未注册：$hostId")
            val mode = if (a.has("mode")) Mode.parse(a.str("mode")).name else "ASK"
            val s = k.store.createSession(title, hostId, a.str("boundRel"), mode)
            J.obj().apply { put("session", s); put("mode", mode) }
        }

        "session.list" -> {
            val hostId = a.str("hostId")
            if (hostId != null && k.hosts.get(hostId) == null) fail("biz.unknown_host", "主机未注册：$hostId")
            val arr = J.arr()
            k.store.listSessions(hostId).forEach { arr.add(it) }
            J.obj().apply { put("sessions", arr) }
        }

        "session.get" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            val s = k.store.getSession(sid) ?: fail("biz.not_found", "会话不存在：$sid")
            val msgs = J.arr()
            k.store.messages(sid, a.int("tail", 200)).forEach { msgs.add(it) }
            val pending = J.arr()
            k.approvals.list(sid).forEach { pending.add(it.json()) }
            val arts = J.arr()
            k.store.listArtifacts(sessionId = null).forEach { arts.add(it) }
            J.obj().apply {
                put("session", s)
                put("messages", msgs)
                put("pending", pending)
                put("preview", s.obj("preview") ?: k.store.defaultPreview())
                put("artifacts", arts)
                put("mode", s.str("mode"))
            }
        }

        "session.delete" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            if (!k.store.sessionExists(sid)) fail("biz.not_found", "会话不存在：$sid")
            k.store.deleteSession(sid)
            k.bus.closeSession(sid)
            J.obj().apply { put("deleted", true) }
        }

        "session.export" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            k.exportSession(sid)
        }

        "prompt.send" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            if (a.has("mode")) {
                val m = Mode.parse(a.str("mode")).name
                val s = k.store.getSession(sid) ?: fail("biz.not_found", "会话不存在：$sid")
                s.put("mode", m); k.store.saveSession(s)
            }
            k.startTurn(sid, a.str("text") ?: fail("biz.invalid_args", "缺少参数：text"))
        }

        "mode.set" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            val m = Mode.parse(a.str("mode")).name
            val s = k.store.getSession(sid) ?: fail("biz.not_found", "会话不存在：$sid")
            s.put("mode", m)
            k.store.saveSession(s)
            k.store.audit(J.obj().apply {
                put("kind", "mode"); put("sessionId", sid); put("mode", m)
                put("at", java.time.Instant.now().toString())
            })
            J.obj().apply { put("mode", m) }
        }

        // ---------- 工具与审批 ----------
        "tool.list" -> {
            val arr = J.arr()
            k.registry.list().forEach { arr.add(it.json()) }
            J.obj().apply { put("tools", arr) }
        }

        "tool.invoke" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            val toolName = a.str("toolName") ?: fail("biz.invalid_args", "缺少参数：toolName")
            k.invokeTool(sid, toolName, a.obj("args") ?: J.obj(), a.str("turnId"))
        }

        "approval.list" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            if (!k.store.sessionExists(sid)) fail("biz.not_found", "会话不存在：$sid")
            val arr = J.arr()
            k.approvals.list(sid).forEach { arr.add(it.json()) }
            J.obj().apply { put("pending", arr) }
        }

        "approval.respond" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            val pid = a.str("pendingId") ?: fail("biz.invalid_args", "缺少参数：pendingId")
            k.respondApproval(sid, pid, a.str("decision") ?: fail("biz.invalid_args", "缺少参数：decision"))
        }

        "approval.revokePrefix" -> {
            val prefix = a.str("prefix") ?: fail("biz.invalid_args", "缺少参数：prefix")
            J.obj().apply { put("revoked", k.approvals.revokePrefix(prefix)) }
        }

        "approval.listPrefixes" -> J.obj().apply {
            put("prefixes", J.strings(k.approvals.listPrefixes()))
        }

        // ---------- 预览 ----------
        "preview.get" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            J.obj().apply { put("preview", k.preview.get(sid)) }
        }

        "preview.open" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            J.obj().apply { put("preview", k.preview.open(sid, a.str("path") ?: fail("biz.invalid_args", "缺少参数：path"))) }
        }

        "preview.setPhase" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            J.obj().apply {
                put("preview", k.preview.setPhase(sid, a.str("phase") ?: fail("biz.invalid_args", "缺少参数：phase"), a.str("reason")))
            }
        }

        "preview.setMode" -> {
            val sid = a.str("sessionId") ?: fail("biz.invalid_args", "缺少参数：sessionId")
            J.obj().apply {
                put("preview", k.preview.setMode(sid, a.str("mode") ?: fail("biz.invalid_args", "缺少参数：mode")))
            }
        }

        // ---------- 产物 ----------
        "artifact.list" -> {
            val arr = J.arr()
            k.store.listArtifacts(a.str("project"), a.str("sessionId")).forEach { arr.add(it) }
            J.obj().apply {
                put("root", k.store.artifactsRoot().absolutePath)
                put("artifacts", arr)
            }
        }

        "artifact.save" -> {
            val project = a.str("project") ?: fail("biz.invalid_args", "缺少参数：project")
            val fileName = a.str("fileName") ?: fail("biz.invalid_args", "缺少参数：fileName")
            val bytes = when {
                a.has("text") -> (a.str("text") ?: "").toByteArray(Charsets.UTF_8)
                a.has("contentBase64") -> try {
                    Base64.getDecoder().decode(a.str("contentBase64") ?: "")
                } catch (e: Exception) {
                    fail("biz.invalid_args", "contentBase64 不是合法 base64")
                }
                else -> fail("biz.invalid_args", "需要 text 或 contentBase64")
            }
            J.obj().apply { put("artifact", k.artifacts.save(project, fileName, bytes, a.str("sessionId"), "rpc")) }
        }

        "artifact.archive" -> {
            val id = a.str("artifactId") ?: fail("biz.invalid_args", "缺少参数：artifactId")
            val target = a.str("targetProject") ?: fail("biz.invalid_args", "缺少参数：targetProject")
            J.obj().apply { put("artifact", k.artifacts.archive(id, target)) }
        }

        // ---------- 主机 ----------
        "host.list" -> {
            val arr = J.arr()
            k.hosts.list().forEach { arr.add(it) }
            J.obj().apply { put("hosts", arr) }
        }

        "host.upsert" -> {
            val label = a.str("label")
            val kind = a.str("kind") ?: "remote"
            if (kind == "remote" && a.str("baseUrl").isNullOrBlank()) {
                fail("biz.invalid_args", "远程主机必须提供 baseUrl")
            }
            val host = k.hosts.upsert(label, a.str("baseUrl"), a.str("token"), kind, a.str("id"), a.obj("capabilities"))
            J.obj().apply { put("host", host) }
        }

        "host.select" -> {
            val id = a.str("hostId") ?: fail("biz.invalid_args", "缺少参数：hostId")
            val (host, state) = k.hosts.select(id)
            J.obj().apply { put("host", host); put("state", state) }
        }

        // ---------- 环境与插件 ----------
        "env.report" -> {
            val facts = a.obj("facts") ?: fail("biz.invalid_args", "缺少参数：facts")
            k.store.writeJson(java.io.File(k.store.root, "env.json"), facts)
            J.obj().apply {
                put("accepted", true)
                put("injectedAt", java.time.Instant.now().toString())
            }
        }

        "plugin.register" -> J.obj().apply {
            put("plugin", k.plugins.register(a.str("pluginId"), a.arr("contributions"), a.arr("views")))
        }

        "plugin.invoke" -> J.obj().apply {
            put(
                "result",
                k.plugins.invoke(
                    a.str("pluginId"), a.str("viewId"), a.str("action"), a.obj("args")
                )
            )
        }

        "audit.list" -> {
            val arr = J.arr()
            k.store.auditList(a.str("sessionId"), a.str("kind"), a.int("limit", 200)).forEach { arr.add(it) }
            J.obj().apply { put("entries", arr) }
        }

        else -> fail("biz.unknown_method", "未知方法：$method")
    }
}
