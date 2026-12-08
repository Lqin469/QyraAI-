package com.qyra.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import android.app.Activity
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.QyraPanel
import com.qyra.ai.ui.QyraRoot
import com.qyra.ai.ui.theme.QyraTheme
import io.flutter.embedding.android.ExclusiveAppComponent
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

/**
 * 唯一的 Activity：Kotlin/Compose 主壳，里面嵌一个 Flutter 引擎承载对话页。
 *
 * 引擎在这里创建并绑定 Activity 生命周期（而不是用 FlutterActivity 起一个新页面），
 * 这样底部导航/侧边栏始终是原生 Compose，切页时 Flutter 只有一个 View 在动。
 */
class MainActivity : ComponentActivity() {

    private lateinit var engine: FlutterEngine

    /**
     * 覆盖页与模式的状态放在 Activity 里，而不是 Compose 内部：
     * Dart 侧会通过 "qyra/host" 通道要求打开覆盖页 / 切换模式，通道回调必须能直接改它们。
     */
    private val panelState = mutableStateOf<QyraPanel?>(null)
    private val modeState = mutableStateOf(QyraMode.DeepSeek)

    /** attachToActivity 需要的最小宿主实现：把本 Activity 交出去，卸载时不做额外动作。 */
    private val engineHost = object : ExclusiveAppComponent<Activity> {
        override fun getAppComponent(): Activity = this@MainActivity
        override fun detachFromFlutterEngine() = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // 初始模式 / 初始覆盖页可由启动参数指定（给自动化截图与后续深链用）：
        //   adb shell am start -n com.qyra.ai/.MainActivity -e mode aiqyll -e panel terminal
        // 缺省时：DeepSeek 模式 + 对话页。
        intent?.getStringExtra("mode")?.let { modeState.value = QyraMode.fromId(it) }
        intent?.getStringExtra("panel")?.let { panelState.value = QyraPanel.fromId(it) }

        // FlutterEngine(context) 构造时即执行默认 Dart 入口（lib/qyra/main.dart，
        // 由 gradle.properties 的 target 指定），这里不能再手动 executeDartEntrypoint。
        engine = FlutterEngine(this).apply {
            navigationChannel.setInitialRoute("/")
        }
        // 本版 FlutterEngine 的构造器不会自动执行 Dart 入口（实测 main() 从未跑到，
        // 表现为 Flutter 区域全空白、日志里连一个 Dart 打印都没有）。
        // 必须显式执行默认入口；重复执行会抛异常，因此先判 isExecutingDart。
        if (!engine.dartExecutor.isExecutingDart) {
            engine.dartExecutor.executeDartEntrypoint(
                io.flutter.embedding.engine.dart.DartExecutor.DartEntrypoint.createDefault(),
            )
        }
        // 把 Activity 生命周期接到引擎：没有这一步，引擎的 AppLifecycleState 停在
        // detached，Surface 建出来了但不出帧（实机表现为一片空白，日志只有
        // "Failed to receive transaction ready"）。attachToActivity 要求宿主实现
        // ExclusiveAppComponent，这里用最小实现把自身交出去。
        engine.activityControlSurface.attachToActivity(engineHost, lifecycle)

        // Dart ↔ 宿主的最小通道。只有两个方法，都是"请求式"的：Dart 说，宿主做。
        MethodChannel(engine.dartExecutor.binaryMessenger, "qyra/host").setMethodCallHandler { call, result ->
            when (call.method) {
                "openPanel" -> {
                    panelState.value = QyraPanel.fromId(call.argument<String>("panel"))
                    result.success(null)
                }
                "getMode" -> result.success(modeState.value.id)
                "setMode" -> {
                    modeState.value = QyraMode.fromId(call.argument<String>("mode"))
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        }

        setContent {
            // 主题模式：跟随系统 / 强制深 / 强制浅。首版先本地状态，后续接 DataStore。
            // 默认深色：Flutter 对话页是深色优先（玻璃材质在深底上层次最清楚），
            // 若宿主跟随系统浅色，会出现"深色页面 + 浅色底部导航"的割裂。
            var themeMode by rememberSaveable { mutableStateOf(1) }
            val systemDark = isSystemInDarkTheme()
            val dark = when (themeMode) {
                1 -> true
                2 -> false
                else -> systemDark
            }
            val engineRef = remember { engine }

            QyraTheme(dark = dark) {
                QyraRoot(
                    engine = engineRef,
                    dark = dark,
                    themeMode = themeMode,
                    onThemeModeChange = { themeMode = it },
                    panel = panelState.value,
                    onPanelChange = { panelState.value = it },
                    mode = modeState.value,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        engine.lifecycleChannel.appIsResumed()
    }

    override fun onPause() {
        engine.lifecycleChannel.appIsInactive()
        super.onPause()
    }

    override fun onDestroy() {
        engine.activityControlSurface.detachFromActivity()
        engine.destroy()
        super.onDestroy()
    }
}
