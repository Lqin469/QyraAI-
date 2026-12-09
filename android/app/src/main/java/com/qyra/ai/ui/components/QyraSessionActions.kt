package com.qyra.ai.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.theme.QyraTokens
import kotlinx.coroutines.launch

/**
 * 长按会话行弹出的动作面板（2.8）。
 *
 * 为什么是"长按 + 底部面板"而不是"行尾一颗 ×"：
 * 2.6/2.7 的行尾 × 只能做一件事（删除），而删除是**最不可逆**的那一件 ——
 * 把唯一的常驻操作留给最危险的动作，等于每行都在劝人误触。沐云杪与 13-Qyaill
 * 两家都是长按出面板（重命名 / 置顶 / 多选 / 删除），这里取并集：
 * 常驻界面变干净，危险动作被收进一层点击之后。
 *
 * 为什么自己画而不上 `ModalBottomSheet`：那个组件会开一个 dialog window。
 * 这个页面底下挂着一个 texture 模式的 FlutterView，多开一层 window 是这台机器上
 * 已经踩过的坑（见开发日志 D-10）；一层面板只需要做三件事（遮罩、卡片、关闭），
 * 自绘的成本比排查一次黑屏低。
 *
 * 进 200 / 出 160：进要稳（让人看清有哪几项），出要快（选完了不想等）。
 */
@Composable
fun QyraSessionActionSheet(
    title: String,
    pinned: Boolean,
    mode: QyraMode,
    onRename: () -> Unit,
    onTogglePin: () -> Unit,
    onMultiSelect: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val enter = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { enter.animateTo(1f, tween(200)) }

    // 关闭时先播完退场动画再通知上层清状态：上层一清，这个 composable 立刻离开组合，
    // 动画会被直接掐断 —— 表现是"面板闪没了"。
    val close: (() -> Unit) -> Unit = { action ->
        if (!closing) {
            closing = true
            action()
            scope.launch {
                enter.animateTo(0f, tween(160))
                onDismiss()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(enter.value)
                // 0.42：浅色主题下 0.72 会把页面压成一块灰板，面板和页面分不出层。
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(onClickLabel = "关闭", onClick = { close {} }),
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                // 从下方 36dp 处浮上来，和「设置」覆盖页的位移方向一致。
                .offset(y = (36 * (1f - enter.value)).dp)
                .alpha(enter.value)
                .windowInsetsPadding(WindowInsets.navigationBars),
            shape = RoundedCornerShape(topStart = QyraTokens.RadiusLg, topEnd = QyraTokens.RadiusLg),
            // 实底而不是玻璃：面板上是 4 行可点的文字，背后透出页面标题会叠字。
            color = scheme.surface,
            tonalElevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = QyraTokens.GapSm)) {
                // 头部只放标题：面板要回答"我正在改哪一条"，否则连点两行后就不确定删的是谁了。
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = QyraTokens.GapLg,
                            end = QyraTokens.GapLg,
                            top = QyraTokens.GapMd,
                            bottom = QyraTokens.GapSm,
                        ),
                ) {
                    Text(
                        text = title,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "长按打开的会话操作",
                        fontSize = 11.5.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                ActionRow(
                    icon = Icons.Rounded.DriveFileRenameOutline,
                    label = "重命名",
                    tint = scheme.onSurface,
                    onClick = { close(onRename) },
                )
                ActionRow(
                    icon = Icons.Rounded.PushPin,
                    label = if (pinned) "取消置顶" else "置顶",
                    tint = if (pinned) mode.colors.last() else scheme.onSurface,
                    onClick = { close(onTogglePin) },
                )
                ActionRow(
                    icon = Icons.Rounded.Checklist,
                    label = "多选",
                    tint = scheme.onSurface,
                    onClick = { close(onMultiSelect) },
                )
                ActionRow(
                    icon = Icons.Rounded.Delete,
                    label = "删除",
                    // 只有这一行是 error 色：危险动作要能被一眼认出来。
                    tint = scheme.error,
                    labelColor = scheme.error,
                    onClick = { close(onDelete) },
                )
            }
        }
    }
}

/** 面板里的一行：左图标右文字，48 高。 */
@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    labelColor: Color? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = QyraTokens.GapLg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = tint,
        )
        Spacer(Modifier.width(QyraTokens.GapMd))
        Text(
            text = label,
            fontSize = 14.sp,
            color = labelColor ?: MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/**
 * 重命名弹窗（2.8）。
 *
 * 上限 40 字：抽屉那一行按 13.5sp 大约能放下 18 个中文字，40 字在列表里一定会
 * 被 ellipsis —— 但用户重命名往往是为了写一个"更长、更好认"的标签，
 * 卡到 18 会让动作没用；40 是"够写清又不会长得离谱"的折中。
 */
@Composable
fun QyraRenameSessionDialog(
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var text by remember { mutableStateOf(initial) }
    val trimmed = text.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(QyraTokens.RadiusMd),
        containerColor = scheme.surface,
        title = {
            Text(
                text = "重命名会话",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
            )
        },
        text = {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(QyraTokens.RadiusSm))
                        .background(scheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(horizontal = QyraTokens.GapMd, vertical = 12.dp),
                ) {
                    BasicTextField(
                        value = text,
                        // 输入即截断，而不是"允许输完再报错" —— 后者会让人敲到一半才发现白敲。
                        onValueChange = { if (it.length <= 40) text = it },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = TextStyle(fontSize = 14.sp, color = scheme.onSurface),
                        singleLine = true,
                        cursorBrush = SolidColor(QyraTokens.Seed),
                        decorationBox = { inner ->
                            if (text.isEmpty()) {
                                Text(
                                    text = "给这条会话起个名字",
                                    fontSize = 14.sp,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            inner()
                        },
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${text.length} / 40",
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                // 空名字没有意义：会话标题不能变成一行空白，那在列表里就是一个点。
                enabled = trimmed.isNotEmpty(),
                onClick = { onConfirm(trimmed) },
            ) {
                Text("保存", color = if (trimmed.isEmpty()) scheme.onSurfaceVariant else QyraTokens.Seed)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = scheme.onSurfaceVariant)
            }
        },
    )
}

/**
 * 批量删除的确认弹窗。
 *
 * 与单条删除分开一个函数而不是给 [QyraDeleteSessionDialog] 加参数：
 * 单条那版要把标题加粗嵌进句子里，批量这版只有数量，两者的文案结构本来就不同，
 * 硬合会写成一串 if。
 */
@Composable
fun QyraDeleteSessionsDialog(
    count: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(QyraTokens.RadiusMd),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "删除这 $count 条会话？",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Text(
                text = "它们和里面的消息会从本机删除，不可撤销。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除 $count 条", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

/**
 * 多选模式下的一条底部操作条：左边"N 条已选"，右边"删除"。
 *
 * 浮在列表上方而不是钉在页面最底：多选是临时态，操作条出现/消失都不该推动列表重排，
 * 否则用户勾第一项时整列会跳一下（勾错行的高发点）。
 */
@Composable
fun QyraMultiSelectBar(
    count: Int,
    onSelectAll: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .imePadding(),
        shape = RoundedCornerShape(topStart = QyraTokens.RadiusLg, topEnd = QyraTokens.RadiusLg),
        color = scheme.surface,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = QyraTokens.GapLg, vertical = QyraTokens.GapSm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(QyraTokens.GapSm),
        ) {
            Text(
                text = if (count == 0) "选中要删除的会话" else "已选 $count 条",
                modifier = Modifier.weight(1f),
                fontSize = 13.sp,
                color = scheme.onSurfaceVariant,
            )
            TextButton(onClick = onSelectAll) {
                Text(
                    text = if (count == 0) "全选" else "全选 / 清空",
                    fontSize = 13.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onCancel) {
                Text(text = "取消", fontSize = 13.sp, color = scheme.onSurfaceVariant)
            }
            TextButton(enabled = count > 0, onClick = onDelete) {
                Text(
                    text = "删除",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (count > 0) scheme.error else scheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
            }
        }
    }
}
