package com.qyra.ai.ui.screens

import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.components.QyraBrandMark
import com.qyra.ai.ui.components.QyraCard
import com.qyra.ai.ui.components.QyraKeyValue
import com.qyra.ai.ui.components.QyraStatusPill
import com.qyra.ai.ui.config.QyraBalanceApi
import com.qyra.ai.ui.config.QyraBalanceHub
import com.qyra.ai.ui.config.QyraBalanceState
import com.qyra.ai.ui.config.QyraConfig
import com.qyra.ai.ui.config.QyraPrompt
import com.qyra.ai.ui.config.QyraPromptCodec
import com.qyra.ai.ui.config.QyraSkill
import com.qyra.ai.ui.config.QyraSkillCodec
import com.qyra.ai.ui.theme.MonoFont
import com.qyra.ai.ui.theme.QyraTokens
import com.qyra.ai.ui.theme.qyraStatusColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ───────────────────────────── 数据与诊断 ─────────────────────────────

/**
 * 【账户余额】：服务商侧的真实余额，不是本机消耗。
 *
 * 大数字用等宽数字：余额会随充值从 ¥9.90 跳到 ¥110.00，等宽让整行宽度不抖。
 * 失败只显示一句原因、不给「重试」——右上「刷新」就在同一行，再给一个入口只会让人犹豫。
 */
@Composable
internal fun BalancePage(mode: QyraMode, config: QyraConfig) {
    val scheme = MaterialTheme.colorScheme
    val state = QyraBalanceHub.state
    val loading = state is QyraBalanceState.Loading

    QyraCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "余额",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Surface(
                modifier = Modifier
                    .height(30.dp)
                    .clickable(
                        enabled = !loading,
                        role = Role.Button,
                        onClick = { QyraBalanceHub.refresh(config) },
                    ),
                shape = RoundedCornerShape(8.dp),
                color = Color.Transparent,
                border = BorderStroke(0.8.dp, scheme.outline),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (loading) "查询中…" else if (state is QyraBalanceState.Idle) "查询" else "刷新",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (loading) scheme.onSurfaceVariant else mode.colors.last(),
                    )
                }
            }
        }
        Spacer(Modifier.height(QyraTokens.GapSm))

        // 只有查成功才显示金额：用 ¥0.00 占位是骗人的（看起来像"钱没了"）。
        val total = when (state) {
            is QyraBalanceState.Ok -> QyraBalanceApi.money(state.amount.total, state.amount.currency)
            QyraBalanceState.Loading -> "…"
            else -> "—"
        }
        Text(
            text = total,
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.SemiBold,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            color = if (state is QyraBalanceState.Ok) scheme.onSurface else scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = QyraBalanceApi.detail(state),
            fontSize = 11.5.sp,
            color = if (state is QyraBalanceState.Fail) {
                qyraStatusColor(QyraTokens.Warn)
            } else {
                scheme.onSurfaceVariant
            },
        )

        Spacer(Modifier.height(QyraTokens.GapMd))
        HorizontalDivider(thickness = 0.8.dp, color = scheme.outline.copy(alpha = 0.5f))
        Spacer(Modifier.height(QyraTokens.GapSm))
        Text(
            text = "查的是账户余额：服务商那边还剩多少。它不代表本机这一轮消耗了多少，" +
                "两个数字对不上是正常的。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "峰谷时段只影响计费（00:30–08:30 谷时半价，以官网为准），不改变这里的余额。" +
                "第三方兼容端点通常没有 /user/balance，查不到不代表密钥有问题。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
    }
}

/**
 * 【存储】：本机占用与两项真的能清的东西。
 *
 * 只清**应用自己创建、且删了不会丢用户数据**的目录：终端工作区与缓存。
 * 会话记录归对话页管（在会话页删），这里不碰 —— 一个"清空存储"顺手把聊天记录
 * 一起删掉的按钮，是这类页面最常见的灾难。
 */
@Composable
internal fun StoragePage(mode: QyraMode) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val terminalDir = remember { File(context.filesDir, "terminal/workspace") }
    val cacheDir = remember { context.cacheDir }

    var terminalBytes by remember { mutableStateOf<Long?>(null) }
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var pendingClear by remember { mutableStateOf<String?>(null) }

    suspend fun reload() {
        val t = withContext(Dispatchers.IO) { dirSize(terminalDir) }
        val c = withContext(Dispatchers.IO) { dirSize(cacheDir) }
        terminalBytes = t
        cacheBytes = c
    }

    LaunchedEffect(Unit) { reload() }

    QyraCard {
        Text(
            text = "本机占用",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "只统计两个会增长的目录。会话记录不在这里算，也不从这里删。",
            fontSize = 11.5.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QyraTokens.GapMd))
        QyraKeyValue("终端工作区", terminalBytes?.let(::formatBytes) ?: "计算中…")
        QyraKeyValue("缓存", cacheBytes?.let(::formatBytes) ?: "计算中…")

        Spacer(Modifier.height(QyraTokens.GapMd))
        Row(horizontalArrangement = Arrangement.spacedBy(QyraTokens.GapSm)) {
            GhostButton(
                text = "清空终端文件",
                accent = mode.colors.last(),
                onClick = { pendingClear = "terminal" },
            )
            GhostButton(
                text = "清空缓存",
                accent = mode.colors.last(),
                onClick = { pendingClear = "cache" },
            )
        }
        val msg = message
        if (msg != null) {
            Spacer(Modifier.height(QyraTokens.GapSm))
            Text(text = msg, fontSize = 11.5.sp, color = QyraTokens.Ok)
        }
    }

    QyraCard {
        Text(
            text = "会话与附件",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "会话消息存在对话页自己的存储里，删除入口在「会话」Tab：" +
                "长按一条会话或用多选删除。本页不会替你删聊天记录。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        Text(
            text = "附件是临时文件，对话结束后不会长期保留，因此这里没有「清理附件」这一项。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
    }

    val target = pendingClear
    if (target != null) {
        val isTerminal = target == "terminal"
        AlertDialog(
            onDismissRequest = { pendingClear = null },
            shape = RoundedCornerShape(QyraTokens.RadiusMd),
            containerColor = scheme.surface,
            title = {
                Text(
                    text = if (isTerminal) "清空终端工作区？" else "清空缓存？",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
            },
            text = {
                Text(
                    text = if (isTerminal) {
                        "会删除 files/terminal/workspace 下的所有文件与目录（工作区目录本身保留）。" +
                            "里面如果有你存的东西，删了不可撤销。"
                    } else {
                        "会删除缓存目录下的所有内容。缓存都是可再生成的临时文件，不影响配置与聊天记录。"
                    },
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = scheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingClear = null
                        scope.launch {
                            val removed = withContext(Dispatchers.IO) {
                                clearChildren(if (isTerminal) terminalDir else cacheDir)
                            }
                            reload()
                            message = "已删除 $removed 项"
                        }
                    },
                ) {
                    Text("清空", color = scheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingClear = null }) {
                    Text("取消", color = scheme.onSurfaceVariant)
                }
            },
        )
    }
}

/**
 * 【备份与还原】。
 *
 * 走 SAF（系统文件选择器）而不是自己写进应用目录：写进私有目录用户根本拿不到，
 * 备份等于没做。导出默认**不含密钥**——密钥明文落进下载目录，比落在应用私有目录危险得多；
 * 要连密钥一起带走，单独打开开关并承担风险，这一点在界面上写死。
 */
@Composable
internal fun BackupPage(
    mode: QyraMode,
    config: QyraConfig,
    skills: List<QyraSkill>,
    prompts: List<QyraPrompt>,
    onImport: (QyraImport) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var includeKey by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusOk by remember { mutableStateOf(true) }

    val createLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = QyraBackupCodec.encode(config, includeKey, skills, prompts)
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("无法写入所选位置")
        }.isSuccess
        statusOk = ok
        status = if (ok) "已导出：云备份 / 下载目录里的那一份" else "导出失败：写入被拒绝"
    }

    val openLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            } ?: error("无法读取所选文件")
        }.getOrElse { e ->
            statusOk = false
            status = "读取失败：${e.message ?: "未知原因"}"
            return@rememberLauncherForActivityResult
        }
        val backup = QyraBackupCodec.decode(raw, defaults = config)
        if (backup == null) {
            statusOk = false
            status = "这不是 QyraAI 的备份文件（或版本不匹配）"
            return@rememberLauncherForActivityResult
        }
        // 导入按段覆盖：文件里没有的段保持原样，不会把技能清空成 0 条。
        // 落盘交给宿主（Composable 不直接碰 SharedPreferences），这里只上报结果。
        onImport(backup)
        statusOk = true
        status = "已导入：${backup.skillCount} 个技能 · ${backup.promptCount} 条提示词"
    }

    QyraCard {
        Text(
            text = "导出",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "写出一个纯文本文件，含模型设置、技能与提示词。" +
                "导出后可以用任何文件管理器拷走、存到网盘。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        ToggleRow(
            title = "同时导出 API Key",
            detail = "默认不带。带上就是把明文密钥写进下载目录",
            checked = includeKey,
            accent = mode.colors.last(),
            onChange = { includeKey = it },
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        GhostButton(
            text = "导出到…",
            accent = mode.colors.last(),
            onClick = {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                createLauncher.launch("qyra-backup-$stamp.txt")
            },
        )
    }

    QyraCard {
        Text(
            text = "还原",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "选一个之前导出的 .txt。会覆盖当前设置，技能与提示词按文件里的内容整段替换。" +
                "文件里没有密钥时，当前的密钥保持不变。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        GhostButton(
            text = "选择备份文件…",
            accent = mode.colors.last(),
            onClick = { openLauncher.launch(arrayOf("text/plain", "*/*")) },
        )
        val msg = status
        if (msg != null) {
            Spacer(Modifier.height(QyraTokens.GapSm))
            Text(
                text = msg,
                fontSize = 11.5.sp,
                color = if (statusOk) QyraTokens.Ok else qyraStatusColor(QyraTokens.Warn),
            )
        }
    }

    QyraCard {
        Text(
            text = "不包含什么",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "聊天记录、会话标题、附件都不在备份里。它们由对话页管理，" +
                "单独导出会让文件体积变得不可控，也更容易把私密内容带出去。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
    }
}

// ───────────────────────────── 权限与后台 ─────────────────────────────

/**
 * 【应用权限】。
 *
 * 这一页只做两件真事：**如实列出应用实际申请的权限**，以及**跳系统设置页**。
 * 不摆"已开启 / 未开启"的假开关 —— QyraAI 没有运行时权限需要申请，摆一排开关
 * 只会让人以为能在这里改什么。
 */
@Composable
internal fun AppPermissionsPage(mode: QyraMode) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current

    QyraCard {
        Text(
            text = "已申请",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "这两项是应用唯一的权限，装完就生效，不需要手动开。",
            fontSize = 11.5.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QyraTokens.GapMd))
        QyraKeyValue("网络访问", "INTERNET")
        QyraKeyValue("网络状态", "ACCESS_NETWORK_STATE")
    }

    QyraCard {
        Text(
            text = "没有申请的",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "存储、相机、麦克风、位置、通知、悬浮窗都没有申请。" +
                "终端只在自己的私有目录里读写，不需要外部存储权限；" +
                "应用也不发通知，不需要通知权限。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QyraTokens.GapMd))
        Text(
            text = "如果你在系统里看到别的权限被打开过，那是 ROM 自己的行为，本应用没有声明。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        GhostButton(
            text = "打开系统设置",
            accent = mode.colors.last(),
            onClick = {
                val intent = Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
            },
        )
    }
}

// ───────────────────────────── 帮助与关于 ─────────────────────────────

@Composable
internal fun ManualPage() {
    QyraCard {
        Text(
            text = "开始三步",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        ManualLine("1", "填密钥", "设置 → AI 供应商，粘贴 API Key，点「测试连接并拉取模型」。")
        ManualLine("2", "选模型", "拉回列表后到「默认模型」挑一个。不拉也能用内置两项。")
        ManualLine("3", "去对话", "关掉设置就是对话页。两种模式共用同一把密钥与同一个模型。")
    }

    QyraCard {
        Text(
            text = "两种模式",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "DeepSeek 与 AiQyll 走的是同一条接口、同一个模型，区别只在配色与入口偏好。" +
                "顶栏中间那一段就是切换器，点了立刻生效并记住。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    QyraCard {
        Text(
            text = "四个 Tab",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        ManualLine("对", "对话", "主界面。消息只存在本机，切走再回来还在。")
        ManualLine("台", "工作台", "模型与参数、当前链路状态。")
        ManualLine("端", "终端", "本机 shell，跑在 App 私有目录，不需要 root。")
        ManualLine("会", "会话", "历史的对话列表，长按可以重命名、置顶、删除。")
    }

    QyraCard {
        Text(
            text = "终端能做什么",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "ls / cat / echo / grep / find / df / ps / mkdir / rm / cp / mv / date / id 这类" +
                "单次命令都能跑，输出按行回传。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QyraTokens.GapSm))
        Text(
            text = "跑不了：vi / top 这类全屏交互程序（没有 PTY）、需要 root 的命令、" +
                "apt / apk 装包（没有包管理器）。命令超时在「终端设置」里调。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    QyraCard {
        Text(
            text = "还没做的",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "容器（Alpine 镜像 / proot）、远程 SSH、MCP 服务器、子代理、" +
                "局域网协作、悬浮窗都还没有接入。这一版里也不会有对应的开关 —— " +
                "没有的东西不摆出来。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun ManualLine(badge: String, title: String, detail: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .padding(top = 1.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badge,
                fontSize = 10.5.sp,
                fontFamily = MonoFont,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(QyraTokens.GapSm))
        Text(
            text = title,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = detail,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun LicensesPage() {
    val scheme = MaterialTheme.colorScheme
    QyraCard {
        Text(
            text = "许可",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "由 dsh-Go（AGPL-3.0，Dart UI 骨架与材质系统）与 " +
                "AiCode / 13-Qyaill（GPL-3.0，容器与终端能力）合并重构。" +
                "整体以 AGPL-3.0 发布，修改与分发需保留同样的许可与来源声明。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(QyraTokens.GapMd))
        Row(horizontalArrangement = Arrangement.spacedBy(QyraTokens.GapSm)) {
            QyraStatusPill("AGPL-3.0", QyraTokens.Cyan, mono = true)
            QyraStatusPill("dsh-Go", QyraTokens.Seed, mono = true)
            QyraStatusPill("AiCode", QyraTokens.Seed, mono = true)
        }
    }
    QyraCard {
        Text(
            text = "第三方组件",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "Jetpack Compose / Material 3、Flutter engine（嵌入渲染）、" +
                "Kotlin 协程。各自的许可证随依赖分发，源码里可查。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun AboutPage(mode: QyraMode) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    // 版本号从 PackageManager 读：写死的字符串一定会过期，build.gradle.kts 才是唯一真源。
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "—"
    }

    QyraCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            QyraBrandMark(size = 52.dp)
            Spacer(Modifier.width(QyraTokens.GapMd))
            Column {
                Text(
                    text = "QyraAI",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
                Text(
                    text = "手机上的 AI 开发工作站",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(QyraTokens.GapMd))
        HorizontalDivider(thickness = 0.8.dp, color = scheme.outline.copy(alpha = 0.5f))
        Spacer(Modifier.height(QyraTokens.GapSm))
        QyraKeyValue("版本", versionName)
        QyraKeyValue("当前模式", mode.label + " · " + mode.status)
        QyraKeyValue("包名", "com.qyra.ai")
        QyraKeyValue("内核契约", "qyra-contract/1")
    }

    QyraCard {
        Text(
            text = "这一版",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(QyraTokens.GapXs))
        Text(
            text = "设置页改成两级菜单：一级按分组列入口，点进去才是具体设置。" +
                "新增终端超时、提示词、存储清理、备份还原与使用手册；" +
                "主题、密钥、模型、技能、余额都挪进了各自的二级页。",
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
        )
    }
}

// ───────────────────────────── 提示词编辑器 ─────────────────────────────

@Composable
internal fun PromptEditorDialog(
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    val ready = name.trim().isNotEmpty() && body.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(QyraTokens.RadiusMd),
        containerColor = scheme.surface,
        title = {
            Text(
                text = "新建提示词片段",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
        },
        text = {
            Column {
                PromptField(
                    value = name,
                    onValueChange = { if (it.length <= 20) name = it },
                    placeholder = "名字（最多 20 字）",
                    singleLine = true,
                )
                Spacer(Modifier.height(QyraTokens.GapSm))
                PromptField(
                    value = body,
                    onValueChange = { body = it },
                    placeholder = "片段正文，比如：先给结论，再解释",
                    singleLine = false,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${body.length} 字",
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = ready, onClick = { onConfirm(name.trim(), body.trim()) }) {
                Text(
                    text = "添加",
                    color = if (ready) QyraTokens.Seed else scheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消", color = scheme.onSurfaceVariant)
            }
        },
    )
}

@Composable
private fun PromptField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    singleLine: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (singleLine) 44.dp else 120.dp),
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        color = scheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(0.8.dp, scheme.outline.copy(alpha = 0.6f)),
    ) {
            Box(modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = 12.dp)) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(fontSize = 13.5.sp, color = scheme.onSurface),
                    singleLine = singleLine,
                    cursorBrush = SolidColor(QyraTokens.Seed),
                    decorationBox = { inner ->
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                fontSize = 13.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    },
                )
            }
        }
}

// ───────────────────────────── 备份编解码 ─────────────────────────────

/**
 * 备份文件格式：
 * ```
 * QYRA-BACKUP-1
 * CONFIG <base64>
 * SKILLS <base64>
 * PROMPTS <base64>
 * ```
 *
 * 三段都用 Base64 压成单行：技能正文里有换行，直接按行存会把一条技能切成好几行；
 * Base64 之后每段就是一个不含空白的 token，解析时按**第一个空格**切即可，
 * 不需要任何转义规则。
 */
internal object QyraBackupCodec {

    private const val HEADER = "QYRA-BACKUP-1"

    fun encode(
        config: QyraConfig,
        includeKey: Boolean,
        skills: List<QyraSkill>,
        prompts: List<QyraPrompt>,
    ): String {
        val configLines = buildList {
            add("mode=${config.mode.id}")
            add("model=${config.model}")
            add("base_url=${config.baseUrl}")
            add("temperature=${config.temperature}")
            add("top_p=${config.topP}")
            add("max_tokens=${config.maxTokens}")
            add("context_length=${config.contextLength}")
            if (includeKey) add("api_key=${config.apiKey}")
        }
        return buildString {
            appendLine(HEADER)
            appendLine("CONFIG " + b64(configLines.joinToString("\n")))
            appendLine("SKILLS " + b64(QyraSkillCodec.encode(skills)))
            appendLine("PROMPTS " + b64(QyraPromptCodec.encode(prompts)))
        }
    }

    /**
     * 解析。空串 / 段缺失一律当"这一项不动"，只有整份文件认不出来才返回 null。
     *
     * @param defaults 当前配置：文件里没写的字段保持现状，避免导入把别的设置冲掉。
     */
    fun decode(raw: String, defaults: QyraConfig): QyraImport? {
        val lines = raw.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.firstOrNull()?.trim() != HEADER) return null

        var configText: String? = null
        var skillsText: String? = null
        var promptsText: String? = null
        for (line in lines.drop(1)) {
            val space = line.indexOf(' ')
            if (space <= 0) continue
            val key = line.substring(0, space)
            val value = line.substring(space + 1)
            when (key) {
                "CONFIG" -> configText = unb64(value)
                "SKILLS" -> skillsText = unb64(value)
                "PROMPTS" -> promptsText = unb64(value)
            }
        }

        val config = configText?.let { parseConfig(it, defaults) }
        val skills = skillsText?.let { QyraSkillCodec.decode(it) }
        val prompts = promptsText?.let { QyraPromptCodec.decode(it) }
        if (config == null && skills == null && prompts == null) return null
        return QyraImport(
            config = config,
            skills = skills,
            prompts = prompts,
        )
    }

    private fun parseConfig(text: String, defaults: QyraConfig): QyraConfig {
        var next = defaults
        for (line in text.lineSequence()) {
            if (line.isBlank()) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim()
            val value = line.substring(eq + 1)
            next = when (key) {
                "mode" -> next.copy(mode = com.qyra.ai.ui.QyraMode.fromId(value))
                "model" -> next.copy(model = value)
                "base_url" -> next.copy(baseUrl = value)
                "temperature" -> value.toFloatOrNull()?.let { next.copy(temperature = it.coerceIn(0f, 2f)) } ?: next
                "top_p" -> value.toFloatOrNull()?.let { next.copy(topP = it.coerceIn(0f, 1f)) } ?: next
                "max_tokens" -> value.toIntOrNull()?.let { next.copy(maxTokens = it.coerceIn(1, 1_000_000)) } ?: next
                "context_length" -> value.toIntOrNull()?.let { next.copy(contextLength = it.coerceIn(1, 10_000_000)) } ?: next
                "api_key" -> next.copy(apiKey = value)
                else -> next
            }
        }
        return next
    }

    private fun b64(text: String): String =
        Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun unb64(text: String): String? = runCatching {
        String(Base64.decode(text, Base64.NO_WRAP), Charsets.UTF_8)
    }.getOrNull()
}

/** 导入结果：三段各自可能为 null（文件里没这一段）。 */
internal data class QyraImport(
    val config: QyraConfig?,
    val skills: List<QyraSkill>?,
    val prompts: List<QyraPrompt>?,
) {
    val skillCount: Int get() = skills?.size ?: 0
    val promptCount: Int get() = prompts?.size ?: 0
}

// ───────────────────────────── 文件工具 ─────────────────────────────

/** 目录总大小（字节）。只读不写；权限不足的分支直接跳过，不抛。 */
private fun dirSize(dir: File): Long {
    if (!dir.exists()) return 0L
    var total = 0L
    dir.walkTopDown().forEach { file ->
        if (file.isFile) {
            total += runCatching { file.length() }.getOrDefault(0L)
        }
    }
    return total
}

/** 删除目录下的子项，保留目录本身。返回被删掉的条目数。 */
private fun clearChildren(dir: File): Int {
    val children = dir.listFiles() ?: return 0
    var removed = 0
    for (child in children) {
        val ok = runCatching { child.deleteRecursively() }.getOrDefault(false)
        if (ok) removed++
    }
    return removed
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
