package com.qyra.ai.kernel

import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/** 静态资源源：Android 侧读 assets，JVM 测试可读目录。 */
fun interface AssetSource {
    fun read(path: String): ByteArray?
}

class HttpServer(
    private val k: Kernel,
    private val rpc: Rpc,
    private val assets: AssetSource,
    private val bindHost: String = "127.0.0.1",
    private val requestedPort: Int = 0
) {

    private var socket: ServerSocket? = null
    var port: Int = 0
        private set
    @Volatile
    private var running = false

    fun start(): Int {
        val s = ServerSocket(requestedPort, 50, InetAddress.getByName(bindHost))
        socket = s
        port = s.localPort
        running = true
        Thread({
            while (running) {
                try {
                    val client = s.accept()
                    Thread({ handle(client) }, "qyra-http").apply { isDaemon = true }.start()
                } catch (e: Exception) {
                    if (running) continue else return@Thread
                }
            }
        }, "qyra-accept").apply { isDaemon = true }.start()
        return port
    }

    fun stop() {
        running = false
        try {
            socket?.close()
        } catch (e: Exception) {
        }
    }

    fun baseUrl(): String = "http://$bindHost:$port"

    // ---------------- 请求处理 ----------------

    private class Req(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
        val body: ByteArray
    )

    private fun handle(client: Socket) {
        try {
            client.soTimeout = 30_000
            val input = client.getInputStream()
            val out = BufferedOutputStream(client.getOutputStream())
            val req = readRequest(input) ?: run {
                client.close()
                return
            }
            route(req, out, client)
            out.flush()
            if (!req.path.startsWith("/v1/events")) client.close()
        } catch (e: Exception) {
            try {
                client.close()
            } catch (ignored: Exception) {
            }
        }
    }

    private fun readRequest(input: InputStream): Req? {
        val headerBytes = java.io.ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A || last4 == 0x0A0A) break
            if (headerBytes.size() > 64 * 1024) return null
        }
        val text = headerBytes.toString("UTF-8")
        val lines = text.split("\r\n", "\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val first = lines.first().split(" ")
        if (first.size < 2) return null
        val method = first[0].uppercase(Locale.ROOT)
        val target = first[1]
        val path = target.substringBefore('?')
        val query = target.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate {
            val kv = it.split("=", limit = 2)
            URLDecoder.decode(kv[0], "UTF-8") to URLDecoder.decode(kv.getOrElse(1) { "" }, "UTF-8")
        }
        val headers = lines.drop(1).mapNotNull { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) null else line.substring(0, idx).trim().lowercase(Locale.ROOT) to line.substring(idx + 1).trim()
        }.toMap()
        val len = headers["content-length"]?.toIntOrNull() ?: 0
        val body = if (len > 0) {
            val buf = ByteArray(len)
            var read = 0
            while (read < len) {
                val n = input.read(buf, read, len - read)
                if (n <= 0) break
                read += n
            }
            buf
        } else ByteArray(0)
        return Req(method, path, query, headers, body)
    }

    private fun route(req: Req, out: OutputStream, client: Socket) {
        val p = req.path
        when {
            p == "/v1/health" && req.method == "GET" -> sendJson(out, 200, k.health())

            p == "/v1/capabilities" && req.method == "GET" -> sendJson(out, 200, k.capabilities())

            p == "/v1/rpc" && req.method == "POST" -> {
                if (req.body.size > 8 * 1024 * 1024) {
                    sendRaw(
                        out, 413, "application/json",
                        J.obj().apply { put("error", Codes.error("transport.payload_too_large")) }.toJson().toByteArray()
                    )
                    return
                }
                val parsed = J.tryParse(String(req.body, Charsets.UTF_8))?.asO()
                if (parsed == null || !parsed.has("method")) {
                    sendRaw(
                        out, 400, "application/json",
                        J.obj().apply {
                            put("error", Codes.error("transport.bad_request", "请求体不是合法 JSON 或缺 method"))
                        }.toJson().toByteArray()
                    )
                    return
                }
                sendJson(out, 200, rpc.handle(parsed))
            }

            p == "/v1/events" && req.method == "GET" -> streamEvents(req, out, client)

            p.startsWith("/v1/artifacts/") && p.endsWith("/raw") && req.method == "GET" -> serveArtifact(p, req, out)

            p == "/v1/plugins" && req.method == "GET" -> {
                val (contributions, views) = k.plugins.snapshot()
                sendJson(out, 200, J.obj().apply {
                    put("ok", true)
                    put("value", J.obj().apply {
                        put("contributions", contributions)
                        put("views", views)
                    })
                })
            }

            p.startsWith("/v1/plugins/") && req.method == "GET" -> servePluginAsset(p, out)

            p.startsWith("/preview/") && req.method == "GET" -> servePreview(p, out)

            req.method == "GET" -> serveStatic(p, out)

            else -> sendRaw(
                out, 404, "application/json",
                J.obj().apply { put("error", Codes.error("route-not-found", "未知路由")) }.toJson().toByteArray()
            )
        }
    }

    // ---------------- SSE ----------------

    private fun streamEvents(req: Req, out: OutputStream, client: Socket) {
        val sessionId = req.query["sessionId"] ?: req.query["sessionID"]
        if (sessionId.isNullOrBlank() || !k.store.sessionExists(sessionId)) {
            sendRaw(
                out, 404, "application/json",
                J.obj().apply { put("error", Codes.error("biz.not_found", "会话不存在或未指定 sessionId")) }
                    .toJson().toByteArray()
            )
            return
        }
        out.write(
            (
                "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: text/event-stream; charset=utf-8\r\n" +
                    "Cache-Control: no-cache, no-transform\r\n" +
                    "Connection: keep-alive\r\n" +
                    "X-Accel-Buffering: no\r\n\r\n" +
                    "retry: 2000\n\n"
                ).toByteArray()
        )
        out.flush()

        val sub = k.bus.subscribe(sessionId)
        try {
            // open 帧：不带 id:，不推进客户端游标
            val open = J.obj().apply {
                put("sessionId", sessionId)
                put("resumeFrom", k.bus.lastSeq(sessionId))
                put("snapshot", snapshot(sessionId))
            }
            out.write("event: open\ndata: ${open.toJson()}\n\n".toByteArray())
            out.flush()

            // 续传：Last-Event-ID 或 ?since=
            val from = (req.headers["last-event-id"] ?: req.query["since"])?.toLongOrNull() ?: 0L
            if (from > 0) {
                for (line in k.bus.replay(sessionId, from)) {
                    val seq = J.tryParse(line)?.asO()?.long("seq", 0) ?: 0
                    out.write("id: $seq\nevent: item\ndata: $line\n\n".toByteArray())
                }
                out.flush()
            }

            while (running) {
                val line = sub.queue.poll(15, TimeUnit.SECONDS)
                if (line == null) {
                    out.write(": ping\n\n".toByteArray())
                    out.flush()
                    continue
                }
                if (line == "__closed__") break
                val o = J.tryParse(line)?.asO()
                val seq = o?.long("seq", 0) ?: 0
                val type = o?.str("type") ?: "item"
                out.write("id: $seq\nevent: $type\ndata: $line\n\n".toByteArray())
                out.flush()
            }
        } catch (e: Exception) {
            // 客户端断开
        } finally {
            k.bus.unsubscribe(sub)
            try {
                client.close()
            } catch (ignored: Exception) {
            }
        }
    }

    private fun snapshot(sessionId: String): J.O {
        val s = k.store.getSession(sessionId) ?: J.obj()
        val msgs = J.arr()
        k.store.messages(sessionId, 200).forEach { msgs.add(it) }
        val pending = J.arr()
        k.approvals.list(sessionId).forEach { pending.add(it.json()) }
        val arts = J.arr()
        k.store.listArtifacts().forEach { arts.add(it) }
        return J.obj().apply {
            put("session", s)
            put("messages", msgs)
            put("pending", pending)
            put("preview", s.obj("preview") ?: k.store.defaultPreview())
            put("artifacts", arts)
            put("mode", s.str("mode"))
        }
    }

    // ---------------- 资源 ----------------

    private fun serveStatic(path: String, out: OutputStream) {
        val rel = when {
            path == "/" || path.isEmpty() -> "public/index.html"
            else -> "public" + path
        }
        val bytes = assets.read(rel)
        if (bytes == null) {
            sendRaw(
                out, 404, "application/json",
                J.obj().apply { put("error", Codes.error("route-not-found", "静态资源不存在：$rel")) }
                    .toJson().toByteArray()
            )
            return
        }
        sendRaw(out, 200, mimeOf(rel), bytes)
    }

    private fun servePreview(path: String, out: OutputStream) {
        val rest = path.removePrefix("/preview/")
        val sid = rest.substringBefore('/')
        val rel = URLDecoder.decode(rest.substringAfter('/', "index.html"), "UTF-8")
        if (!k.store.sessionExists(sid)) {
            sendRaw(
                out, 404, "application/json",
                J.obj().apply { put("error", Codes.error("biz.not_found", "会话不存在")) }.toJson().toByteArray()
            )
            return
        }
        val file = try {
            PathGate.resolve(rel, k.store.workspaceRoot())
        } catch (e: QyraException) {
            sendRaw(
                out, 404, "application/json",
                J.obj().apply { put("error", Codes.error(e.code, e.message)) }.toJson().toByteArray()
            )
            return
        }
        if (!file.exists() || file.isDirectory) {
            sendRaw(
                out, 404, "application/json",
                J.obj().apply { put("error", Codes.error("biz.not_found", "预览文件不存在：$rel")) }
                    .toJson().toByteArray()
            )
            return
        }
        sendRaw(
            out, 200, mimeOf(file.name), file.readBytes(),
            mapOf("Content-Security-Policy" to "default-src 'self' 'unsafe-inline' data: blob:; frame-ancestors 'self'")
        )
    }

    private fun servePluginAsset(path: String, out: OutputStream) {
        // /v1/plugins/<pluginId>/<viewId>/<sub...>
        val parts = path.removePrefix("/v1/plugins/").split("/")
        if (parts.size < 2) {
            sendRaw(
                out, 404, "application/json",
                J.obj().apply { put("error", Codes.error("route-not-found", "插件资源路径不完整")) }
                    .toJson().toByteArray()
            )
            return
        }
        val pluginId = parts[0]
        val viewId = parts[1]
        val sub = parts.drop(2).joinToString("/").ifEmpty { "index.html" }
        if (sub.contains("..")) {
            sendRaw(
                out, 404, "application/json",
                J.obj().apply { put("error", Codes.error("biz.not_found", "非法资源路径")) }.toJson().toByteArray()
            )
            return
        }
        val view = k.plugins.findView("$pluginId.$viewId")
            ?: k.plugins.findView(viewId)
            ?: run {
                sendRaw(
                    out, 404, "application/json",
                    J.obj().apply { put("error", Codes.error("biz.unknown_view", "视图未声明：$viewId")) }
                        .toJson().toByteArray()
                )
                return
            }
        val root = File(k.plugins.viewsRoot(pluginId), view.str("viewId")!!.substringAfter('.'))
        val file = File(root, sub)
        if (!file.exists()) {
            sendRaw(
                out, 404, "application/json",
                J.obj().apply { put("error", Codes.error("biz.not_found", "插件资源不存在：$sub")) }
                    .toJson().toByteArray()
            )
            return
        }
        sendRaw(
            out, 200, mimeOf(file.name), file.readBytes(),
            mapOf("Content-Security-Policy" to "default-src 'self' 'unsafe-inline' data: blob:; frame-ancestors 'self'")
        )
    }

    private fun serveArtifact(path: String, req: Req, out: OutputStream) {
        val id = path.removePrefix("/v1/artifacts/").removeSuffix("/raw").trim('/')
        val artifact = k.store.findArtifact(id) ?: run {
            sendRaw(
                out, 404, "application/json",
                J.obj().apply { put("error", Codes.error("biz.not_found", "产物不存在：$id")) }.toJson().toByteArray()
            )
            return
        }
        val file = File(artifact.str("path") ?: "")
        if (!file.exists()) {
            sendRaw(
                out, 404, "application/json",
                J.obj().apply { put("error", Codes.error("biz.not_found", "产物文件已不存在")) }
                    .toJson().toByteArray()
            )
            return
        }
        val label = artifact.str("typeLabel") ?: "文件"
        val inline = label == "TXT" || label == "图片" || label == "PDF"
        val download = req.query["download"] == "1" || !inline
        val disp = if (download) "attachment" else "inline"
        sendRaw(
            out, 200, artifact.str("mime") ?: mimeOf(file.name), file.readBytes(),
            mapOf("Content-Disposition" to "$disp; filename=\"${file.name}\"")
        )
    }

    // ---------------- 输出 ----------------

    private fun sendJson(out: OutputStream, status: Int, value: J) {
        sendRaw(out, status, "application/json; charset=utf-8", value.toJson().toByteArray(Charsets.UTF_8))
    }

    private fun sendRaw(
        out: OutputStream,
        status: Int,
        contentType: String,
        body: ByteArray,
        extra: Map<String, String> = emptyMap()
    ) {
        val head = StringBuilder()
        head.append("HTTP/1.1 $status ${reason(status)}\r\n")
        head.append("Content-Type: $contentType\r\n")
        head.append("Content-Length: ${body.size}\r\n")
        head.append("Cache-Control: no-store\r\n")
        head.append("X-Content-Type-Options: nosniff\r\n")
        for ((key, v) in extra) head.append("$key: $v\r\n")
        head.append("Connection: close\r\n\r\n")
        out.write(head.toString().toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        400 -> "Bad Request"
        404 -> "Not Found"
        413 -> "Payload Too Large"
        else -> "Error"
    }

    private fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "html", "htm" -> "text/html; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "js", "mjs" -> "text/javascript; charset=utf-8"
            "json" -> "application/json; charset=utf-8"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "ico" -> "image/x-icon"
            "pdf" -> "application/pdf"
            "apk" -> "application/vnd.android.package-archive"
            "txt", "md" -> "text/plain; charset=utf-8"
            else -> "application/octet-stream"
        }
    }
}
