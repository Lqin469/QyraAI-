package com.qyra.ai

import android.app.Application

/**
 * 进程入口。
 *
 * 里程碑 1 只做最低限度的全局初始化（进程级异常兜底）。
 * FLAG_SECURE / 容器生命周期 / 无障碍桥等原生能力随 AiCode(13-Qyaill) 模块
 * 逐步搬入时再放到这里，保持"一个进程一个初始化点"。
 */
class QyraApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        installCrashGuard()
    }

    /**
     * 兜底：把未捕获异常写进外部文件目录，便于无 adb 场景下定位。
     * 只记录、不吞掉——仍交给系统默认处理器，避免掩盖问题。
     */
    private fun installCrashGuard() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val dir = getExternalFilesDir("crash") ?: filesDir
                val file = java.io.File(dir, "crash-${System.currentTimeMillis()}.log")
                file.writeText(
                    buildString {
                        appendLine("thread=${thread.name}")
                        appendLine("model=${android.os.Build.MODEL} sdk=${android.os.Build.VERSION.SDK_INT}")
                        appendLine(error.stackTraceToString())
                    },
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
