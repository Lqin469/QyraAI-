package com.qyra.ai.kernel

import java.io.File
import java.time.Instant

/**
 * 原生插件桥：先声明（contributions/views），再调用（invoke），视图资源限插件声明根。
 */
class PluginService(private val store: Store, private val bus: EventBus, private val hosts: HostService) {

    fun snapshot(): Pair<J.A, J.A> {
        val contributions = J.arr()
        val views = J.arr()
        for (p in store.plugins()) {
            val pid = p.str("pluginId") ?: continue
            (p.arr("contributions")?.items ?: emptyList()).forEach { c ->
                contributions.add(J.obj().apply {
                    val o = c.asO()
                    put("pluginId", pid)
                    put("kind", o?.str("kind") ?: "view")
                    put("id", o?.str("id"))
                    put("title", o?.str("title"))
                })
            }
            (p.arr("views")?.items ?: emptyList()).forEach { v -> (v.asO())?.let { views.add(it) } }
        }
        return contributions to views
    }

    fun register(pluginId: String?, contributions: J.A?, views: J.A?): J.O {
        if (pluginId.isNullOrBlank()) fail("biz.invalid_plugin", "pluginId 不能为空")
        if (!Regex("^[a-z][a-z0-9_-]{1,31}$").matches(pluginId)) {
            fail("biz.invalid_plugin", "pluginId 不合法：$pluginId")
        }
        val cleanViews = J.arr()
        var i = 0
        for (v in views?.items ?: emptyList()) {
            val o = v.asO() ?: fail("biz.invalid_plugin", "views[$i] 必须是对象")
            val viewId = o.str("viewId") ?: fail("biz.invalid_plugin", "views[$i].viewId 缺失")
            if (!viewId.contains('.')) fail("biz.invalid_plugin", "viewId 必须是 plugin.view 形式：$viewId")
            val entry = o.str("entry") ?: "index.html"
            if (entry.contains("..")) fail("biz.invalid_plugin", "entry 不能包含 ..")
            cleanViews.add(J.obj().apply {
                put("viewId", viewId)
                put("pluginId", pluginId)
                put("title", o.str("title") ?: viewId)
                put("entry", entry)
                put("capabilities", o.arr("capabilities") ?: J.arr())
                put("requiresApproval", o.bool("requiresApproval", false))
            })
            i++
        }
        val list = store.plugins().filter { it.str("pluginId") != pluginId }.toMutableList()
        val plugin = J.obj().apply {
            put("pluginId", pluginId)
            put("contributions", contributions ?: J.arr())
            put("views", cleanViews)
            put("registeredAt", Instant.now().toString())
        }
        list.add(plugin)
        store.savePlugins(list)
        hosts.fanout("plugin.view") {
            J.obj().apply { put("pluginId", pluginId); put("viewId", null as String?); put("data", J.obj().apply { put("registered", true) }) }
        }
        return plugin
    }

    fun findView(viewId: String): J.O? {
        for (p in store.plugins()) {
            val v = p.arr("views")?.items?.mapNotNull { it.asO() }?.firstOrNull { it.str("viewId") == viewId }
            if (v != null) return v
        }
        return null
    }

    fun invoke(pluginId: String?, viewId: String?, action: String?, args: J.O?): J.O {
        if (pluginId.isNullOrBlank()) fail("biz.invalid_plugin", "pluginId 不能为空")
        val view = viewId?.let { findView(it) } ?: fail("biz.unknown_view", "视图未声明：$viewId")
        if (view.str("pluginId") != pluginId) fail("biz.invalid_plugin", "视图不属于该插件")
        return J.obj().apply {
            put("viewId", view.str("viewId"))
            put("action", action ?: "ping")
            put("echo", args ?: J.obj())
            put("at", Instant.now().toString())
        }
    }

    fun viewsRoot(pluginId: String): File = File(store.root, "plugins/$pluginId/views").apply { mkdirs() }
}
