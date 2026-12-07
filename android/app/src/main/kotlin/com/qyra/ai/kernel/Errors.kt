package com.qyra.ai.kernel

/**
 * 四类错误码（34 个）：transport / biz / perm / policy。
 * 业务失败一律走 HTTP 200 + result.ok:false；只有畸形请求/未知路由/超限用 4xx。
 */
object Codes {
    val MAP: Map<String, Pair<String, Boolean>> = linkedMapOf(
        "transport.bad_request" to ("请求格式不合法" to false),
        "transport.payload_too_large" to ("请求体超过上限（8MB）" to false),
        "transport.upstream_unreachable" to ("无法连接主机" to true),
        "transport.timeout" to ("主机响应超时" to true),
        "transport.stream_closed" to ("事件流已断开" to true),
        "transport.token_required" to ("非本机监听必须配置访问令牌" to false),
        "transport.port_unavailable" to ("端口被占用且无可用备用端口" to true),

        "biz.unknown_method" to ("未知方法" to false),
        "biz.invalid_args" to ("参数不合法" to false),
        "biz.not_found" to ("目标不存在" to false),
        "biz.unknown_tool" to ("工具未注册" to false),
        "biz.duplicate_tool" to ("同名工具已注册，后注册不生效" to false),
        "biz.invalid_tool_descriptor" to ("工具描述符不完整" to false),
        "biz.invalid_project_name" to ("项目名不合法" to false),
        "biz.artifact_too_large" to ("产物超过单文件上限（256MB）" to false),
        "biz.invalid_mode" to ("模式不合法（应为 DENY/PLAN/ASK/AUTO）" to false),
        "biz.unknown_host" to ("主机未注册" to false),
        "biz.host_id_immutable" to ("主机标识由地址派生，不可修改" to false),
        "biz.degraded_write_forbidden" to ("主机降级中，禁止写入类操作" to true),
        "biz.engine_unavailable" to ("引擎不可用" to true),
        "biz.invalid_plugin" to ("插件声明不合法" to false),
        "biz.unknown_view" to ("视图未声明" to false),
        "biz.internal" to ("内核内部错误" to true),

        "perm.approval_not_found" to ("审批请求不存在或已处理" to false),
        "perm.storage_denied" to ("宿主未授予存储权限" to false),
        "perm.host_not_authorized" to ("主机凭据无效" to false),
        "perm.device_control_unavailable" to ("宿主未提供设备控制能力" to false),

        "policy.approval_required" to ("该工具需要你的许可" to false),
        "policy.approval_timeout" to ("审批超时（120s）" to true),
        "policy.denied_by_user" to ("你拒绝了本次调用" to false),
        "policy.denied_by_plan" to ("PLAN 模式下禁止写入/执行/设备控制" to false),
        "policy.denied_by_mode" to ("DENY 模式下仅允许只读" to false),
        "policy.write_out_of_bounds" to ("路径越界" to false),
        "policy.invalid_phase_transition" to ("预览阶段不可迁移" to false),
    )

    fun text(code: String): String = MAP[code]?.first ?: code
    fun retryable(code: String): Boolean = MAP[code]?.second ?: false

    fun error(code: String, message: String? = null, extra: Map<String, J?> = emptyMap()): J.O {
        val o = J.obj()
        o.put("code", code)
        o.put("message", message ?: text(code))
        o.put("retryable", retryable(code))
        for ((k, v) in extra) o.put(k, v)
        return o
    }
}

class QyraException(
    val code: String,
    message: String? = null,
    val extra: MutableMap<String, J?> = mutableMapOf()
) : RuntimeException(message ?: Codes.text(code))

fun fail(code: String, message: String? = null, vararg extra: Pair<String, J?>): Nothing {
    val m = LinkedHashMap<String, J?>()
    for ((k, v) in extra) m[k] = v
    throw QyraException(code, message, m)
}
