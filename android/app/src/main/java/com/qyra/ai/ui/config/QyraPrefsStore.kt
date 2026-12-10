package com.qyra.ai.ui.config

import android.content.Context

/**
 * 零散偏好（2.9.1）。
 *
 * 与 [QyraConfig]（模型/密钥）分开放的理由：这些项**不影响请求内容**，只影响本机行为
 * （命令跑多久算超时），出问题时排查方向完全不同。混在一张表里，导出备份、改密钥、
 * 重置模型等动作都会被无关字段牵连。
 *
 * 目前只有一项：终端命令超时。**多个 App 实例共享同一个 prefs 文件**，
 * 终端实例在 Activity 创建时读一次即可（改完设置页立刻生效需要重启终端进程，
 * 所以设置页里明确写了"下一条命令生效"）。
 */
class QyraPrefsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 终端命令超时（秒）。
     *
     * 允许区间 5–600：小于 5 秒会把正常的 `df` / `find` 误杀；大于 10 分钟等于
     * 挂住的命令永远不会被回收，终端会一直显示"执行中"。
     * 2609 及更早版本写死 20 秒，这里保持同一默认值，老用户行为不变。
     */
    fun loadTerminalTimeout(): Int =
        prefs.getInt(KEY_TERMINAL_TIMEOUT, DEFAULT_TIMEOUT).coerceIn(MIN_TIMEOUT, MAX_TIMEOUT)

    fun saveTerminalTimeout(seconds: Int) {
        prefs.edit().putInt(KEY_TERMINAL_TIMEOUT, seconds.coerceIn(MIN_TIMEOUT, MAX_TIMEOUT)).apply()
    }

    companion object {
        private const val PREFS = "qyra_prefs"
        private const val KEY_TERMINAL_TIMEOUT = "terminal_timeout_seconds"

        const val DEFAULT_TIMEOUT = 20
        const val MIN_TIMEOUT = 5
        const val MAX_TIMEOUT = 600
    }
}
