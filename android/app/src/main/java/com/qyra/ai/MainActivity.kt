package com.qyra.ai

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import android.view.DragAndDropPermissions
import android.view.DragEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.QyraPanel
import com.qyra.ai.ui.QyraRoot
import com.qyra.ai.ui.QyraTab
import com.qyra.ai.ui.config.QyraConfig
import com.qyra.ai.ui.config.QyraConfigStore
import com.qyra.ai.ui.config.QyraModels
import com.qyra.ai.ui.config.QyraPrefsStore
import com.qyra.ai.ui.config.QyraPrompt
import com.qyra.ai.ui.config.QyraPromptStore
import com.qyra.ai.ui.config.QyraSkill
import com.qyra.ai.ui.config.QyraSkillStore
import com.qyra.ai.ui.theme.QyraTheme
import com.qyra.ai.ui.theme.QyraTokens
import io.flutter.embedding.android.ExclusiveAppComponent
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.min

/**
 * 唯一的 Activity：Kotlin/Compose 主壳，里面嵌一个 Flutter 引擎承载对话页。
 *
 * 引擎在这里创建并绑定 Activity 生命周期（而不是用 FlutterActivity 起一个新页面），
 * 这样顶部导航栏、侧边栏与设置页始终是原生 Compose，切页时 Flutter 只有一个 View 在动。
 */
class MainActivity : ComponentActivity() {

    private lateinit var engine: FlutterEngine
    private lateinit var hostChannel: MethodChannel
    private lateinit var configStore: QyraConfigStore
    private lateinit var skillStore: QyraSkillStore
    private lateinit var promptStore: QyraPromptStore
    private lateinit var prefsStore: QyraPrefsStore

    /**
     * 外观通道（宿主 → Dart）。
     *
     * 2.5 之前设置页的「浅色」只作用于 Compose 外壳：对话页在 Dart 里写死了
     * `ThemeMode.dark`，于是浅色外壳 + 深色对话区同屏出现。这条通道专门把
     * 「现在该不该深色」推给 Flutter，冷启动时 Dart 还会反向 `getDark` 对齐一次。
     */
    private lateinit var appearanceChannel: MethodChannel

    /**
     * 外观偏好：0 跟随系统 / 1 强制深 / 2 强制浅。
     *
     * 放在 Activity 字段（而不是 Compose 的 remember）里，是因为
     * ① 要跨配置变更与进程重启保留（落 SharedPreferences）；
     * ② 通道回调 `getDark` 要在没有 Compose 作用域的地方算出当前值。
     */
    private val themeModeState = mutableIntStateOf(1)

    /**
     * 导航与模式状态放在 Activity 里，而不是 Compose 内部：
     * Dart 侧会通过 "qyra/host" 通道请求切页 / 打开面板 / 读取模式，通道回调必须能直接改它们。
     */
    private val tabState = mutableStateOf(QyraTab.Chat)
    private val panelState = mutableStateOf<QyraPanel?>(null)
    private val modeState = mutableStateOf(QyraMode.AiQyll)

    /** 已保存的配置（模型 / 采样参数 / 密钥）。启动时从本机读回，面板保存后回写。 */
    private val configState = mutableStateOf(QyraConfig())

    /**
     * 技能库（2.8）。放 Activity 字段而不是 Composable 里 remember：
     * 它要落盘、要在设置页关掉再打开之后仍然是同一份，而 remember 跟着组合走。
     */
    private val skillsState = mutableStateOf<List<QyraSkill>>(emptyList())

    /** 提示词片段库（2.9.1）。理由同技能：要落盘，且关掉设置页再打开仍是同一份。 */
    private val promptsState = mutableStateOf<List<QyraPrompt>>(emptyList())

    /**
     * 终端命令超时（秒）。
     *
     * 终端实例由 QyraRoot 持有，运行中改这个值不会重建实例（见那边的 SideEffect）：
     * 重建会丢掉终端历史与工作目录。这里只负责持有与落盘。
     */
    private val terminalTimeoutState = mutableIntStateOf(QyraPrefsStore.DEFAULT_TIMEOUT)

    /** attachToActivity 需要的最小宿主实现：把本 Activity 交出去，卸载时不做额外动作。 */
    private val engineHost = object : ExclusiveAppComponent<Activity> {
        override fun getAppComponent(): Activity = this@MainActivity
        override fun detachFromFlutterEngine() = Unit
    }

    // ---------------------------- 文件通道（附件）状态 ----------------------------

    /**
     * pickFiles 的并发闸门。
     *
     * 系统文档选择器同时只能开一个，若正在飞时又来一次请求（Dart 侧连点两下、或
     * 一次拖拽与一次点选撞车），第二次 launch 会把第一次的 Result 顶掉，Dart 那个
     * Future 就永远不 resolve。直接回 busy 让 Dart 自己决定要不要重试。
     */
    private var pickInFlight = false

    /** 正在飞的那次 pickFiles 的 Result —— Activity 结果回来时才可能完成它。 */
    private var pickPendingResult: MethodChannel.Result? = null

    /** 本次允许选择的最大文件数，由 Dart 侧传入（默认 10）。 */
    private var pickMaxCount = DEFAULT_PICK_MAX

    /**
     * 拖拽会话的临时读权限。
     *
     * **必须在 `ACTION_DRAG_STARTED` 就拿**（而不是等到 DROP）：API 24–28 上只有在
     * DRAG_STARTED / DROP 事件被受理的当时才允许申请，等到 DROP 之后再申请，
     * 部分 ROM 会返回 null，接着 `openInputStream` 抛 SecurityException ——
     * 对外表现就是"拖进来了、0 个附件、日志里什么都没有"。
     */
    private var dragPerms: DragAndDropPermissions? = null

    /** 拖拽拷贝是否在飞：在飞时不能 release，否则读流中途被吊销权限。 */
    private var dragCopyInFlight = false

    /** 本次拖拽是否已向 Dart 推过 exited，避免同一次拖拽结束推两遍（高亮会被二次清掉）。 */
    private var dragExitPushed = false

    /**
     * SAF 选择器的结果回调。
     *
     * 用 Activity Result API 而不是覆写 onActivityResult 拦 requestCode：
     * 下面那个 onActivityResult 必须**原样**把结果转给 Flutter 引擎（image_picker 靠它），
     * 在里面插 requestCode 判断会与插件的码值冲突。两条链路各走各的，互不干扰。
     */
    private val pickFilesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { picked ->
        val pending = pickPendingResult
        pickPendingResult = null
        pickInFlight = false

        // 用户点了返回 / 选择器自己挂了：data 为 null。两种都算 cancelled。
        if (picked.resultCode != Activity.RESULT_OK || picked.data == null) {
            pending?.success(emptyPayload("cancelled"))
            return@registerForActivityResult
        }
        val uris = urisOf(picked.data!!)
        // data 非空但一个 URI 都没有 —— 选择器返回了个空选择，这跟"取消"不是一回事，
        // 分开报给 Dart，界面文案才能不一样（"你什么都没选" vs "已取消"）。
        if (uris.isEmpty()) {
            pending?.success(emptyPayload("empty"))
            return@registerForActivityResult
        }
        pickMaxCount = pickMaxCount.coerceAtLeast(1)
        lifecycleScope.launch {
            // stageAll 内部切 IO；这里回到主线程才调 success（通道回调必须在主线程）。
            pending?.success(stageAll(uris, pickMaxCount))
        }
    }

    /**
     * 算出"现在该不该深色"。
     *
     * 0 跟随系统时不能问 Compose（`isSystemInDarkTheme()` 只在 composable 里可用），
     * 直接读资源配置里的 night 位 —— 通道回调发生在 Compose 之外，必须有一份独立算法。
     */
    private fun resolveDark(mode: Int = themeModeState.intValue): Boolean = when (mode) {
        1 -> true
        2 -> false
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // 先读本机配置：模式要跟上次一致，否则每次冷启动都会看到一次"错色"再过场。
        configStore = QyraConfigStore(this)
        configState.value = configStore.load()
        skillStore = QyraSkillStore(this)
        skillsState.value = skillStore.load()
        promptStore = QyraPromptStore(this)
        promptsState.value = promptStore.load()
        prefsStore = QyraPrefsStore(this)
        terminalTimeoutState.intValue = prefsStore.loadTerminalTimeout()
        modeState.value = configState.value.mode
        themeModeState.intValue = configStore.loadThemeMode()

        // 初始状态可由启动参数指定（给自动化截图与后续深链用）：
        //   adb shell am start -n com.qyra.ai/.MainActivity -e mode aiqyll -e tab terminal
        //   adb shell am start -n com.qyra.ai/.MainActivity -e panel config
        // 启动参数优先于本机配置，方便调试时强制指定。
        intent?.getStringExtra("mode")?.let { modeState.value = QyraMode.fromId(it) }
        intent?.getStringExtra("tab")?.let { tabState.value = QyraTab.fromId(it) }
        intent?.getStringExtra("panel")?.let { id ->
            // 兼容 2.2 的写法：panel 既可能是面板 id，也可能是旧版的 Tab 名。
            val known = QyraPanel.fromId(id)
            if (known != null) panelState.value = known else tabState.value = QyraTab.fromId(id)
        }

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
        // "Failed to receive transaction ready"）。
        engine.activityControlSurface.attachToActivity(engineHost, lifecycle)

        // Dart ↔ 宿主通道。
        // Dart → 宿主：openPanel（打开面板 / 切 Tab）、setMode（保留兼容）、getMode（启动对齐）、
        //             pickFiles（SAF 选附件）、getConfig（拉一次全量参数）
        // 宿主 → Dart：mode（模式变化）、config（参数全量推送）、
        //             dragState（拖拽进出）、filesDropped（拖拽落点）
        hostChannel = MethodChannel(engine.dartExecutor.binaryMessenger, "qyra/host")
        hostChannel.setMethodCallHandler { call, result ->
            when (call.method) {
                "openPanel" -> {
                    val id = call.argument<String>("panel")
                    val known = QyraPanel.fromId(id)
                    if (known != null) {
                        panelState.value = known
                    } else {
                        tabState.value = QyraTab.fromId(id)
                    }
                    result.success(null)
                }
                "getMode" -> result.success(modeState.value.id)
                "setMode" -> {
                    modeState.value = QyraMode.fromId(call.argument<String>("mode"))
                    result.success(null)
                }
                "getConfig" -> result.success(configState.value.toMap())
                "pickFiles" -> handlePickFiles(call.argument<Int>("maxCount"), result)
                else -> result.notImplemented()
            }
        }

        // 外观通道：只传"现在该不该深色"。
        // 不复用 "qyra/host" —— 那边只能有一个 handler，已被对话页的五条推送占满。
        appearanceChannel = MethodChannel(engine.dartExecutor.binaryMessenger, "qyra/appearance")
        appearanceChannel.setMethodCallHandler { call, result ->
            when (call.method) {
                // Dart 启动时反向拉一次：通道消息不会缓存，宿主在 Dart 注册 handler
                // 之前推的那一条会直接丢掉，等它推就永远等不到。
                "getDark" -> result.success(resolveDark())
                else -> result.notImplemented()
            }
        }

        // 拖拽落点：挂在窗口根视图上（理由见 installDropTarget）。
        installDropTarget()

        setContent {
            // 主题模式：跟随系统 / 强制深 / 强制浅。状态在 Activity 字段里，
            // 这里只读不持有 —— 通道回调（getDark）和 Composable 必须看到同一个值。
            val themeMode = themeModeState.intValue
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
                    onThemeModeChange = { next ->
                        themeModeState.intValue = next
                        configStore.saveThemeMode(next)
                        // 把外观推给对话页：只改 Compose 会得到"浅色外壳 + 深色对话区"。
                        appearanceChannel.invokeMethod("theme", resolveDark(next))
                    },
                    tab = tabState.value,
                    onTabChange = { tabState.value = it },
                    panel = panelState.value,
                    onPanelChange = { panelState.value = it },
                    mode = modeState.value,
                    onModeChange = { next ->
                        modeState.value = next
                        // 模式即时落盘 + 反向通知 Flutter：对话页的配色、标题、预设要立刻跟着换。
                        configState.value = configState.value.copy(mode = next)
                        configStore.saveMode(next)
                        hostChannel.invokeMethod("mode", next.id)
                        // 模式在 config 里也有一份：整包再推一次，Dart 侧不用自己猜哪些字段过期了。
                        hostChannel.invokeMethod("config", configState.value.toMap())
                    },
                    config = configState.value,
                    onConfigSave = { saved ->
                        // 持久化留在宿主：Composable 里不直接碰 SharedPreferences。
                        configState.value = saved
                        configStore.save(saved)
                        if (modeState.value != saved.mode) {
                            modeState.value = saved.mode
                            hostChannel.invokeMethod("mode", saved.mode.id)
                        }
                        hostChannel.invokeMethod("config", saved.toMap())
                    },
                    skills = skillsState.value,
                    onSkillsSave = { next ->
                        skillsState.value = next
                        skillStore.save(next)
                    },
                    prompts = promptsState.value,
                    onPromptsSave = { next ->
                        promptsState.value = next
                        promptStore.save(next)
                    },
                    terminalTimeout = terminalTimeoutState.intValue,
                    onTerminalTimeoutChange = { next ->
                        terminalTimeoutState.intValue = next
                        prefsStore.saveTerminalTimeout(next)
                    },
                    onModelsSave = { models ->
                        // 顺序有讲究：先落盘（saveModels 内部会 install 到 QyraModels），
                        // 再用**新的**表校正配置里的模型 id —— 反过来的话，normalize 会拿
                        // 旧的表去校验，刚拉回来的模型反而被判成脏数据。
                        configStore.saveModels(models)
                        val fixed = configState.value.copy(
                            model = QyraModels.normalize(configState.value.model),
                        )
                        if (fixed.model != configState.value.model) {
                            configState.value = fixed
                            configStore.save(fixed)
                            // 模型换了必须立刻推给 Dart：否则这一轮对话还在用旧模型名请求，
                            // 而接口那边会直接 400。
                            hostChannel.invokeMethod("config", fixed.toMap())
                        }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        engine.lifecycleChannel.appIsResumed()
    }

    /**
     * 系统切深浅色时，只有"跟随系统"档需要通知 Dart。
     *
     * Compose 那边由 `isSystemInDarkTheme()` 自动重组，Dart 收不到 —— 不推的话
     * 外壳会变白、对话页仍是深色，正是这次要修的那种分裂。
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::appearanceChannel.isInitialized && themeModeState.intValue == 0) {
            appearanceChannel.invokeMethod("theme", resolveDark())
        }
    }

    override fun onPause() {
        engine.lifecycleChannel.appIsInactive()
        super.onPause()
    }

    /**
     * 把 Activity 结果转交给 Flutter 引擎 —— add-to-app 场景下的**必需品**。
     *
     * image_picker / 相机 / 权限这类插件在 Android 上都是「起一个 Intent 等结果」，
     * 回调走的是 `Activity.onActivityResult`。用 FlutterActivity 时这一步由框架代劳；
     * 但这里是宿主自己 new 的 FlutterEngine（见类注释），引擎挂在 Activity 上却不会
     * 自动收到结果 —— 不转发的话插件注册的 `PluginRegistry.ActivityResultListener`
     * 永远不会被调用，Dart 侧的 Future 就永远挂着（BUG-01：选完照片没缩略图）。
     *
     * 先调 super 让 ComponentActivity 自己注册的 ActivityResultLauncher 先消费掉
     * 自己的 requestCode，再交给引擎，两条链路互不干扰。
     *
     * 两个 onActivityResult / onRequestPermissionsResult 在新版 androidx 里已标记弃用
     * （推荐 Activity Result API），但 Flutter 插件的原生实现仍然走 Activity 回调，
     * 宿主必须覆写才能把结果递给引擎 —— 这里是有意的弃用用法。
     */
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // engine 是 lateinit：理论上不会有 onCreate 之前的结果回调，但兜一下不亏。
        if (::engine.isInitialized) {
            engine.activityControlSurface.onActivityResult(requestCode, resultCode, data)
        }
    }

    /** 同一套理由：相机 / 相册在部分 ROM 上会先走运行时权限，结果也要转给引擎。 */
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (::engine.isInitialized) {
            engine.activityControlSurface.onRequestPermissionsResult(requestCode, permissions, grantResults)
        }
    }

    override fun onDestroy() {
        // 拖拽权限挂在 Activity 上，销毁前放掉，免得系统抱着授权不放。
        releaseDragPerms()
        engine.activityControlSurface.detachFromActivity()
        engine.destroy()
        super.onDestroy()
    }

    // ------------------------------- pickFiles -------------------------------

    /**
     * pickFiles 的通道分支。
     *
     * 选择器的 Intent 刻意**不带** `EXTRA_MIME_TYPES`：代码文件在多数 ROM 上被识别成
     * `application/octet-stream`，任何白名单都会把它们从选择器里藏掉（用户会觉得
     * "我的 .kt 明明在这儿却选不到"）。类型过滤交给 Dart 侧的扩展名白名单做，
     * 宿主这边只负责"用户选了什么都如实读回来"。
     */
    private fun handlePickFiles(maxCount: Int?, result: MethodChannel.Result) {
        if (pickInFlight) {
            result.success(emptyPayload("busy"))
            return
        }
        pickMaxCount = (maxCount ?: DEFAULT_PICK_MAX).coerceAtLeast(1)
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            // 恒开多选：多选界面在某些 ROM 上本来就是单选也能用，而按 maxCount 动态开关
            // 会让"这次能多选、下次不能"的行为漂移。超出的部分由 stageAll 按 batch_cap 挡掉。
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        pickInFlight = true
        pickPendingResult = result
        try {
            pickFilesLauncher.launch(intent)
        } catch (e: Exception) {
            // 没有文档选择器的设备（极少数定制 ROM / 精简系统）会抛 ActivityNotFoundException。
            Log.w(TAG, "拉起文档选择器失败", e)
            pickInFlight = false
            pickPendingResult = null
            result.error("no_picker", "系统没有可用的文档选择器", null)
        }
    }

    /** 从 ACTION_OPEN_DOCUMENT 的结果里取 URI 列表（多选走 clipData，单选走 data）。 */
    private fun urisOf(data: Intent): List<Uri> {
        val out = ArrayList<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { out += it }
            }
        } else {
            data.data?.let { out += it }
        }
        return out
    }

    // -------------------------------- 拖拽 -----------------------------------

    /**
     * 把窗口根视图注册成拖放目标。
     *
     * 为什么不挂 FlutterView：它由 Compose 的 `AndroidView` factory 创建（QyraRoot
     * 里的 FlutterChatPage），宿主拿不到那个实例，也不该为了拖拽去改那个 factory。
     * decorView 是唯一"一定存在"的锚点：拖拽事件从根视图往下找人接事件，
     * 作为根节点的 decorView 一定能收到（FlutterView 本身没注册 OnDragListener，不会抢）。
     */
    private fun installDropTarget() {
        window.decorView.setOnDragListener { _, event -> handleDrag(event) }
    }

    private fun handleDrag(event: DragEvent): Boolean {
        when (event.action) {
            DragEvent.ACTION_DRAG_STARTED -> {
                dragExitPushed = false
                val uris = dragUris(event)
                // 只在"宽屏（平板档）"受理拖拽：手机全屏前台时文件管理器不可见，
                // 跨 App 拖拽几乎不会发生，受理了纯属白吃 DRAG_STARTED 广播。
                // 按当前窗口宽度现算，而不是注册时算死 —— 分屏 / 旋屏后不用重新注册。
                if (!hasUriPayload(uris) || !isWideWindow()) return false
                // 权限在这里就拿（理由见 dragPerms 的注释），不要等 DROP。
                takeDragPerms(event)
                return true
            }
            DragEvent.ACTION_DRAG_ENTERED -> {
                // 重新进入窗口要允许再发一次 exited，否则"进出进出"第二次的高亮清不掉。
                dragExitPushed = false
                hostChannel.invokeMethod(
                    "dragState",
                    mapOf("state" to "entered", "count" to dragUris(event).size),
                )
                return true
            }
            DragEvent.ACTION_DRAG_EXITED -> {
                pushDragExited()
                return true
            }
            DragEvent.ACTION_DROP -> {
                startDropCopy(event)
                return true
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                // 在窗口外松手时不会收到 EXITED，这里必须补发：Flutter 侧的红框只认
                // 最后一个状态，收不到 exited 就一直亮着。与 EXITED 用同一个去重闸门。
                pushDragExited()
                // 空闲时立刻放权限；正在拷贝的话交给拷贝协程的 finally 放，
                // 否则会在读流中途吊销授权（DRAG_ENDED 紧跟在 DROP 后面到）。
                if (!dragCopyInFlight) releaseDragPerms()
                return true
            }
        }
        return false
    }

    private fun dragUris(event: DragEvent): List<Uri> {
        val clip = event.clipData ?: return emptyList()
        val out = ArrayList<Uri>(clip.itemCount)
        for (i in 0 until clip.itemCount) {
            clip.getItemAt(i)?.uri?.let { out += it }
        }
        return out
    }

    /** 只认 `content://`：`file://` 在 Android 7+ 读不了，受理了也只能报 unsupported。 */
    private fun hasUriPayload(uris: List<Uri>): Boolean = uris.any { it.scheme == CONTENT_SCHEME }

    /** 与 Compose 侧同一个断点（QyraTokens.TabletBreakpoint），避免两处各写一个数字。 */
    private fun isWideWindow(): Boolean =
        resources.configuration.screenWidthDp >= QyraTokens.TabletBreakpoint.value.toInt()

    private fun takeDragPerms(event: DragEvent) {
        if (dragPerms != null) return
        dragPerms = runCatching { requestDragAndDropPermissions(event) }
            .onFailure { Log.w(TAG, "申请拖拽读权限失败（action=${event.action}）", it) }
            .getOrNull()
    }

    private fun pushDragExited() {
        if (dragExitPushed) return
        dragExitPushed = true
        hostChannel.invokeMethod("dragState", mapOf("state" to "exited", "count" to 0))
    }

    /**
     * 落点处理：用 STARTED 时已经拿到的权限直接读，再到 IO 线程跑与 pickFiles
     * 完全相同的拷贝逻辑（共用 [stageAll]，两条入口的限额、reason 映射才不会走样）。
     */
    private fun startDropCopy(event: DragEvent) {
        val uris = dragUris(event)
        // 兜底：STARTED 没拿到（例如个别 ROM 只允许在 DROP 申请）就再试一次。
        takeDragPerms(event)
        if (dragPerms == null) {
            Log.w(TAG, "拖拽读权限为空，将按无权限处理 $uris")
        }
        dragCopyInFlight = true
        lifecycleScope.launch {
            try {
                val payload = stageAll(uris, DRAG_MAX_ITEMS)
                hostChannel.invokeMethod(
                    "filesDropped",
                    mapOf(
                        "files" to (payload["files"] ?: emptyList<Any>()),
                        // 契约里叫 rejected，内容与 pickFiles 的 skipped 同构（name + reason）。
                        "rejected" to (payload["skipped"] ?: emptyList<Any>()),
                    ),
                )
            } finally {
                dragCopyInFlight = false
                releaseDragPerms()
            }
        }
    }

    private fun releaseDragPerms() {
        runCatching { dragPerms?.release() }
            .onFailure { Log.w(TAG, "释放拖拽读权限失败", it) }
        dragPerms = null
    }

    // ------------------------------ 拷贝核心 ---------------------------------

    /**
     * 把一批 URI 拷到 `cacheDir/qyra_att/`，返回契约里的 payload。
     *
     * 三条不变量：
     * · 只拷不算大小 —— 边写边数，超限立刻中止并删半成品（等写完再判，一个 2GB 的
     *   目录包会先把 /cache 写满，最后崩在系统层，用户看不到任何 reason）；
     * · 任何一个文件的失败都只影响它自己，进 skipped 带 reason，不中断整批；
     * · 不申请持久化 URI 权限 —— 拷完即用，Dart 侧用完自己删，宿主不留书签。
     *
     * reason 取值与 Dart 侧文案一一对应（v1.2 契约定稿）：
     * `oversize` 单文件超 20MB / `batch_full` 累计超 60MB / `batch_cap` 超出数量上限 /
     * `no_permission` / `gone` 文件已不存在 / `enospc` 存储满 / `io` 其他读写失败 /
     * `directory` 目录 URI / `empty` 0 字节 / `unsupported` 非 content:// 来源。
     */
    private suspend fun stageAll(uris: List<Uri>, limit: Int): HashMap<String, Any?> =
        withContext(Dispatchers.IO) {
            val files = ArrayList<Map<String, Any?>>(uris.size)
            val skipped = ArrayList<Map<String, Any?>>(0)
            var total = 0L

            uris.forEachIndexed { index, uri ->
                if (index >= limit) {
                    skipped += rejected(uri, index, "batch_cap")
                    return@forEachIndexed
                }
                // 只处理 content://。file:// 没有读权限保障，目录 URI 干脆不是文件。
                if (uri.scheme != CONTENT_SCHEME) {
                    skipped += rejected(uri, index, "unsupported")
                    return@forEachIndexed
                }
                if (isDirectoryUri(uri)) {
                    skipped += rejected(uri, index, "directory")
                    return@forEachIndexed
                }
                val remaining = BATCH_LIMIT - total
                if (remaining <= 0L) {
                    skipped += rejected(uri, index, "batch_full")
                    return@forEachIndexed
                }
                try {
                    val staged = stageOne(uri, index, remaining)
                    files += staged.map
                    total += staged.bytes
                } catch (e: SkipFile) {
                    // 不是"出错"，是"这个文件按规定不能收"，按契约落成 reason。
                    Log.w(TAG, "跳过 ${uri}: ${e.reason}")
                    skipped += rejected(uri, index, e.reason)
                } catch (e: SecurityException) {
                    Log.w(TAG, "无权限读 ${uri}", e)
                    skipped += rejected(uri, index, "no_permission")
                } catch (e: FileNotFoundException) {
                    Log.w(TAG, "文件已不存在 ${uri}", e)
                    skipped += rejected(uri, index, "gone")
                } catch (e: IOException) {
                    // ENOSPC 单独拎出来：这是唯一需要用户"去清一下空间"的错误，
                    // 跟一般的 io 失败提示语完全不同。
                    val reason = if (e.message?.contains("ENOSPC") == true) "enospc" else "io"
                    Log.w(TAG, "读流失败（$reason）$uri", e)
                    skipped += rejected(uri, index, reason)
                } catch (e: Exception) {
                    Log.w(TAG, "未知失败 $uri", e)
                    skipped += rejected(uri, index, "io")
                }
            }

            hashMapOf(
                "status" to "ok",
                "files" to files,
                "skipped" to skipped,
            )
        }

    /** 单个 URI → 缓存文件。超限 / 空文件抛 [SkipFile]，其余异常原样上抛由 [stageAll] 映射。 */
    private fun stageOne(uri: Uri, index: Int, budget: Long): StagedFile {
        val name = displayName(uri, index)
        val mime = mimeOf(uri)
        val dir = File(cacheDir, ATT_DIR).apply { if (!isDirectory) mkdirs() }
        // 文件名前缀取 uri 摘要：同名不同路径的两个 a.kt 不会互相覆盖，
        // 同一个 uri 重复选到也命中同一个文件（Dart 侧按 path 去重能生效）。
        val dest = File(dir, "${sha1(uri.toString()).take(10)}_$name")
        val cap = min(SINGLE_LIMIT, budget)
        var written = 0L

        try {
            val input = contentResolver.openInputStream(uri)
                ?: throw FileNotFoundException("provider 返回空流：$uri")
            input.use { src ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(COPY_BUFFER)
                    while (true) {
                        val read = src.read(buf)
                        if (read < 0) break
                        written += read
                        if (written > cap) {
                            // 卡在单文件上限报 oversize，卡在批累计上限报 batch_full：
                            // 两种提示语不一样（"单个文件太大" vs "一次太多了"）。
                            throw SkipFile(if (cap < SINGLE_LIMIT) "batch_full" else "oversize")
                        }
                        out.write(buf, 0, read)
                    }
                }
            }
            // 0 字节的文件当附件没有意义（Dart 侧也显示不出任何信息），
            // 与其给它一条空记录，不如按"这个文件是空的"退回去。
            if (written == 0L) throw SkipFile("empty")
        } catch (t: Throwable) {
            // 半成品必须删干净：留着的话 Dart 侧看到文件存在却读不全，还白占 /cache。
            dest.delete()
            throw t
        }

        return StagedFile(
            map = hashMapOf(
                "path" to dest.absolutePath,
                "name" to name,
                "mime" to mime,
                // 用实际写入的字节数，不用 provider 自报的 SIZE（后者经常是 null 或错的）。
                "size" to written.toInt(),
            ),
            bytes = written,
        )
    }

    /** 文件名优先取 DISPLAY_NAME，拿不到才退回 uri 最后一段，最后才用 `文件_<序号>`。 */
    private fun displayName(uri: Uri, index: Int): String {
        val raw = runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    null
                } else {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                }
            }
        }.onFailure { Log.w(TAG, "查文件名失败 $uri", it) }.getOrNull()
        return sanitize(raw ?: uri.lastPathSegment ?: "文件_$index")
    }

    private fun mimeOf(uri: Uri): String =
        runCatching { contentResolver.getType(uri) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: "application/octet-stream"

    private fun isDirectoryUri(uri: Uri): Boolean = runCatching {
        contentResolver.getType(uri) == DocumentsContract.Document.MIME_TYPE_DIR
    }.getOrDefault(false)

    private fun rejected(uri: Uri, index: Int, reason: String): HashMap<String, Any?> = hashMapOf(
        "name" to displayName(uri, index),
        "reason" to reason,
    )

    private fun emptyPayload(status: String): HashMap<String, Any?> = hashMapOf(
        "status" to status,
        "files" to emptyList<Map<String, Any?>>(),
        "skipped" to emptyList<Map<String, Any?>>(),
    )

    // ------------------------------ 小工具 -----------------------------------

    /**
     * 文件名消毒：路径分隔符会让 `File(dir, name)` 直接跑出 cacheDir，
     * 控制字符会让某些 provider / 文件系统报 EINVAL。两者都换成下划线。
     */
    private fun sanitize(raw: String): String {
        val cleaned = raw
            .map { ch ->
                if (ch.isISOControl() || ch in FORBIDDEN_CHARS) '_' else ch
            }
            .joinToString("")
            .trim()
            .trimStart('.') // 别让 ".." 或 ".hidden" 变成奇怪的相对路径
        // 取尾部而不是头部：扩展名要留，Dart 侧靠它做类型白名单。
        return cleaned.takeLast(MAX_NAME_LEN).ifBlank { "file" }
    }

    private fun sha1(text: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** 已保存配置 → 通道用的 map。字段名与 Dart 侧约定一致（不加前缀、不改单复数）。 */
    private fun QyraConfig.toMap(): HashMap<String, Any?> = hashMapOf(
        "model" to model,
        "temperature" to temperature,
        "topP" to topP,
        "maxTokens" to maxTokens,
        "contextLength" to contextLength,
        "apiKey" to apiKey,
        "baseUrl" to baseUrl,
        // 契约里 getConfig 没列 mode，但模式确实存在 config 里；多带一个键对 Dart 无害，
        // 少了它"改模式时补推整包"就白推了。单方向的额外键，不改已有语义。
        "mode" to mode.id,
    )

    private class StagedFile(val map: HashMap<String, Any?>, val bytes: Long)

    /** 不是"出错"，是"按契约不能收"，因此带上 reason 而不是 message。 */
    private class SkipFile(val reason: String) : IOException(reason)

    private companion object {
        const val TAG = "QyraHost"

        const val CONTENT_SCHEME = "content"

        /** 附件临时目录名（在 cacheDir 下，系统清缓存会一起清掉，符合"用完即弃"）。 */
        const val ATT_DIR = "qyra_att"

        /** 单个附件上限 20MB。 */
        const val SINGLE_LIMIT = 20L * 1024 * 1024

        /** 单次选择 / 单次拖拽的累计上限 60MB。 */
        const val BATCH_LIMIT = 60L * 1024 * 1024

        /** 一次拖拽最多收 20 个 item。 */
        const val DRAG_MAX_ITEMS = 20

        const val DEFAULT_PICK_MAX = 10
        const val COPY_BUFFER = 64 * 1024
        const val MAX_NAME_LEN = 80

        val FORBIDDEN_CHARS = "/\\:*?\"<>|"
    }
}
