package com.qyra.ai.kernel

import java.io.File
import java.time.Instant
import java.util.Locale

/**
 * 产物层：项目名校验、重名 `_1/_2`、类型标签、索引、artifact.created 事件。
 * 根由宿主上报（Android 侧是 filesDir/artifacts 或公共目录），内核不硬编码 /storage/emulated/0。
 */
object Artifacts {

    const val MAX_PROJECT = 64
    private val FORBIDDEN = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

    fun validateProjectName(raw: String): String {
        val name = raw.trim()
        fun bad(msg: String): Nothing = fail("biz.invalid_project_name", "项目名不合法：$msg", "project" to J.S(raw))
        if (name.isEmpty()) bad("项目名不能为空")
        if (name.length > MAX_PROJECT) bad("项目名不能超过 $MAX_PROJECT 个字符")
        if (name.contains("..")) bad("项目名不能包含 ..")
        if (name.startsWith(".") || name.endsWith(".")) bad("项目名不能以 . 开头或结尾")
        for (c in FORBIDDEN) if (name.contains(c)) bad("项目名不能包含 $c")
        return name
    }

    fun sanitizeProjectName(raw: String): String {
        var s = raw.trim().take(MAX_PROJECT)
        for (c in FORBIDDEN) s = s.replace(c, '_')
        s = s.replace("..", "_")
        s = s.trim('.')
        return if (s.isEmpty()) "未命名项目" else s
    }

    fun typeLabelOf(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "apk" -> "APK"
            "aab" -> "AAB"
            "jar" -> "JAR"
            "zip", "tar", "gz", "xz", "7z" -> "ZIP"
            "txt", "md", "html", "htm", "css", "js", "mjs", "json", "xml", "yml", "yaml", "gradle", "kt", "java" -> "TXT"
            "pdf" -> "PDF"
            "png", "jpg", "jpeg", "gif", "webp", "bmp", "svg" -> "图片"
            else -> "文件"
        }
    }

    fun mimeOf(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "js", "mjs" -> "text/javascript"
            "json" -> "application/json"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "pdf" -> "application/pdf"
            "apk" -> "application/vnd.android.package-archive"
            "txt", "md", "kt", "java", "xml", "yml", "yaml" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    fun displaySize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    }
}

class ArtifactStore(private val store: Store, private val bus: EventBus) {

    fun root(): File = store.artifactsRoot()

    /** 唯一化：a.apk → a_1.apk → a_2.apk（不覆盖）。 */
    fun unique(dir: File, fileName: String): File {
        dir.mkdirs()
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val base = fileName.substringBeforeLast('.', fileName)
        val ext = if (fileName.contains('.')) "." + fileName.substringAfterLast('.') else ""
        var i = 1
        while (true) {
            candidate = File(dir, "${base}_$i$ext")
            if (!candidate.exists()) return candidate
            i++
        }
    }

    fun save(
        projectRaw: String,
        fileNameRaw: String,
        bytes: ByteArray,
        sessionId: String? = null,
        source: String = "tool"
    ): J.O {
        val project = Artifacts.validateProjectName(projectRaw)
        if (bytes.size > 256L * 1024 * 1024) fail("biz.artifact_too_large", null)
        val fileName = fileNameRaw.trim().ifEmpty { fail("biz.invalid_args", "fileName 不能为空") }
        if (fileName.contains('/') || fileName.contains('\\')) fail("biz.invalid_args", "fileName 不能包含路径分隔符")

        val dir = File(root(), project)
        val target = unique(dir, fileName)
        target.writeBytes(bytes)

        val id = "a_" + System.currentTimeMillis().toString(36)
        val artifact = J.obj().apply {
            put("id", id)
            put("project", project)
            put("fileName", target.name)
            put("extension", target.name.substringAfterLast('.', ""))
            put("mime", Artifacts.mimeOf(target.name))
            put("typeLabel", Artifacts.typeLabelOf(target.name))
            put("sizeBytes", target.length())
            put("displaySize", Artifacts.displaySize(target.length()))
            put("lastModified", Instant.ofEpochMilli(target.lastModified()).toString())
            put("path", target.absolutePath)
            put("uri", target.toURI().toString())
            put("sessionId", sessionId)
            put("source", source)
        }
        store.addArtifact(artifact)

        if (sessionId != null) {
            val frame = bus.append(sessionId, "item", null) { seq ->
                J.obj().apply {
                    put("seq", seq)
                    put("type", "artifact.created")
                    put("payload", J.obj().apply {
                        for ((k, v) in artifact.map) put(k, v)
                        put("seq", seq)
                    })
                }
            }
            store.updateArtifact(id) { it.put("seq", frame.seq) }
            artifact.put("seq", frame.seq)
        }
        return artifact
    }

    fun archive(artifactId: String, targetProjectRaw: String): J.O {
        val artifact = store.findArtifact(artifactId) ?: fail("biz.not_found", "产物不存在：$artifactId")
        val targetProject = Artifacts.validateProjectName(targetProjectRaw)
        val src = File(artifact.str("path") ?: fail("biz.not_found", "产物路径缺失"))
        if (!src.exists()) fail("biz.not_found", "产物文件已不存在")
        val target = unique(File(root(), targetProject), src.name)
        src.copyTo(target, overwrite = false)
        val updated = store.updateArtifact(artifactId) {
            it.put("project", targetProject)
            it.put("path", target.absolutePath)
            it.put("uri", target.toURI().toString())
            it.put("lastModified", Instant.ofEpochMilli(target.lastModified()).toString())
        } ?: artifact
        return updated
    }
}
