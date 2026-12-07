package com.qyra.ai.kernel

import java.io.File
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 四种模式，判定顺序恒为 DENY → PLAN → ASK → AUTO。 */
enum class Mode {
    DENY, PLAN, ASK, AUTO;

    companion object {
        fun parse(raw: String?): Mode =
            entries.firstOrNull { it.name == raw?.uppercase() }
                ?: fail("biz.invalid_mode", "模式不合法：$raw")
    }
}

/** 工具分类：DEVICE 优先（含 CONTROL_DEVICE 无论还含什么），其余按 READ 集判定。 */
enum class ToolClass { READ, WRITE, DEVICE }

object Policy {

    val READ_CAPS = setOf(
        "READ_WORKSPACE", "NETWORK_READ", "READ_AGENT_CONFIG", "READ_DEVICE_SCREEN", "USER_INTERACTION"
    )

    val CAPABILITIES = listOf(
        "READ_WORKSPACE", "WRITE_WORKSPACE", "EXECUTE_COMMANDS", "NETWORK_READ", "NETWORK_WRITE",
        "READ_AGENT_CONFIG", "MODIFY_AGENT_CONFIG", "MODIFY_CONTAINER_ENV", "CONTROL_DEVICE",
        "READ_DEVICE_SCREEN", "USER_INTERACTION", "MODIFY_SESSION_STATE", "MODIFY_TODO_STATE", "EXTERNAL_TOOL"
    )

    fun classify(caps: Set<String>): ToolClass = when {
        "CONTROL_DEVICE" in caps -> ToolClass.DEVICE
        caps.isEmpty() -> ToolClass.READ            // 空集是 READ 的子集（契约 §3.3）
        caps.all { it in READ_CAPS } -> ToolClass.READ
        else -> ToolClass.WRITE
    }

    class D(val decision: String, val code: String?)

    /**
     * 纯函数决策表。12 格：
     * DENY × {READ→ALLOW, WRITE/DEVICE→denied_by_mode}
     * PLAN × {READ→ALLOW, WRITE/DEVICE→denied_by_plan}
     * ASK  × {READ→ALLOW, WRITE/DEVICE→ASK}
     * AUTO × {READ→ALLOW, WRITE+AUTO_APPROVE→ALLOW, WRITE+ASK→ASK, DEVICE→ASK（强制降级）}
     */
    fun decide(mode: Mode, cls: ToolClass, permissionPolicy: String): D = when (mode) {
        Mode.DENY -> if (cls == ToolClass.READ) D("ALLOW", null) else D("DENY", "policy.denied_by_mode")
        Mode.PLAN -> if (cls == ToolClass.READ) D("ALLOW", null) else D("DENY", "policy.denied_by_plan")
        Mode.ASK -> if (cls == ToolClass.READ) D("ALLOW", null) else D("ASK", "policy.approval_required")
        Mode.AUTO -> when {
            cls == ToolClass.READ -> D("ALLOW", null)
            cls == ToolClass.DEVICE -> D("ASK", "policy.approval_required")
            permissionPolicy == "AUTO_APPROVE" -> D("ALLOW", null)
            else -> D("ASK", "policy.approval_required")
        }
    }

    /** 「记住这类前缀」的记忆键：shell 记 argv[0]，其余记工具名。 */
    fun patternOf(toolName: String, args: J.O): String {
        if (toolName == "shell.exec") {
            val first = args.arr("argv")?.items?.firstOrNull()?.asString()
            if (!first.isNullOrBlank()) return "$toolName:$first"
        }
        return toolName
    }
}

class PendingApproval(
    val id: String,
    val sessionId: String,
    val callId: String,
    val toolName: String,
    val args: J.O,
    val argsPreview: String,
    val capabilities: List<String>,
    val patterns: List<String>,
    val createdAt: Long
) {
    fun json(): J.O = J.obj().apply {
        put("id", id)
        put("sessionId", sessionId)
        put("callId", callId)
        put("toolName", toolName)
        put("title", "需要你的许可")
        put("summary", "AI 请求执行 $toolName")
        put("details", argsPreview)
        put("argsPreview", argsPreview)
        put("capabilities", J.strings(capabilities))
        put("rememberablePatterns", J.strings(patterns))
        put("createdAt", Instant.ofEpochMilli(createdAt).toString())
    }
}

class ApprovalEngine(
    private val store: Store,
    private val bus: EventBus,
    private val timeoutMs: Long = 120_000L
) {
    private val pending = ConcurrentHashMap<String, PendingApproval>()
    private val prefixes = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    private var counter = 0

    init {
        store.readJson(File(store.root, "approvals.json"))?.strings("prefixes")?.forEach { prefixes.add(it) }
        val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "qyra-approval").apply { isDaemon = true } }
        timer.scheduleWithFixedDelay({ sweep() }, 2, 2, TimeUnit.SECONDS)
    }

    private fun persistPrefixes() {
        store.writeJson(File(store.root, "approvals.json"), J.obj().apply {
            put("prefixes", J.strings(prefixes.toList()))
        })
    }

    fun isRemembered(toolName: String, args: J.O): Boolean = prefixes.contains(Policy.patternOf(toolName, args))

    fun remember(toolName: String, args: J.O) {
        prefixes.add(Policy.patternOf(toolName, args))
        persistPrefixes()
    }

    fun listPrefixes(): List<String> = prefixes.toList()

    fun revokePrefix(prefix: String): Boolean {
        val ok = prefixes.remove(prefix)
        persistPrefixes()
        if (!ok) fail("perm.approval_not_found", "该前缀未被记住：$prefix")
        return ok
    }

    fun create(sessionId: String, callId: String, toolName: String, args: J.O, caps: List<String>): PendingApproval {
        val id = "p_" + (++counter)
        val p = PendingApproval(
            id = id,
            sessionId = sessionId,
            callId = callId,
            toolName = toolName,
            args = args,
            argsPreview = preview(args),
            capabilities = caps,
            patterns = listOf(Policy.patternOf(toolName, args)),
            createdAt = System.currentTimeMillis()
        )
        pending[id] = p
        return p
    }

    fun list(sessionId: String): List<PendingApproval> = pending.values.filter { it.sessionId == sessionId }

    fun get(id: String): PendingApproval? = pending[id]

    fun take(sessionId: String, id: String): PendingApproval {
        val p = pending[id] ?: fail("perm.approval_not_found", "审批不存在：$id")
        if (p.sessionId != sessionId) fail("perm.approval_not_found", "审批不属于该会话：$id")
        if (System.currentTimeMillis() - p.createdAt > timeoutMs) {
            pending.remove(id)
            bus.append(sessionId, "item", null) { seq ->
                J.obj().apply {
                    put("seq", seq); put("type", "approval.resolved")
                    put("payload", J.obj().apply {
                        put("pendingId", id); put("decision", "timeout"); put("by", "timeout")
                    })
                }
            }
            fail("policy.approval_timeout", null, "pendingId" to J.S(id))
        }
        pending.remove(id)
        return p
    }

    fun drop(id: String) {
        pending.remove(id)
    }

    private fun sweep() {
        val now = System.currentTimeMillis()
        val expired = pending.values.filter { now - it.createdAt > timeoutMs }
        for (p in expired) {
            pending.remove(p.id)
            bus.append(p.sessionId, "item", null) { seq ->
                J.obj().apply {
                    put("seq", seq); put("type", "approval.resolved")
                    put("payload", J.obj().apply {
                        put("pendingId", p.id); put("decision", "timeout"); put("by", "timeout")
                    })
                }
            }
        }
    }

    private fun preview(args: J.O): String {
        val o = J.obj()
        for ((k, v) in args.map) {
            when {
                k == "content" -> o.put(k, "…（${
                    (v as? J.S)?.v?.length ?: 0
                } 字符）")
                k == "contentBase64" -> o.put(k, "…（base64 已省略）")
                else -> o.put(k, v)
            }
        }
        if (args.has("content")) o.put("bytes", (args.str("content") ?: "").toByteArray().size)
        return o.toJson()
    }
}
