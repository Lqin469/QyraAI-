package com.qyra.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.terminal.QyraTermKind
import com.qyra.ai.terminal.QyraTermLine
import com.qyra.ai.terminal.QyraTerminal
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.components.QyraStatusPill
import com.qyra.ai.ui.theme.MonoFont
import com.qyra.ai.ui.theme.QyraTokens

/**
 * 终端页：接真实本地 shell（`/system/bin/sh`，App 自己的 uid，不需要 root）。
 *
 * 页面本身**不持有状态**：命令历史、光标、cwd 全在 [QyraTerminal] 里，这里只订阅快照。
 * 终端实例由 QyraRoot 持有 —— 切 Tab 会让这一页离开组合，实例跟着走的话，切回来历史就空了。
 *
 * 顶部标题行与模式无关：本机 shell 在 DeepSeek / AiQyll 两种模式下都能用，
 * 所以这里不再按模式画"未接管"提示。模式只影响强调色（光标、执行按钮）。
 */
@Composable
fun TerminalScreen(mode: QyraMode, terminal: QyraTerminal) {
    // 快照先取一次当前值：setListener 会立刻回调，但首帧不应该闪一下空列表。
    var snapshot by remember { mutableStateOf(terminal.snapshot) }
    DisposableEffect(terminal) {
        terminal.setListener { snapshot = it }
        // 只解订阅，不 dispose：实例归 QyraRoot，销毁由那边负责。
        onDispose { terminal.setListener(null) }
    }

    var input by rememberSaveable { mutableStateOf("") }
    val history = remember { mutableStateListOf<String>() }
    var histIndex by remember { mutableIntStateOf(-1) }
    val focus = remember { FocusRequester() }

    val listState = rememberLazyListState()
    // 跟着行数走而不是跟着整份快照走：只改 cwd / running 的时候不该把用户滚回底部。
    LaunchedEffect(snapshot.lines.size) {
        if (snapshot.lines.isNotEmpty()) listState.animateScrollToItem(snapshot.lines.lastIndex)
    }

    // 不在本地回显、也不在本地清屏：引擎自己会写一条 Command 行，
    // 两边各写一份只会出现"同一条命令两行"或者"清屏后命令不见了"。
    val submit: () -> Unit = {
        val cmd = input.trim()
        if (cmd.isNotEmpty()) {
            terminal.execute(cmd)
            history.add(cmd)
            // 上限 50：历史只是"上一条"按钮的素材，不是日志，攒太多没有意义。
            if (history.size > HISTORY_LIMIT) history.removeAt(0)
            histIndex = -1
            input = ""
            // 执行完把焦点留在输入框：终端是连续敲命令的地方，每次都要再点一下很烦。
            focus.requestFocus()
        }
    }

    val recallPrev: () -> Unit = {
        if (history.isNotEmpty()) {
            histIndex = if (histIndex < 0) history.lastIndex else maxOf(0, histIndex - 1)
            input = history[histIndex]
        }
    }

    // 不可用 > 执行中 > 已接管：不可用要压过一切，否则一条卡死的命令会让胶囊一直绿着。
    val (pillText, pillColor) = when {
        !snapshot.ready -> "不可用" to QyraTokens.Warn
        snapshot.running -> "执行中" to mode.colors.last()
        else -> "已接管" to QyraTokens.Ok
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // ---------------- 标题行 ----------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QyraTokens.GapLg, vertical = QyraTokens.GapSm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "本机 shell · App 私有目录",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            QyraStatusPill(pillText, pillColor, mono = true)
        }

        // ---------------- 终端窗（吃掉剩余高度）----------------
        //
        // 这一块**永远是深底黑框**，所以框里所有文字色都用写死的深色主题值，
        // 不能用 MaterialTheme.colorScheme.onSurface —— 浅色主题下那是 #131722 的深灰，
        // 压在 #0B0E14 上对比度约 1.1:1，等于什么都看不见。
        Surface(
            modifier = Modifier
                .padding(horizontal = QyraTokens.GapLg)
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(QyraTokens.RadiusMd),
            color = QyraTokens.DarkBg,
            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .padding(horizontal = QyraTokens.GapMd),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Dot(Color(0xFFF2555A))
                    Dot(Color(0xFFF5A524))
                    Dot(Color(0xFF3DD68C))
                    Spacer(Modifier.width(QyraTokens.GapSm))
                    Text(
                        // cwdLabel 由引擎算成 "~/workspace" 这种相对显示，路径再深也不会把顶条挤爆。
                        text = "qyra@local  ${snapshot.cwdLabel}",
                        fontFamily = MonoFont,
                        fontSize = 11.5.sp,
                        color = Color(0xFF9AA4B8),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TermIconButton(
                        icon = Icons.Rounded.CleaningServices,
                        label = "清屏",
                        tint = Color(0xFF9AA4B8),
                        onClick = { terminal.clear() },
                    )
                    // 停止只在真的有命令在跑时出现：平时挂一颗按不动的红钮，只会让人以为终端卡了。
                    if (snapshot.running) {
                        TermIconButton(
                            icon = Icons.Rounded.StopCircle,
                            label = "停止当前命令",
                            tint = QyraTokens.Warn,
                            onClick = { terminal.interrupt() },
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color(0xFF1E2534)),
                )
                Box(modifier = Modifier.fillMaxSize()) {
                    if (snapshot.lines.isEmpty()) {
                        Text(
                            text = "终端已清空 · 敲一条命令",
                            modifier = Modifier.align(Alignment.Center),
                            fontFamily = MonoFont,
                            fontSize = 12.5.sp,
                            color = Color(0xFF6B7488),
                        )
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            horizontal = QyraTokens.GapMd,
                            vertical = 10.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        items(snapshot.lines, key = { it.id }) { line ->
                            TermLine(line)
                        }
                    }
                }
            }
        }

        // ---------------- 说明行 ----------------
        // 这是"这个终端能干什么、不能干什么"的唯一交代：写清楚它跑在本机 App 权限里，
        // 免得用户以为 `apk add` 失败是 bug。终端不可用时换成引擎给的失败原因。
        Text(
            text = if (snapshot.ready) {
                "命令用 App 自己的权限跑，能碰到的文件就是 App 私有目录；容器化与远程执行属于 AiQyll，尚未接管。"
            } else {
                snapshot.unavailableReason ?: "本机 shell 不可用"
            },
            modifier = Modifier.padding(horizontal = QyraTokens.GapLg, vertical = QyraTokens.GapXs),
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // ---------------- 输入行 ----------------
        // imePadding 放在最外层：键盘弹出时整条输入行要抬到键盘上方，
        // 而不是让终端输出区被压掉一截又看不见输入框。
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = QyraTokens.GapLg, vertical = QyraTokens.GapSm),
            shape = RoundedCornerShape(QyraTokens.RadiusMd),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = QyraTokens.GapMd),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "›",
                    fontFamily = MonoFont,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(QyraTokens.GapSm))
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    enabled = snapshot.ready,
                    textStyle = TextStyle(
                        fontFamily = MonoFont,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    // 光标色跟模式渐变走：默认光标是系统蓝，和这套紫/青不是一伙的。
                    cursorBrush = SolidColor(mode.colors.last()),
                    // 命令一律小写敏感、不能被自动纠错改掉（`LS` 和 `ls` 是两条命令）。
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Send,
                    ),
                    keyboardActions = KeyboardActions(onSend = { submit() }),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focus),
                    decorationBox = { innerTextField ->
                        if (input.isEmpty()) {
                            Text(
                                text = if (snapshot.ready) "输入命令，如 ls / df -h / id" else "终端不可用",
                                fontFamily = MonoFont,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    },
                )
                TermIconButton(
                    icon = Icons.Rounded.KeyboardArrowUp,
                    label = "上一条命令",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    enabled = history.isNotEmpty(),
                    onClick = recallPrev,
                )
                Spacer(Modifier.width(QyraTokens.GapXs))
                RunButton(
                    brush = Brush.linearGradient(mode.colors),
                    enabled = snapshot.ready && input.isNotBlank(),
                    onClick = submit,
                )
            }
        }
    }
}

/**
 * 终端窗顶部的一条输出行。
 *
 * 颜色全部写死：见 TerminalScreen 里关于"深底必须配深色主题文字"的说明。
 * Command 行引擎只存命令本身，提示符 `$ ` 由这里补 —— 引擎不该知道 UI 长什么样。
 */
@Composable
private fun TermLine(line: QyraTermLine) {
    when (line.kind) {
        QyraTermKind.Command -> Row {
            Text(
                text = "\$ ",
                fontFamily = MonoFont,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF7A9BFF),
            )
            Text(
                text = line.text,
                fontFamily = MonoFont,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = Color(0xFFE8ECF6),
            )
        }

        QyraTermKind.Output -> Text(
            text = line.text,
            fontFamily = MonoFont,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            color = Color(0xFFE8ECF6),
        )

        QyraTermKind.Error -> Text(
            text = line.text,
            fontFamily = MonoFont,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            color = QyraTokens.Warn,
        )

        QyraTermKind.Meta -> Text(
            text = line.text,
            fontFamily = MonoFont,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            color = Color(0xFF8792A8),
        )
    }
}

@Composable
private fun Dot(color: Color) {
    Box(
        modifier = Modifier
            .padding(end = 5.dp)
            .size(8.dp)
            .background(color = color, shape = CircleShape),
    )
}

/** 终端窗内的 36dp 图标钮：黑底上不用 pillPanel（那是跟随主题的玻璃材质）。 */
@Composable
private fun TermIconButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(18.dp),
            // 禁用时压暗而不是换色：换色会让人以为这是另一种状态，而这里只是"没得按"。
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
        )
    }
}

/** 执行键：44dp 实心渐变；不可用时退成一块浅底，仍然占位（不然输入行会左右跳）。 */
@Composable
private fun RunButton(brush: Brush, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .then(
                if (enabled) {
                    Modifier.background(brush)
                } else {
                    Modifier.background(scheme.onSurface.copy(alpha = 0.12f))
                },
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardReturn,
            contentDescription = "执行",
            modifier = Modifier.size(18.dp),
            tint = if (enabled) Color.White else scheme.onSurfaceVariant,
        )
    }
}

/** 命令历史条数上限：只用来喂「上一条」，不是日志。 */
private const val HISTORY_LIMIT = 50
