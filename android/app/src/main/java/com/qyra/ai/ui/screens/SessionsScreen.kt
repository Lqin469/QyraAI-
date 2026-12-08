package com.qyra.ai.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.components.QyraStatusPill
import com.qyra.ai.ui.theme.MonoFont
import com.qyra.ai.ui.theme.QyraTokens

/**
 * 会话覆盖页。
 *
 * 原本这是平板侧栏的内容，2.1 取消侧栏后改成独立覆盖页 —— 手机上也能到，
 * 平板不再独占。会话列表本身仍来自本地演示数据：真实会话要等引擎接入后
 * 由 `dsh_client` 的 session 事件流提供。
 */
@Composable
fun SessionsScreen(mode: QyraMode) {
    val demos = listOf(
        Triple("重构 qyra 内核的 RPC 层", "昨天", QyraMode.DeepSeek),
        Triple("给终端页加长按选择", "昨天", QyraMode.AiQyll),
        Triple("排查平板布局下的焦点跳动", "12-06", QyraMode.DeepSeek),
        Triple("容器里跑一次全量构建", "12-06", QyraMode.AiQyll),
    )

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QyraTokens.GapLg, vertical = QyraTokens.GapSm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "本地演示数据 · 引擎接入后为真实会话",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            QyraStatusPill("${mode.status}", QyraTokens.Warn)
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QyraTokens.GapLg)
                .clickable { /* 新建会话：待引擎接入后落地 */ },
            shape = RoundedCornerShape(QyraTokens.RadiusMd),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            border = androidx.compose.foundation.BorderStroke(
                0.8.dp,
                MaterialTheme.colorScheme.outline,
            ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(QyraTokens.GapSm))
                Text(
                    text = "新建会话",
                    fontSize = 13.5.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Spacer(Modifier.height(QyraTokens.GapMd))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = QyraTokens.GapLg,
                end = QyraTokens.GapLg,
                bottom = QyraTokens.GapXxl,
            ),
            verticalArrangement = Arrangement.spacedBy(QyraTokens.GapSm),
        ) {
            items(demos.size) { i ->
                val (title, whenText, sessionMode) = demos[i]
                SessionRow(
                    title = title,
                    whenText = whenText,
                    sessionMode = sessionMode,
                    active = sessionMode == mode,
                )
            }
        }
    }
}

@Composable
private fun SessionRow(
    title: String,
    whenText: String,
    sessionMode: QyraMode,
    active: Boolean,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { /* 打开会话：待引擎接入 */ },
        shape = RoundedCornerShape(QyraTokens.RadiusMd),
        color = if (active) {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.45f)
        },
        border = androidx.compose.foundation.BorderStroke(
            0.8.dp,
            if (active) sessionMode.colors.last().copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 模式色点：一眼看出这条会话属于哪条执行链路。
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(Brush.linearGradient(sessionMode.colors), RoundedCornerShape(50)),
            )
            Spacer(Modifier.width(QyraTokens.GapSm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 13.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = "${sessionMode.label} · $whenText",
                    fontFamily = MonoFont,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.Rounded.ChatBubbleOutline,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
