package com.qyra.ai.ui

import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.terminal.QyraTerminal
import com.qyra.ai.ui.components.QyraBrandMark
import com.qyra.ai.ui.components.QyraDeleteSessionDialog
import com.qyra.ai.ui.components.QyraDeleteSessionsDialog
import com.qyra.ai.ui.components.QyraMultiSelectBar
import com.qyra.ai.ui.components.QyraRenameSessionDialog
import com.qyra.ai.ui.components.QyraSessionActionSheet
import com.qyra.ai.ui.components.QyraSessionSearchField
import com.qyra.ai.ui.components.QyraSessionSlots
import com.qyra.ai.ui.components.qyraSessionGroups
import com.qyra.ai.ui.config.QyraBalanceApi
import com.qyra.ai.ui.config.QyraBalanceHub
import com.qyra.ai.ui.config.QyraBalanceState
import com.qyra.ai.ui.config.QyraConfig
import com.qyra.ai.ui.config.QyraModelOption
import com.qyra.ai.ui.config.QyraSkill
import com.qyra.ai.ui.config.modelLabel
import com.qyra.ai.ui.screens.ConfigPanelOverlay
import com.qyra.ai.ui.screens.SessionsScreen
import com.qyra.ai.ui.screens.SettingsScreen
import com.qyra.ai.ui.screens.TerminalScreen
import com.qyra.ai.ui.screens.WorkspaceScreen
import com.qyra.ai.ui.theme.MonoFont
import com.qyra.ai.ui.theme.QyraTokens
import com.qyra.ai.ui.theme.qyraStatusColor
import com.qyra.ai.ui.theme.qyraSurfaceIsLight
import io.flutter.embedding.android.FlutterView
import io.flutter.embedding.android.RenderMode
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 顶部导航的四个 Tab（2.2）。
 *
 * 与 2.1 的差别：这些页面原来藏在对话页的输入容器里，2.2 起**统一收进导航壳**，
 * 成为同一层级的平级入口；对话页仍是最左、默认选中的第一个。
 *
 * 2.4：Tab 从顶栏第二行搬进侧栏抽屉（顶栏那 52dp 让给模式切换与状态），
 * 但四个 Tab 本身、顺序、默认选中都没变 —— 只是换个地方点。
 */
enum class QyraTab(val id: String, val label: String, val icon: ImageVector) {
    Chat("chat", "对话", Icons.Rounded.Forum),
    Workspace("workspace", "工作台", Icons.Rounded.Dashboard),
    Terminal("terminal", "终端", Icons.Rounded.Terminal),
    Sessions("sessions", "会话", Icons.Rounded.ChatBubbleOutline);

    companion object {
        fun fromId(id: String?): QyraTab = entries.firstOrNull { it.id == id } ?: Chat
    }
}

/**
 * 运行模式（与 Flutter 侧 QyraMode 同 id）。
 *
 * 2.3 起在「模型与参数」面板里切换：切换后立刻通知 Flutter 换配色，
 * 并由宿主写入本机配置，重启后保持上次的选择。
 *
 * 2.4 起加了 [short]：顶栏的分段只有 152dp 宽、两格各约 72dp，
 * 「内置 DeepSeek」在这个格子里 12sp 就要 80dp，必被截；面板里还是用完整 [label]，
 * 顶栏这种"一格一个模式"的地方用短名。两处都指同一个模式，不存在第二份语义。
 */
enum class QyraMode(
    val id: String,
    val label: String,
    val status: String,
    val detail: String,
    /** 顶栏分段 / 状态胶囊用的短名。 */
    val short: String,
) {
    DeepSeek("deepseek", "内置 DeepSeek", "已接入", "不落地容器，模型与推理都在应用内置引擎里", "DeepSeek"),
    // AiQyll 是默认模式：它的定位是"动手执行"，不是"待接入的占位"。
    // 状态只描述现在能干什么，不替用户判断"完成度"。
    AiQyll("aiqyll", "AiQyll", "就绪", "本机终端与文件操作", "AiQyll");

    val colors: List<Color>
        get() = when (this) {
            DeepSeek -> listOf(Color(0xFF7A5CFF), Color(0xFF4E6BFF))
            AiQyll -> listOf(Color(0xFF0FA98F), Color(0xFF22D3EE))
        }

    companion object {
        fun fromId(id: String?): QyraMode = entries.firstOrNull { it.id == id } ?: AiQyll
    }
}

/**
 * 状态胶囊点的颜色：**已接入的用 Ok 绿，未接管的用 Warn 黄**。
 *
 * 2.5 之前 DeepSeek 也挂着 Warn/Caution 色 —— 那时它确实"未接入"。现在内置引擎
 * 已经是真链路（真接口、真 SSE），继续用警告色就是在用一个颜色骗人：
 * 橙点应该只留给"真的还不能用"的那条链路（AiQyll 的容器 / 终端 / 远程）。
 */
fun QyraMode.statusDot(): Color = QyraTokens.Ok

/**
 * 覆盖层面板（2.3）。
 *
 * 2.2 只有一个布尔 `settingsOpen`，2.3 起有两个面板：`Config`（模型与参数）与
 * `Settings`（外观 / 关于）。用一个可空的枚举而不是两个布尔，能保证**同时只有一个
 * 面板打开**这个不变量由类型本身兜住，不会出现两层遮罩叠在一起。
 */
enum class QyraPanel(val id: String) {
    Config("config"),
    Settings("settings");

    companion object {
        fun fromId(id: String?): QyraPanel? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 应用根（2.4 外壳重构）。
 *
 * 结构：**一行浮顶栏 + 三段抽屉 + 内容区 + 两个覆盖面板**。
 * · 手机：侧栏是 300dp 抽屉（菜单按钮 / 左缘滑出），Tab 只在抽屉里；
 * · 平板：侧栏常驻 264dp，顶栏内容收在 860dp 内居中。
 *
 * Tab 从顶栏撤到抽屉，是因为顶栏那 52dp 要优先给"模式切换 + 状态"这两个
 * **当前上下文**；页面导航是"换个地方"，属于低频，抽屉里点一下就走。
 *
 * 面板不是 Tab —— 抽屉底部快捷卡、对话页状态行、顶栏状态胶囊三处都能打开，
 * 保证响应式两档下入口都可用。
 */
@Composable
fun QyraRoot(
    engine: FlutterEngine,
    dark: Boolean,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    tab: QyraTab,
    onTabChange: (QyraTab) -> Unit,
    panel: QyraPanel?,
    onPanelChange: (QyraPanel?) -> Unit,
    mode: QyraMode,
    onModeChange: (QyraMode) -> Unit,
    config: QyraConfig,
    onConfigSave: (QyraConfig) -> Unit,
    /** 设置页拉到真实模型列表后交给宿主落盘（Composable 不直接碰 SharedPreferences）。 */
    onModelsSave: (List<QyraModelOption>) -> Unit,
    /** 技能库（设置页里的「技能」段）。 */
    skills: List<QyraSkill>,
    onSkillsSave: (List<QyraSkill>) -> Unit,
) {
    var drawerOpen by remember { mutableStateOf(false) }

    // 终端实例挂在 QyraRoot 上而不是 TerminalScreen 里：切 Tab 会让 TerminalScreen
    // 离开组合，实例要是跟着走，切回来历史就空了。
    val context = LocalContext.current
    val terminal = remember { QyraTerminal(File(context.filesDir, "terminal")) }
    // 只有 Activity 销毁（整个 QyraRoot 离开组合）才 dispose：那会杀进程、关线程池。
    DisposableEffect(terminal) { onDispose { terminal.dispose() } }

    // 壳层的提示通道（Snackbar）。会话列表接上 Dart 之后，"点了没反应"的假入口基本没了，
    // 但失败兜底（通道没接、Dart 抛异常）迟早要用一句实话交代，所以链路留着。
    // 用 Snackbar 而不是 Toast：Toast 在主线程之外排队、还会盖住底部输入区，
    // 而 Snackbar 就在壳层里，跟随窗口内边距，深浅色都跟着主题走。
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notice: (String) -> Unit = remember(scope, snackbarHostState) {
        { message -> scope.launch { snackbarHostState.showSnackbar(message) } }
    }

    // ---------------------------- 会话：数据在 Dart ----------------------------
    //
    // 消息与标题都只存在 Dart 侧（宿主不持有正文，也就没有第二份要同步的副本）。
    // 分工是单向的：
    // · Dart → 宿主：`sessions(items, activeId)` 推一整张**已排好序**的表，宿主整表替换；
    // · 宿主 → Dart：newSession / openSession(id) / deleteSession(id)，参数是裸 String。
    //
    // 为什么用"整表替换"而不是增量事件：列表上限 30 条，一次推全量比维护
    // 增/删/改三种事件的顺序问题便宜得多；也不会出现两边各记一份、对不上的情况。
    var sessions by remember { mutableStateOf<List<QyraSessionItem>>(emptyList()) }
    var activeSessionId by remember { mutableStateOf("") }

    // 2.8 会话管理状态。**全部挂在根上**，不在抽屉/会话页各自持有一份：
    // 两处是同一张表的两扇窗，各持一份就会出现"抽屉进入多选、切到会话页又退出多选"，
    // 而用户以为自己还在同一个操作里。
    var sessionQuery by remember { mutableStateOf("") }
    var multiSelect by remember { mutableStateOf(false) }
    var checkedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 长按打开的动作面板 / 重命名弹窗 / 待删列表：三者的目标都是"某一条或某几条"，
    // 用状态而不是回调里直接弹窗，才能在 LazyColumn 回收行之后依然稳定存在。
    var actionTarget by remember { mutableStateOf<QyraSessionItem?>(null) }
    var renameTarget by remember { mutableStateOf<QyraSessionItem?>(null) }
    var deleteTargets by remember { mutableStateOf<List<QyraSessionItem>>(emptyList()) }

    // --------------------------- ⊕：新建会话 ---------------------------
    //
    // 宿主没有消息状态（消息全在 Dart 里），所以拿不到"空/非空"和"N 条"。
    // · 宿主 → Dart：newSession / openSession / deleteSession 都发在 "qyra/host" 上，
    //   落到 Dart 已有的 handler，**arguments 给裸 String** —— Dart 侧按 String 收，
    //   包成 map 在那边解不出来，还不会报错，只会静默失败。
    // · Dart → 宿主：`sessions` 与 `cleared(count)` 走 "qyra/session"，只由壳层接。
    //
    // 为什么新建两个 MethodChannel 而不是改 MainActivity：主通道 "qyra/host" 上
    // 已有 Dart→宿主 的 handler，宿主收不到自己的回调；而 MainActivity 本轮的
    // 通道逻辑冻结（不许动）。同一个 messenger 上按名字建通道不会互相顶掉
    // （顶掉的只有"同名重复 setMethodCallHandler"），所以宿主这边只 invoke、不注册。
    val hostChannel = remember(engine) {
        MethodChannel(engine.dartExecutor.binaryMessenger, HOST_CHANNEL)
    }
    // clearSession 保留：它和「新建会话」不是一回事（一个是清空当前消息，一个是开新会话）。
    // 本轮 UI 上不再有它的入口（⊕ 与「＋ 新对话」都改发 newSession），但 cleared 回执
    // 那条链路还在跑，语义留在这里，免得下次要"清空当前会话"时又去重建一遍通道。
    @Suppress("unused")
    val clearSession: () -> Unit = remember(hostChannel) {
        // 没有结果回调：Dart 接没接、清没清，由 cleared 那条回来才算数。
        { hostChannel.invokeMethod("clearSession", null) }
    }
    val newSession: () -> Unit = remember(hostChannel) {
        { hostChannel.invokeMethod("newSession", null) }
    }
    val openSession: (String) -> Unit = remember(hostChannel) {
        { id -> hostChannel.invokeMethod("openSession", id) }
    }
    val deleteSession: (String) -> Unit = remember(hostChannel) {
        { id -> hostChannel.invokeMethod("deleteSession", id) }
    }
    // 2.8 三条新的宿主 → Dart 推送。
    //
    // 参数形态与前四条不同：重命名要带「哪个 id + 什么名字」两个值，置顶要带
    // 「哪个 id + 真或假」，批量删除要带一个 id 数组。裸 String 传不了，
    // 统一用 map / list —— Dart 侧那份 handler 要按同样的键解，两边都写在注释里。
    val renameSession: (String, String) -> Unit = remember(hostChannel) {
        { id, title -> hostChannel.invokeMethod("renameSession", mapOf("id" to id, "title" to title)) }
    }
    val setSessionPinned: (String, Boolean) -> Unit = remember(hostChannel) {
        { id, pinned -> hostChannel.invokeMethod("setSessionPinned", mapOf("id" to id, "pinned" to pinned)) }
    }
    val deleteSessions: (List<String>) -> Unit = remember(hostChannel) {
        { ids -> hostChannel.invokeMethod("deleteSessions", ids) }
    }

    // 回执文字 + 可见性分开两个状态：
    // · 文字留着 → 淡出那 240ms 里胶囊里还是有字的，不会"空着淡出"闪一下；
    // · 淡出结束后才把文字清空 → 读屏不会在树上摸到一条看不见的旧文案。
    var receipt by remember { mutableStateOf("") }
    var receiptVisible by remember { mutableStateOf(false) }
    DisposableEffect(engine) {
        val sessionChannel = MethodChannel(engine.dartExecutor.binaryMessenger, SESSION_CHANNEL)
        // 通道回调跑在平台通道线程，不是主线程。Compose 的 Snapshot 状态在后台线程写入
        // 不会可靠地触发重组（还会撞上 Snapshot 并发检查），所以先在线程里把参数解析成
        // 不可变 List，再 post 到主线程**一次性**写两个状态 —— 中途重组也不会读到半张表。
        val main = Handler(Looper.getMainLooper())
        sessionChannel.setMethodCallHandler { call, result ->
            when (call.method) {
                "cleared" -> {
                    // 用 Number 收再转 Int，而不是直接 argument<Int>()：
                    // StandardMessageCodec 对放得进 32 位的整数给 Integer、放不进给 Long，
                    // 直接要 Int 在极端情况下会 ClassCastException 把结果回调打崩。
                    val count = (call.argument<Any>("count") as? Number)?.toInt() ?: 0
                    // count = 0 说明 Dart 那边本来就是空的（它自己忽略了），此时不弹：
                    // 弹一条"0 条未保存"只会让人怀疑刚才点了个什么。
                    if (count > 0) {
                        main.post { receipt = "已开始新对话 · $count 条未保存" }
                    }
                    result.success(null)
                }
                "sessions" -> {
                    val items = parseSessions(call.argument<Any>("items"))
                    val active = call.argument<String>("activeId") ?: ""
                    main.post {
                        sessions = items
                        activeSessionId = active
                    }
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        }
        onDispose {
            // 丢掉还没执行的 post：通道都拆了，再写一次状态只会写进一个已废弃的 composition。
            main.removeCallbacksAndMessages(null)
            sessionChannel.setMethodCallHandler(null)
        }
    }
    // 2.4s 而不是 2.0s：13 字按中文读屏 5–6 字/秒要 2.2s 才念完，toast 又不能重读，
    // 2.0s 必截断（WCAG 2.2.1）。进 160 / 出 240，可见总计 2.8s。
    LaunchedEffect(receipt) {
        if (receipt.isNotEmpty()) {
            receiptVisible = true
            delay(RECEIPT_STAY_MS)
            receiptVisible = false
            // 等淡出走完再清文字（StandardMs = 240），否则胶囊会空着消失。
            delay(QyraTokens.StandardMs.toLong())
            receipt = ""
        }
    }

    // 返回键优先级：面板 → 侧边栏 → 交给系统（退出）。面板必须优先，否则在面板里
    // 按返回会直接退出应用，参数还没保存就丢了。
    BackHandler(enabled = panel != null) { onPanelChange(null) }
    BackHandler(enabled = panel == null && drawerOpen) { drawerOpen = false }
    // 多选态要有自己的返回语义：不接管的话按一次返回会直接关掉抽屉（甚至退出 App），
    // 而用户只是想退出多选。
    BackHandler(enabled = panel == null && multiSelect) {
        multiSelect = false
        checkedIds = emptySet()
    }
    // 动作面板优先级最高：它盖在最上层，返回应该先关它。
    BackHandler(enabled = actionTarget != null) { actionTarget = null }

    // --------------------------- 过滤与分组 ---------------------------
    //
    // 会话上限 30 条，直接算比维护"何时该失效"便宜得多。
    // 过滤在宿主本地做（标题 + 正文摘要），不打通道往返：每敲一个字去问一次 Dart
    // 会在输入法连击下排队，表现是搜索框里的字比手指慢半拍。
    val visibleSessions = remember(sessions, sessionQuery) {
        val q = sessionQuery.trim()
        if (q.isEmpty()) sessions else sessions.filter { it.matches(q) }
    }
    val sessionGroups = remember(visibleSessions) { groupSessions(visibleSessions) }

    val slots = QyraSessionSlots(
        query = sessionQuery,
        onQueryChange = { sessionQuery = it },
        multiSelect = multiSelect,
        checked = checkedIds,
        onToggleCheck = { id ->
            checkedIds = if (id in checkedIds) checkedIds - id else checkedIds + id
        },
        onOpen = { item ->
            openSession(item.id)
            // 打开会话必须同时切回对话页：否则页面内容纹丝不动，只有 Dart 内部
            // 换了会话，看起来像"点了没反应"。
            onTabChange(QyraTab.Chat)
        },
        onLongPress = { item -> actionTarget = item },
    )
    val exitMultiSelect: () -> Unit = {
        multiSelect = false
        checkedIds = emptySet()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackground(dark)),
    ) {
        val tablet = maxWidth >= QyraTokens.TabletBreakpoint

        Row(modifier = Modifier.fillMaxSize()) {
            // 平板：侧边栏常驻，内容区让出宽度。
            if (tablet) {
                Sidebar(
                    tab = tab,
                    mode = mode,
                    // 侧栏底部的「模型与参数」快捷入口要显示当前模型名，直接透传已保存的配置。
                    modelName = modelLabel(config.model),
                    onBalanceRefresh = { QyraBalanceHub.refresh(config) },
                    groups = sessionGroups,
                    total = sessions.size,
                    activeId = activeSessionId,
                    slots = slots,
                    onTab = onTabChange,
                    onSelectAll = {
                        checkedIds = if (checkedIds.size == visibleSessions.size) {
                            emptySet()
                        } else {
                            visibleSessions.map { it.id }.toSet()
                        }
                    },
                    onCancelMultiSelect = exitMultiSelect,
                    onDeleteChecked = {
                        deleteTargets = sessions.filter { it.id in checkedIds }
                    },
                    onConfig = { onPanelChange(QyraPanel.Config) },
                    onSettings = { onPanelChange(QyraPanel.Settings) },
                    onNewSession = newSession,
                    onNotice = notice,
                    modifier = Modifier
                        // 264 是平板常驻档的定稿值，故意和手机抽屉的 300 不同：
                        // 常驻侧栏吃的是内容区宽度，能省就省。
                        .width(264.dp)
                        .fillMaxHeight(),
                )
            }

            Column(modifier = Modifier.fillMaxSize()) {
                TopNavBar(
                    mode = mode,
                    tablet = tablet,
                    onModeChange = onModeChange,
                    onMenu = { drawerOpen = true },
                    onNewSession = newSession,
                )
                TabContent(
                    engine = engine,
                    tab = tab,
                    mode = mode,
                    /** 工作台要显示真实在用的模型，不能写死型号。 */
                    modelName = modelLabel(config.model),
                    terminal = terminal,
                    groups = sessionGroups,
                    total = sessions.size,
                    activeId = activeSessionId,
                    slots = slots,
                    onNewSession = newSession,
                    onSelectAll = {
                        checkedIds = if (checkedIds.size == visibleSessions.size) {
                            emptySet()
                        } else {
                            visibleSessions.map { it.id }.toSet()
                        }
                    },
                    onCancelMultiSelect = exitMultiSelect,
                    onDeleteChecked = {
                        deleteTargets = sessions.filter { it.id in checkedIds }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // 手机：抽屉 + 遮罩
        if (!tablet) {
            AnimatedVisibility(
                visible = drawerOpen,
                enter = fadeIn(tween(QyraTokens.QuickMs)),
                exit = fadeOut(tween(QyraTokens.QuickMs)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        // 抽屉已经是不透明的，遮罩只负责"把页面压下去一层"：
                        // 0.48 会把页面压成一块死黑，反而看不出抽屉与页面的层次。
                        .background(Color.Black.copy(alpha = 0.32f))
                        .clickable { drawerOpen = false },
                )
            }
            AnimatedVisibility(
                visible = drawerOpen,
                enter = slideInHorizontally(tween(QyraTokens.EmphasizedMs)) { -it },
                exit = slideOutHorizontally(tween(QyraTokens.StandardMs)) { -it },
            ) {
                Sidebar(
                    tab = tab,
                    mode = mode,
                    modelName = modelLabel(config.model),
                    onBalanceRefresh = { QyraBalanceHub.refresh(config) },
                    groups = sessionGroups,
                    total = sessions.size,
                    activeId = activeSessionId,
                    slots = slots,
                    onTab = {
                        onTabChange(it)
                        drawerOpen = false
                    },
                    onSelectAll = {
                        checkedIds = if (checkedIds.size == visibleSessions.size) {
                            emptySet()
                        } else {
                            visibleSessions.map { it.id }.toSet()
                        }
                    },
                    onCancelMultiSelect = exitMultiSelect,
                    onDeleteChecked = {
                        deleteTargets = sessions.filter { it.id in checkedIds }
                    },
                    onConfig = {
                        drawerOpen = false
                        onPanelChange(QyraPanel.Config)
                    },
                    onSettings = {
                        drawerOpen = false
                        onPanelChange(QyraPanel.Settings)
                    },
                    // 抽屉里的「＋ 新对话」发 newSession（开新的一条），不再清空当前会话。
                    // 顺手收起抽屉：Dart 推回来的新列表要在抽屉里看得见才不会点第二下。
                    onNewSession = {
                        newSession()
                        drawerOpen = false
                    },
                    onNotice = notice,
                    modifier = Modifier
                        .width(QyraTokens.DrawerW)
                        .fillMaxHeight(),
                )
            }
        }

        // ⊕ 回执：顶栏下沿 8dp、水平居中。容器**常驻树上**（不是 if(visible) 增删）：
        // 部分 TalkBack 只在"节点已存在、文字变化"时才播报，插入即显示再摘掉的话，
        // 最坏结果是视觉闪了一下、读屏一声不响 —— 而这条恰好是本方案里唯一
        // "视觉有、听觉无"的信息。所以这里只切文字与 alpha，节点本身不增删。
        val receiptAlpha = animateFloatAsState(
            targetValue = if (receiptVisible) 1f else 0f,
            // 进 160（QuickMs）/ 出 240（StandardMs）：出现要利落，消失要收敛。
            animationSpec = tween(if (receiptVisible) QyraTokens.QuickMs else QyraTokens.StandardMs),
            label = "receiptAlpha",
        )
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        SessionReceipt(
            text = receipt,
            alpha = receiptAlpha.value,
            topInset = statusTop,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        // 设置覆盖页：盖住导航与内容，返回箭头/返回键关闭。
        AnimatedContent(
            targetState = panel == QyraPanel.Settings,
            transitionSpec = {
                (fadeIn(tween(QyraTokens.StandardMs)) +
                    slideInVertically(tween(QyraTokens.EmphasizedMs)) { it / 14 })
                    .togetherWith(
                        fadeOut(tween(QyraTokens.PressMs)) +
                            slideOutVertically(tween(QyraTokens.StandardMs)) { it / 14 },
                    )
            },
            label = "settings",
        ) { open ->
            if (!open) {
                Spacer(Modifier.fillMaxSize())
            } else {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.statusBars),
                    ) {
                        SettingsHeader(mode = mode, onClose = { onPanelChange(null) })
                        SettingsScreen(
                            dark = dark,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            // 模式切换已搬到「模型与参数」面板，设置页只显示当前值。
                            mode = mode,
                            config = config,
                            onConfigSave = onConfigSave,
                            onModelsSave = onModelsSave,
                            skills = skills,
                            onSkillsSave = onSkillsSave,
                            onInsertSkill = { skill ->
                                // 插入之后必须**关掉设置页并回到对话页**：不切的话用户
                                // 只看到设置页动都没动，会以为按钮没反应，再点一次就插了两遍。
                                hostChannel.invokeMethod("insertText", skill.prompt)
                                onPanelChange(null)
                                onTabChange(QyraTab.Chat)
                            },
                        )
                    }
                }
            }
        }

        // 模型与参数面板：手机半屏抽屉 / 平板右侧侧栏（形态由 ConfigPanelOverlay 内部按 tablet 分档）。
        ConfigPanelOverlay(
            visible = panel == QyraPanel.Config,
            tablet = tablet,
            mode = mode,
            config = config,
            onModeChange = onModeChange,
            onSave = onConfigSave,
            onClose = { onPanelChange(null) },
        )

        // 放在最后 = 画在最上层：面板开着的时候点"未接入"的入口，提示也要看得见。
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(QyraTokens.GapLg),
        )

        // --------------------------- 会话动作（2.8） ---------------------------
        //
        // 三层浮层都挂在根 Box 上，而不是行或列表里：LazyColumn 会回收行，
        // 状态跟着行走的话，滑出屏幕一屏再滑回来，弹窗就凭空消失了。
        val target = actionTarget
        if (target != null) {
            QyraSessionActionSheet(
                title = target.title,
                pinned = target.pinned,
                mode = mode,
                onRename = { renameTarget = target },
                onTogglePin = { setSessionPinned(target.id, !target.pinned) },
                onMultiSelect = {
                    // 进入多选时**顺手把这一条勾上**：长按的那一条几乎一定是要操作的对象，
                    // 进来让用户再点一次是白费一步。
                    multiSelect = true
                    checkedIds = setOf(target.id)
                },
                onDelete = { deleteTargets = listOf(target) },
                onDismiss = { actionTarget = null },
            )
        }

        val renaming = renameTarget
        if (renaming != null) {
            QyraRenameSessionDialog(
                initial = renaming.title,
                onConfirm = { title ->
                    renameTarget = null
                    renameSession(renaming.id, title)
                },
                onDismiss = { renameTarget = null },
            )
        }

        val toDelete = deleteTargets
        if (toDelete.isNotEmpty()) {
            if (toDelete.size == 1) {
                // 单条沿用原来那个"标题加粗嵌进句子"的弹窗：说清删的是哪一条，
                // 比说"删 1 条"有用得多。
                QyraDeleteSessionDialog(
                    title = toDelete.first().title,
                    onConfirm = {
                        deleteTargets = emptyList()
                        deleteSession(toDelete.first().id)
                        exitMultiSelect()
                    },
                    onDismiss = { deleteTargets = emptyList() },
                )
            } else {
                QyraDeleteSessionsDialog(
                    count = toDelete.size,
                    onConfirm = {
                        deleteTargets = emptyList()
                        deleteSessions(toDelete.map { it.id })
                        exitMultiSelect()
                    },
                    onDismiss = { deleteTargets = emptyList() },
                )
            }
        }
    }
}

/**
 * 顶栏材质：白 6% 填充 + 白 8% 发丝线（深色档）。
 *
 * 为什么不用模糊表达层级：深色底（#0B0E14）上是静态渐变，模糊每帧采样换不来任何信息。
 * 一格"半透明白 + 一道 0.8dp 边"就够把控件从渐变里托起来。
 *
 * 为什么必须分深浅两档（不能一套 alpha 硬套）：浅色页面底色 #F6F7FB 上，
 * 白 6% 叠出来和页面差 1.02:1 —— 控件等于消失。所以：
 * · 深色：fill 白 .06 / 线 白 .08 / **0 投影**（深底投影对比≈0，只会糊边）
 * · 浅色：fill 白 .90 / 线 onSurface .10 / **2dp 投影**
 * 浅色下边界由"比页面更白 + 投影"共同承担；不追求把描边做到 3:1
 * （那要 onSurface .50，实线边框，玻璃感全没了）。
 *
 * 做成 Modifier 扩展而不是 Composable 包装：调用点要自己决定圆角和高宽，
 * 包一层 Box 反而会把尺寸约束搞成两层。
 */
@Composable
internal fun Modifier.pillPanel(
    shape: Shape,
    /** 传 null 走主题默认；只有"回执胶囊"这类需要比 pill 厚一档的才自己指定。 */
    fill: Color? = null,
    hairline: Color? = null,
): Modifier {
    val light = qyraSurfaceIsLight()
    val fillColor = fill ?: if (light) Color.White.copy(alpha = 0.90f) else Color.White.copy(alpha = 0.06f)
    val lineColor = hairline ?: hairlineColor()
    return this
        // 先投影再 clip：投影是画在形状外面的，clip 之后加就看不见了。
        .then(if (light) Modifier.shadow(elevation = 2.dp, shape = shape) else Modifier)
        .clip(shape)
        .background(fillColor, shape)
        .border(0.8.dp, lineColor, shape)
}

/**
 * 发丝线颜色（分隔线、抽屉右缘那道 1dp 都用它）。
 *
 * 深色白 10%：2.4 的 8% 在 `#1B2231` 的抽屉面上只剩 1.3:1，等同没画；
 * 浅色换成 `onSurface@10%` —— 白线画在白底上什么都看不见。
 */
@Composable
internal fun hairlineColor(): Color = if (qyraSurfaceIsLight()) {
    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
} else {
    QyraTokens.HairlineDark
}

/**
 * 三级文字色：占位符、说明、等宽小字。
 *
 * 深色 `#8792A8`（6.2:1）/ 浅色 `onSurfaceVariant`。**不再用二级色兼三级**：
 * 两者同色时，说明文字会和正文抢注意力，一屏里就分不出"哪句必须读"。
 */
@Composable
private fun qyraMutedColor(): Color = if (qyraSurfaceIsLight()) {
    MaterialTheme.colorScheme.onSurfaceVariant
} else {
    QyraTokens.OnDarkMuted
}

/**
 * 顶部导航：**一行 52dp 浮控件**，不铺背景。
 *
 * 2.4 把原来的两行（48dp 身份行 + Tab 胶囊行 + 分隔线 ≈ 95dp）压成一行，
 * 省下的 43dp 全给内容区。顶栏只留"此刻最常动的两件事"：侧栏、模式切换，
 * 加一颗 ⊕（新建会话）。
 *
 * 品牌 mark + 字标（26 + 8 + 17sp ≈ 98dp）被删掉 —— 它们是分段能挤进顶栏的唯一预算来源；
 * 品牌在抽屉顶部、设置页头部、启动图标都还有露出，顶栏不再重复一遍。
 *
 * 2.4 第二次收敛：顶栏那颗状态胶囊**删掉** —— 同一句"未接入/未接管"一屏出现三次
 * 是文案疲劳，读屏还会连听三遍。状态只在对话页 Dock 的胶囊上出现（那里同时是
 * 「模型与参数」入口，用户真正会看的位置）。于是这一行的固定宽度落到 260dp：
 * 12+34+8+152+…+34+12，320dp 的屏也放得下，不需要任何窄屏退化分支。
 *
 * 也不能用 Scaffold / 带背景的容器：顶栏是"浮"在页面渐变上的，一旦有矩形底色，
 * 渐变上方会切出一条硬边，整个玻璃感就破了。
 */
@Composable
private fun TopNavBar(
    mode: QyraMode,
    tablet: Boolean,
    onModeChange: (QyraMode) -> Unit,
    onMenu: () -> Unit,
    onNewSession: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        // 平板：内容宽收到 860 并居中，控件尺寸一个不改 —— 宽屏上只是两侧留白变多。
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Row(
                modifier = Modifier
                    // widthIn 必须在 fillMaxWidth 之前：先夹住 max 约束，fill 再吃掉它。
                    // 反过来（fill 在前）min = max = 父宽，860 会被 min 顶掉，等于没夹。
                    .widthIn(max = QyraTokens.MaxContentWidth)
                    .fillMaxWidth()
                    .height(QyraTokens.BarHeight)
                    // 左右都是 12 而不是 16：圆钮热区比视觉宽 4dp（见 TopIconButton），
                    // 12 + 4 = 视觉上距屏幕边 16 —— 热区可以外扩，观感不能缩水。
                    .padding(horizontal = QyraTokens.GapMd),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 平板侧栏常驻，菜单按钮无事可做 —— 留着就是一颗点了没反应的钮。
                if (!tablet) {
                    // 三档层级里最低的一档：只有线性图标，不画容器。
                    TopIconButton(
                        icon = Icons.Rounded.Menu,
                        label = "打开侧边栏",
                        onClick = onMenu,
                        iconTint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.60f),
                        bare = true,
                    )
                    Spacer(Modifier.width(QyraTokens.GapXxs))
                }

                // 分段：上限 152，宽屏上恒为 152；只有极窄屏（<300dp）才会被 weight 压到更小。
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    ModeSegment(
                        mode = mode,
                        onModeChange = onModeChange,
                        modifier = Modifier
                            .widthIn(max = 152.dp)
                            .fillMaxWidth(),
                    )
                }

                // 4dp 补的是 ⊕ 热区向左的外扩，视觉间隙才是 8dp。
                Spacer(Modifier.width(QyraTokens.GapXs))
                TopIconButton(
                    icon = Icons.Rounded.Add,
                    label = "新建会话",
                    onClick = onNewSession,
                    // 三档里唯一实心 accent：新建会话是这一屏的主操作。
                    filled = mode.colors,
                    // Compose 没有 Flutter 的 hint 槽位，最接近的是 stateDescription：
                    // 读屏念成"新建会话，开一条新的并切过去，按钮"。
                    hint = "开一条新的并切过去",
                    scaleOnPress = true,
                )
            }
        }
    }
}

/**
 * 模式分段：两格等宽，高亮块靠 tween 滑过去。
 *
 * 轨道高 34、圆角 10、内距 4 —— 和沐云杪那颗「常规|AI」同一套骨架，
 * 只是把选项换成 Qyra 自己的两个执行模式。字号 12sp **定死**：顶栏总共 52dp，
 * 一降字号就和状态胶囊的 12sp 打架，层级反而更糊。
 *
 * 为什么用"滑动的实心块"而不是"两格各自淡入淡出"：模式切换本质是空间位移（左→右），
 * 用位移表达，用户能看懂"我把档位拨过去了"。
 */
@Composable
private fun ModeSegment(
    mode: QyraMode,
    onModeChange: (QyraMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val modes = QyraMode.entries
    val cellShape = RoundedCornerShape(QyraTokens.RadiusSm - 4.dp)
    BoxWithConstraints(
        modifier = modifier
            .height(QyraTokens.Ctrl)
            .pillPanel(RoundedCornerShape(QyraTokens.RadiusSm))
            // 内距 4：高亮块四周留出 4dp 的轨道，视觉上像"凹槽里的一块滑块"。
            .padding(QyraTokens.GapXs),
    ) {
        // padding 之后的 maxWidth 就是轨道内宽，除以格数即每格宽（2 格）。
        val cell = maxWidth / modes.size
        val target = modes.indexOf(mode).coerceAtLeast(0)
        // 240ms = StandardMs，和抽屉、Tab 过场同一档；比 340ms 短，因为位移只有 60dp 左右，
        // 再慢就显得黏手。
        val slide = animateFloatAsState(
            targetValue = target.toFloat(),
            animationSpec = tween(QyraTokens.StandardMs),
            label = "modeSlide",
        )
        Box(
            modifier = Modifier
                .width(cell)
                .fillMaxHeight()
                .offset(x = cell * slide.value)
                .clip(cellShape)
                .background(Brush.linearGradient(mode.colors)),
        )
        // selectableGroup：读屏会把两格当成"一组单选"，先说"1/2、2/2"再念名字，
        // 否则两个独立的 Tab 听起来像两个互不相干的按钮。
        Row(
            modifier = Modifier
                .fillMaxSize()
                .semantics { selectableGroup() },
        ) {
            modes.forEachIndexed { index, m ->
                val selected = m == mode
                // 语义串 = 名字 + 状态（选中那格再带序号）：状态**只在语义层**，不占宽度。
                // 理由：分段是跨四个 Tab 都可见的唯一状态出口 —— 工作台/终端页内有各自的状态，
                // 切到会话页就什么都没有了。视觉上省掉的这几个字，读屏不能再省。
                // 「已选中」没写进这里：`selected = true` 已经会让读屏念一遍，
                // 写进 description 会变成"已选中，已选中，标签页"。
                val spoken = if (selected) {
                    "${m.short}，${m.status}，${index + 1}/${modes.size}"
                } else {
                    "${m.short}，${m.status}"
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(cellShape)
                        .clickable(
                            // 换引擎 ≠ 换页：分段只切换执行链路与配色，页面结构不变。
                            // 用 Tab 会让读屏承诺"切过去是一页新内容"，预期错配比朗读不稳更伤；
                            // 单选语义（RadioButton + selected）才是这组控件的真相。
                            role = Role.RadioButton,
                            // 读屏只在"切换"时说完整句；已选中的那格没有动作，不给假动作名。
                            onClickLabel = if (selected) null else "切换到 ${m.short} 模式",
                            // 点已选中的格不产生任何状态变更：onModeChange 会顺手把整包
                            // config 推给 Flutter，白跑一趟还会让对话页重绘一次。
                            onClick = { if (!selected) onModeChange(m) },
                        )
                        .semantics {
                            this.selected = selected
                            // 设了 description 就用它顶掉下面 Text 的语义，避免"DeepSeek"被念两遍。
                            contentDescription = spoken
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        // 视觉仍是短名：状态不占宽度，格子里写全「DeepSeek · 未接入」会立刻被 ellipsis。
                        text = m.short,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * ⊕ 的回执胶囊（2.4）：顶栏下沿 8dp、水平居中、高 32、Stadium、13sp 无图标。
 *
 * 材质刻意只比状态胶囊「厚 2%」（fill 白 .10 / 线 白 .12）：事件与属性要有层级差，
 * 但不该换色 —— 换色会让人以为是第二种状态。
 *
 * 两个实现要点（错了这条就白做）：
 * 1. **容器常驻树上**：liveRegion 在节点插入的同一帧不一定触发朗读，部分 TalkBack
 *    只在"节点已存在、文字变化"时播报。所以这里永远画一个节点，只切文字与 alpha，
 *    不用 `if (visible)` 增删。不可见时 alpha = 0、文字 = ""，不占布局以外的任何东西。
 * 2. **视觉串与语义串是同一个 String**：不给外层设 contentDescription / label
 *    （多数读屏会连内层 Text 一起念，2.4s 内念两句等于什么都没听清）。
 *    mergeDescendants 把 Text 并进这个 liveRegion 节点，文字一变就播报。
 */
@Composable
private fun SessionReceipt(
    text: String,
    alpha: Float,
    topInset: Dp,
    modifier: Modifier = Modifier,
) {
    val light = qyraSurfaceIsLight()
    Box(
        modifier = modifier
            // 顶栏总高 = 状态栏内边距 + 52，回执挂在它下沿 8dp。
            .padding(top = topInset + QyraTokens.BarHeight + QyraTokens.GapSm)
            // 进：从下方 4dp 浮上来；出：往下 4dp 沉回去。位移跟着 alpha 走，一个动画两件事。
            .offset(y = 4.dp * (1f - alpha))
            .alpha(alpha)
            .height(32.dp)
            .pillPanel(
                shape = CircleShape,
                // 只比 pill 厚一档，深浅两档的"厚"用同一套相对关系表达：
                // 深色 .06 → .10（+4%），浅色 .90 → .98（+8% 的白，方向一样是"更实"）。
                fill = if (light) Color.White.copy(alpha = 0.98f) else Color.White.copy(alpha = 0.10f),
                hairline = if (light) {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
                } else {
                    Color.White.copy(alpha = 0.12f)
                },
            )
            .padding(horizontal = QyraTokens.GapMd)
            // 语义要挂在**常驻**的这颗节点上，而不是里面的 Text。
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * 顶栏圆钮：视觉 34dp，热区 42×44。
 *
 * 为什么横向只外扩 4dp：相邻控件的中心距是 34 + 8 = 42dp。热区若做成 44 宽，
 * 两颗圆钮就会互相压 2dp —— 点在缝上算谁的说不清（这是"零重叠"的硬要求）。
 * 42 宽刚好首尾相接；垂直方向顶栏有富余，扩到 44，把 34dp 的视觉目标抬到接近
 * 44 的可点高度。
 *
 * [scaleOnPress]：按压 scale 0.92 / 90ms。只给"做事"的钮用（⊕）；
 * 菜单给按压反馈会抢注意力，而且它开的是抽屉，抽屉本身已经在动。
 * 注意：缩放加在视觉层，热区不变 —— 热区跟着缩会让手指边缘点击落空。
 */
@Composable
private fun TopIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    /** 最接近 Flutter `hint` 的口径：读屏在动作名之后补一句说明。 */
    hint: String? = null,
    scaleOnPress: Boolean = false,
    /**
     * 传入模式色 = 这一颗是**本屏唯一的主操作**（⊕ 新建会话）：实心渐变 + 同色光晕。
     * 顶栏三件靠"填充方式"分三级 —— 实心（⊕）/ 容器（分段）/ 纯线性图标（☰），
     * 不靠字号，字号一改就和分段里的 12sp 打架。
     */
    filled: List<Color>? = null,
    /** 连容器都不画：只留一颗图标（☰）。层级最低，但触控尺寸不变。 */
    bare: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (scaleOnPress && pressed) 0.92f else 1f,
        animationSpec = tween(QyraTokens.PressMs),
        label = "ctrlPress",
    )
    Box(
        modifier = Modifier
            .size(width = 42.dp, height = 44.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            // 动作名留在 Icon 的 contentDescription 上（读屏先说"新建会话，按钮"），
            // 这里只往 stateDescription 里补"演示数据"这类说明 —— 参数命名故意不叫
            // stateDescription，免得和属性同名，`this.stateDescription = stateDescription`
            // 变成自赋值、提示永远不生效。
            .semantics {
                if (hint != null) stateDescription = hint
            },
        contentAlignment = Alignment.Center,
    ) {
        // 视觉层比热区小一圈：34 的圆 + pill 材质，可点范围不改变控件观感尺寸。
        val visual = Modifier.size(QyraTokens.Ctrl).scale(scale).then(
            when {
                filled != null -> Modifier
                    .shadow(10.dp, CircleShape, ambientColor = filled.last().copy(alpha = 0.5f), spotColor = filled.last().copy(alpha = 0.5f))
                    .background(Brush.linearGradient(filled), CircleShape)
                bare -> Modifier
                else -> Modifier.pillPanel(CircleShape)
            },
        )
        Box(modifier = visual, contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(QyraTokens.CtrlIcon),
                tint = if (filled != null) Color.White else iconTint,
            )
        }
    }
}

/**
 * 把 Dart 推来的 `items` 解成宿主列表。
 *
 * 逐条防御：字段缺失、类型不对、id 为空 —— 一律**只跳过这一条**，不抛、也不吞整张表。
 * 一条脏数据不该让其余 29 条会话在抽屉里集体消失，那看起来像"引擎挂了"，
 * 而真实原因只是某一条的 title 是 null。
 */
private fun parseSessions(raw: Any?): List<QyraSessionItem> {
    val list = raw as? List<*> ?: return emptyList()
    return list.mapNotNull { entry ->
        val map = entry as? Map<*, *> ?: return@mapNotNull null
        // id 是唯一的指代：后面 openSession / deleteSession 都靠它，缺了这条就没法用。
        val id = map["id"] as? String
        if (id.isNullOrEmpty()) return@mapNotNull null
        QyraSessionItem(
            id = id,
            // 标题可能还没生成（Dart 侧是异步摘要），空标题在行里会变成一个空洞，
            // 这里兜一个中性词 —— 不猜内容，也不让布局塌掉。
            title = (map["title"] as? String)?.takeIf { it.isNotBlank() } ?: "未命名会话",
            // 用 Number 再转：Dart 的 int 在 32 位内给 Integer、超出给 Long，
            // 直接要 Long/Int 都可能 ClassCastException。
            updatedAt = (map["updatedAt"] as? Number)?.toLong() ?: 0L,
            count = (map["count"] as? Number)?.toInt() ?: 0,
            // 未知 modeId 一律落到 DeepSeek（也是 QyraMode.fromId 的默认档）：
            // 会话的配色不能因为一个新枚举值就整片空白。
            mode = if (map["modeId"] as? String == QyraMode.AiQyll.id) {
                QyraMode.AiQyll
            } else {
                QyraMode.DeepSeek
            },
            // 2.8：置顶与正文摘要跟着一起来。缺字段一律当"没置顶 / 没摘要"，
            // 老版本 Dart 推来的表结构里没有这两项，不能因此丢整条会话。
            pinned = map["pinned"] == true,
            excerpt = (map["excerpt"] as? String)?.trim().orEmpty(),
        )
    }
}

/**
 * 侧边栏 / 抽屉 —— **同一套组合函数，两档只差宽度**（手机 300dp 抽屉、平板 264dp 常驻）。
 *
 * 三段：**品牌 + Tab + 搜索**（去哪）/ **会话列表**（有什么）/ **底部两卡**（怎么调）。
 *
 * 2.4 删掉了「主要」「配置」两个分组标题、底部模式徽标、以及原来那个 SidebarItem 列表：
 * 分组标题在两三项的时候纯属噪音；模式已经在顶栏分段和状态胶囊上写着，
 * 抽屉里再来第三个"当前模式"只会让人怀疑哪个才是真的。
 *
 * 尺寸：所有行/卡片高度都来自 QyraTokens，宽度由外面传的 modifier 决定，
 * 所以手机抽屉与平板侧栏不会各自长歪。
 */
@Composable
private fun Sidebar(
    tab: QyraTab,
    mode: QyraMode,
    modelName: String,
    /** 点「余额」那行时向服务商查一次（命中缓存不重复请求的判据在 QyraBalanceHub）。 */
    onBalanceRefresh: () -> Unit,
    /** 已过滤 + 已分组的结果（QyraRoot 算好传进来，抽屉与会话页共用同一份）。 */
    groups: List<QyraSessionGroup>,
    /** 未过滤的总条数，只用于空态判断与文案。 */
    total: Int,
    activeId: String,
    slots: QyraSessionSlots,
    onTab: (QyraTab) -> Unit,
    onSelectAll: () -> Unit,
    onCancelMultiSelect: () -> Unit,
    onDeleteChecked: () -> Unit,
    onConfig: () -> Unit,
    onSettings: () -> Unit,
    onNewSession: () -> Unit,
    /**
     * 壳层 Snackbar 的入口。本轮会话动作都有了真实去处，暂时没有需要提示的失败；
     * 参数保留是因为"会话操作失败"这类兜底话术还要经过壳层（见 QyraRoot 的 notice），
     * 现在删掉，下次加回来就要连着改两处调用。
     */
    onNotice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 抽屉容器：**不透明** surfaceVariant（#1B2231）+ 右缘发丝线，不用投影。
    //
    // 2.4 用的是 surface@86%，深色下背后的渐变标题与三张预设卡会透上来，
    // 和抽屉里的文字叠成两层字 —— 这不是"玻璃感"，是可读性事故。
    // 抽屉是"盖住页面"的容器，玻璃只留给顶栏那种浮件。
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(topEnd = QyraTokens.RadiusLg, bottomEnd = QyraTokens.RadiusLg))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        // 内边距由每一段自己带，不放在外层 Column 上：会话列表要贴到距边 8 才像卡片，
        // 而品牌行 / Tab / 搜索框要 16；写在外层就得给列表做负边距去抵。
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars),
        ) {
            Spacer(Modifier.height(QyraTokens.GapMd))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(QyraTokens.BrandRow)
                    .padding(horizontal = QyraTokens.GapLg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QyraBrandMark(size = 30.dp)
                Spacer(Modifier.width(QyraTokens.GapSm))
                BrandWordmark()
            }
            Spacer(Modifier.height(QyraTokens.GapMd))

            TabStrip(
                tab = tab,
                mode = mode,
                onTab = onTab,
                modifier = Modifier.padding(horizontal = QyraTokens.GapLg),
            )
            Spacer(Modifier.height(QyraTokens.GapMd))

            QyraSessionSearchField(
                query = slots.query,
                onQueryChange = slots.onQueryChange,
                modifier = Modifier.padding(horizontal = QyraTokens.GapLg),
            )
            Spacer(Modifier.height(QyraTokens.GapSm))

            // 列表吃掉中间所有剩余高度：底部两卡永远贴底，抽屉高度怎么变都不会飘。
            // 会话行现在是"卡片"，所以左右各留 8：卡片贴着抽屉边、圆角被切掉一半，
            // 看起来像"没画完"。通栏的只有以前那条渐变选中底，现在没有了。
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    // 一组"选中其中一条"：selectableGroup 让读屏先说"第几条 / 共几条"，
                    // 否则 30 条独立按钮听起来像 30 个互不相干的动作。
                    .semantics { selectableGroup() },
                contentPadding = PaddingValues(horizontal = QyraTokens.GapSm),
                verticalArrangement = Arrangement.spacedBy(QyraTokens.GapXs),
            ) {
                if (groups.isEmpty()) {
                    item {
                        Text(
                            // 空态必须解释"为什么是空的"，而且要说清是哪一种空：
                            // 只说"暂无会话"会被当成加载中，用户会一直等一个永远不来的东西；
                            // 搜不到时也要说清"是被筛掉的"，否则会以为会话被删了。
                            text = if (slots.query.isBlank()) {
                                "还没有会话 · 发一句话就会留下一条"
                            } else if (total == 0) {
                                "还没有会话 · 发一句话就会留下一条"
                            } else {
                                "没有匹配「${slots.query.trim()}」的会话"
                            },
                            modifier = Modifier.padding(
                                horizontal = QyraTokens.GapSm,
                                vertical = QyraTokens.GapMd,
                            ),
                            fontSize = 13.sp,
                            color = qyraMutedColor(),
                        )
                    }
                } else {
                    // 分组标题 + 行都由共享扩展铺：会话页用的是同一个函数，
                    // 两处行高、描边、勾选圈的位置就不会各自长歪。
                    qyraSessionGroups(
                        groups = groups,
                        activeId = activeId,
                        slots = slots,
                        rowHeight = QyraTokens.DrawerRow,
                    )
                }
                item {
                    Text(
                        // 尾部这一行是真动作（新建会话），不是占位：
                        // 空态时它是抽屉里唯一能点的地方。
                        text = "＋ 新对话",
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(QyraTokens.RadiusSm))
                            .clickable(onClickLabel = "新建对话", onClick = onNewSession)
                            .padding(horizontal = QyraTokens.GapSm, vertical = QyraTokens.GapMd),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(QyraTokens.GapSm))
            if (slots.multiSelect) {
                // 多选态下把底部两张卡换成操作条：抽屉本来就窄，两套控件同时出现
                // 会把列表挤成两三行。卡片在退出多选后立刻回来，没有额外状态。
                QyraMultiSelectBar(
                    count = slots.checked.size,
                    onSelectAll = onSelectAll,
                    onCancel = onCancelMultiSelect,
                    onDelete = onDeleteChecked,
                )
            } else {
                // 2.9：余额放在「模型与参数」上面 —— 两者都是"看一眼就走"的状态卡，
                // 但余额是"钱"，比参数更该先被看到；位置仍然在「设置」上方，
                // 与 13-Qyaill 的侧栏口径一致（那里也是余额在设置上方）。
                SidebarBalanceBar(
                    mode = mode,
                    onRefresh = onBalanceRefresh,
                    modifier = Modifier.padding(horizontal = QyraTokens.GapLg),
                )
                Spacer(Modifier.height(QyraTokens.GapSm))
                SidebarConfigShortcut(
                    mode = mode,
                    modelName = modelName,
                    onClick = onConfig,
                    modifier = Modifier.padding(horizontal = QyraTokens.GapLg),
                )
                Spacer(Modifier.height(QyraTokens.GapSm))
                SidebarActions(
                    onSettings = onSettings,
                    modifier = Modifier.padding(horizontal = QyraTokens.GapLg),
                )
            }
            Spacer(Modifier.height(QyraTokens.GapMd))
        }
        // 右侧 1dp 发丝线：和背后的页面渐变之间留一道界。比投影便宜，也比投影清楚 ——
        // 常驻侧栏（平板）靠它分界，手机抽屉靠它压住遮罩边缘。
        // 颜色走 hairlineColor()：白线在白底上等于没画，浅色会换成 onSurface@10%。
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(1.dp)
                .fillMaxHeight()
                .background(hairlineColor()),
        )
    }
}

/**
 * 抽屉里的四个 Tab：一行胶囊，高 34、等分、间距 8。
 *
 * 为什么是胶囊而不是列表行：Tab 是"平级切换"，不是"层级跳转"。
 * 排成一行，四个入口的权重一目了然，也不会被误当成抽屉里的会话条目。
 */
@Composable
private fun TabStrip(
    tab: QyraTab,
    mode: QyraMode,
    onTab: (QyraTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(QyraTokens.RadiusSm)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(QyraTokens.Ctrl),
        horizontalArrangement = Arrangement.spacedBy(QyraTokens.GapSm),
    ) {
        QyraTab.entries.forEach { t ->
            val selected = t == tab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(
                        if (selected) {
                            // 选中：模式渐变的实底 + 满色描边。描边不给 alpha：
                            // 紫色 #7A5CFF 压在 #1A1C22 上，alpha .55 只有 2.05:1，
                            // 抗锯齿一糊就跌破 3:1；满色是 3.90:1，线宽可以收到 0.75dp。
                            Modifier
                                .clip(shape)
                                .background(Brush.linearGradient(mode.colors))
                                .border(1.dp, mode.colors.last(), shape)
                        } else {
                            Modifier
                                .pillPanel(shape)
                                // 未选中也要一条模式色描边？不要 —— 那会让四个 Tab
                                // 都在抢色。未选中的"可点击"只靠容器边界表达。
                        },
                    )
                    .clickable(role = Role.Tab, onClick = { onTab(t) })
                    .semantics { this.selected = selected },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = t.label,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) Color.White else scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 侧栏底部的「模型与参数」快捷卡（56 高）。
 *
 * 不是 [TabStrip] 的一种：它要展示**当前值**（模型名 / 为什么不用模型），
 * 是"状态 + 入口"的合体，而 Tab 是纯导航。做成整宽卡片 + 右箭头，
 * 和上面的列表在层级上分开。无障碍上它是一颗按钮，读屏一次读完整个句子，
 * 不能让读屏把两行字拆成两个可聚焦元素。
 */
@Composable
private fun SidebarConfigShortcut(
    mode: QyraMode,
    modelName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    // 2.8：两种模式**共用同一套模型与密钥**（AiQyll 的差别只在多了本机终端与执行），
    // 所以这里不再按模式分叉写「执行模式」—— 那句话现在会让人以为 AiQyll 不用模型。
    val subtitle = modelName.ifBlank { "未选择模型" }
    Surface(
        // 56 装两行 13/11 文字只剩 6dp 余量，系统字号一放大就切半行。
        // 68 = 12 + 18 + 2 + 16 + 12 + 8 的余量，副标再长也留着一行气口。
        modifier = modifier.fillMaxWidth().heightIn(min = 68.dp),
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        // 沿用现状：surfaceVariant@0.5 + outline 边。比上面的白 6% 胶囊更"实"一点，
        // 因为它是这一屏唯一要引导用户去点的东西。
        color = scheme.surfaceVariant.copy(alpha = 0.5f),
        border = androidx.compose.foundation.BorderStroke(0.8.dp, scheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    onClickLabel = "打开模型与参数",
                    role = Role.Button,
                    onClick = onClick,
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = "模型与参数，当前 $subtitle"
                }
                .padding(horizontal = QyraTokens.GapMd, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                // 用模式渐变的尾色：与顶栏、对话气泡上的强调色同源，不做第五种颜色。
                tint = mode.colors.last(),
            )
            Spacer(Modifier.width(QyraTokens.GapMd))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "模型与参数",
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    // 显式行高：默认行高在 11sp 上是 15.4，与 18 的上一行叠起来
                    // 会把卡撑到 70 以上；写死 16 才能和 68 的卡高对齐。
                    lineHeight = 16.sp,
                    color = qyraMutedColor(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = qyraMutedColor(),
            )
        }
    }
}

/**
 * 侧栏底部「账户余额」一行（44 高，单行）。
 *
 * 为什么只给一行：抽屉底部原本就有「模型与参数」(68) + 「设置 / 关于」(89) = 165，
 * 再塞一张双行卡会把会话列表挤到只剩三四行。余额的价值在"一眼知道还剩多少"，
 * 明细（充值 / 赠送 / 更新时间 / 失败原因）全在设置页那张卡里 —— 这里只说结论。
 *
 * 三种状态（未查 / 查询中 / 已查）共用同一行高：查询前后布局不跳，用户的手不会点空。
 * 结果读的是 [QyraBalanceHub.state]（进程级共享），所以抽屉查完，进设置页那一张
 * 卡就已经是同一份结果，不需要再点一次。
 */
@Composable
private fun SidebarBalanceBar(
    mode: QyraMode,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val state = QyraBalanceHub.state
    val loading = state is QyraBalanceState.Loading
    val text = QyraBalanceApi.describe(state)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .pillPanel(RoundedCornerShape(QyraTokens.RadiusSm))
            // 查询中禁用：连点会排出第二条请求，两条回来的顺序不保证。
            .clickable(
                enabled = !loading,
                onClickLabel = if (state is QyraBalanceState.Idle) "查询账户余额" else "刷新账户余额",
                role = Role.Button,
                onClick = onRefresh,
            )
            // 整行合成一个节点：读屏一次读完"余额 ¥110.00"，而不是把金额和图标拆成两段。
            .semantics(mergeDescendants = true) { contentDescription = text },
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = QyraTokens.GapMd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.AccountBalanceWallet,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                // 模式渐变尾色：与顶栏、抽屉图标同一套强调色，不引入第五种颜色。
                tint = mode.colors.last(),
            )
            Spacer(Modifier.width(QyraTokens.GapSm))
            Text(
                text = text,
                modifier = Modifier.weight(1f),
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // 失败用 qyraStatusColor(Warn)：浅色主题下 Warn 只有 1.9:1，等于看不见，
                // 那个函数会换成深金一档。不用红色 —— 这不是"出事了"，是"还没查到"。
                color = if (state is QyraBalanceState.Fail) {
                    qyraStatusColor(QyraTokens.Warn)
                } else {
                    scheme.onSurface
                },
            )
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = if (loading) scheme.onSurfaceVariant.copy(alpha = 0.4f) else qyraMutedColor(),
            )
        }
    }
}

/**
 * 抽屉最底部的功能卡（89 高 = 两行 44 + 1dp 分隔线）。
 *
 * 「关于与来源」和「设置」都进设置页：那页本来就有同义项，这里只是把入口送到
 * 拇指能碰到的位置，不再单独开一个页面 —— 少一个页面就少一套要维护的排版。
 */
@Composable
private fun SidebarActions(onSettings: () -> Unit, modifier: Modifier = Modifier) {
    // 用 pillPanel 而不是 Surface(color/border)：它是同一套"白 .06 + 发丝线"材质，
    // 交给 Surface 写死颜色就会在浅色主题下变成一块看不见的白板。
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(89.dp)
            .pillPanel(RoundedCornerShape(QyraTokens.RadiusSm)),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SidebarActionRow(Icons.Rounded.Settings, "设置", onSettings)
            HorizontalDivider(
                thickness = 1.dp,
                color = hairlineColor(),
            )
            SidebarActionRow(Icons.Rounded.Info, "关于与来源", onSettings)
        }
    }
}

/** 功能卡里的一行：44 高，左图标右文字。 */
@Composable
private fun SidebarActionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(QyraTokens.GapMd))
        Text(
            text = label,
            fontSize = 13.5.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 内容区。
 *
 * 对话页始终留在组合树里（GONE 保活），因为重复 attach 到同一个 FlutterEngine 会崩，
 * 重建引擎又要重跑 Dart 初始化；其余页面按需组合。
 */
@Composable
private fun TabContent(
    engine: FlutterEngine,
    tab: QyraTab,
    mode: QyraMode,
    /** 工作台「内置引擎」卡要显示当前选中的模型。 */
    modelName: String,
    /** 终端实例由 QyraRoot 持有并透传：这一页离开组合时历史不能跟着丢。 */
    terminal: QyraTerminal,
    groups: List<QyraSessionGroup>,
    total: Int,
    activeId: String,
    slots: QyraSessionSlots,
    onNewSession: () -> Unit,
    onSelectAll: () -> Unit,
    onCancelMultiSelect: () -> Unit,
    onDeleteChecked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        FlutterChatPage(
            engine = engine,
            visible = tab == QyraTab.Chat,
            // 顶部内边距由顶栏负责；这里铺满内容区即可。
            modifier = Modifier.fillMaxSize(),
        )
        if (tab != QyraTab.Chat) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    (fadeIn(tween(QyraTokens.StandardMs)) +
                        slideInVertically(tween(QyraTokens.StandardMs)) { it / 40 })
                        .togetherWith(fadeOut(tween(QyraTokens.PressMs)))
                },
                label = "tab",
            ) { t ->
                when (t) {
                    QyraTab.Workspace -> WorkspaceScreen(mode = mode, modelName = modelName)
                    QyraTab.Terminal -> TerminalScreen(mode = mode, terminal = terminal)
                    QyraTab.Sessions -> SessionsScreen(
                        mode = mode,
                        groups = groups,
                        total = total,
                        activeId = activeId,
                        slots = slots,
                        onNew = onNewSession,
                        onSelectAll = onSelectAll,
                        onCancelMultiSelect = onCancelMultiSelect,
                        onDeleteChecked = onDeleteChecked,
                    )
                    QyraTab.Chat -> Unit
                }
            }
        }
    }
}

/** 设置覆盖页的头部：返回箭头 + 标题 + 模式徽标。 */
@Composable
private fun SettingsHeader(mode: QyraMode, onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = QyraTokens.GapSm,
                end = QyraTokens.GapLg,
                top = QyraTokens.GapXs,
                bottom = QyraTokens.GapXs,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                modifier = Modifier.size(21.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.width(QyraTokens.GapXs))
        QyraBrandMark(size = 22.dp)
        Spacer(Modifier.width(QyraTokens.GapSm))
        Text(
            text = "设置",
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.weight(1f))
        ModeBadge(mode = mode)
    }
}

/** 模式徽标：渐变描边胶囊，左点右字。 */
@Composable
private fun ModeBadge(mode: QyraMode) {
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = androidx.compose.foundation.BorderStroke(1.dp, Brush.linearGradient(mode.colors)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(brush = Brush.linearGradient(mode.colors), shape = CircleShape),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = mode.label,
                fontFamily = MonoFont,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 字标：Qyra 实心 + AI 渐变。与 Flutter 侧 QyraWordmark 同构。 */
@Composable
private fun BrandWordmark() {
    Row {
        Text(
            text = "Qyra",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "AI",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
            color = QyraTokens.Cyan,
        )
    }
}

/** 把 FlutterView 挂进 Compose（texture 模式 + GONE 保活，理由见 开发日志 D-10）。 */
@Composable
private fun FlutterChatPage(
    engine: FlutterEngine,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    androidx.compose.ui.viewinterop.AndroidView(
        modifier = modifier,
        factory = { context ->
            FlutterView(context, RenderMode.texture).apply {
                attachToFlutterEngine(engine)
                visibility = if (visible) View.VISIBLE else View.GONE
            }
        },
        update = { view ->
            view.visibility = if (visible) View.VISIBLE else View.GONE
        },
        onRelease = { view ->
            runCatching { view.detachFromFlutterEngine() }
        },
    )
}

/** 页面底色：深色走品牌渐变，浅色走极浅蓝灰，避免纯色底让玻璃看起来发脏。 */
private fun pageBackground(dark: Boolean): Brush = if (dark) {
    Brush.linearGradient(listOf(QyraTokens.DarkBg, QyraTokens.DarkBgAlt, Color(0xFF0A1018)))
} else {
    Brush.linearGradient(listOf(QyraTokens.LightBg, Color(0xFFEFF2FA)))
}

/**
 * 宿主 ↔ Dart 的通道名（与 MainActivity 里那份必须一致）。
 *
 * 为什么在这里再写一次常量而不是从 MainActivity 引：主通道的登记逻辑本轮冻结
 * （不许动 MainActivity 的通道代码），而 Compose 侧只需要"往外发"这一半能力。
 * 同一个 messenger 上按名字建第二个 MethodChannel 不会顶掉既有的 handler
 * （会冲突的只有"同名 setMethodCallHandler"），所以这里只 invok/a，不注册。
 */
private const val HOST_CHANNEL = "qyra/host"

/** 宿主自己再开的一条：Dart 回 `sessions(items, activeId)` 与 `cleared(count)`，只由壳层接。 */
private const val SESSION_CHANNEL = "qyra/session"

/** ⊕ 回执停留时长（毫秒）。2.0s 念不完 13 个中文字，2.4s 是读屏的下限。 */
private const val RECEIPT_STAY_MS = 2400L
