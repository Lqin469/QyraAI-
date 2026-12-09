package com.qyra.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.statusDot
import com.qyra.ai.ui.components.QyraCard
import com.qyra.ai.ui.components.QyraKeyValue
import com.qyra.ai.ui.components.QyraStatusPill
import com.qyra.ai.ui.theme.QyraTokens

/**
 * 工作台覆盖页：三条执行链路的现状一屏看完。
 *
 * 2.1 起多了「当前模式」的归属标注 —— 内置引擎属于 DeepSeek 模式，容器与远程
 * 主机属于 AiQyll 模式。切模式后这里的高亮会跟着变，是模式反馈的第二处落点。
 */
@Composable
fun WorkspaceScreen(mode: QyraMode) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QyraTokens.GapLg, vertical = QyraTokens.GapSm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "当前模式：${mode.label}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            QyraStatusPill(mode.status, mode.statusDot())
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = QyraTokens.GapLg,
                end = QyraTokens.GapLg,
                bottom = QyraTokens.GapXxl,
            ),
            verticalArrangement = Arrangement.spacedBy(QyraTokens.GapMd),
        ) {
            item {
                BackendCard(
                    icon = Icons.Rounded.Memory,
                    title = "内置引擎",
                    detail = "无需容器，随应用启动 · DeepSeek 模式",
                    state = "已接入",
                    current = mode == QyraMode.DeepSeek,
                    accent = mode.colors.last(),
                    rows = listOf(
                        "模型" to "DeepSeek-V3 / R1",
                        "协议" to "OpenAI 兼容 · SSE",
                        "端点" to "api.deepseek.com",
                    ),
                )
            }
            item {
                BackendCard(
                    icon = Icons.Rounded.CloudQueue,
                    title = "本地容器",
                    detail = "本机 shell 已接管 · Alpine 容器未拉取",
                    state = "部分接管",
                    current = mode == QyraMode.AiQyll,
                    accent = mode.colors.last(),
                    rows = listOf(
                        "终端" to "本机 /system/bin/sh",
                        "镜像" to "未拉取",
                        "根文件系统" to "App 私有目录",
                    ),
                )
            }
            item {
                BackendCard(
                    icon = Icons.Rounded.Hub,
                    title = "远程主机",
                    detail = "SSH / 加密隧道 · AiQyll 模式",
                    state = "未配置",
                    current = false,
                    accent = mode.colors.last(),
                    rows = listOf(
                        "主机" to "—",
                        "认证" to "未保存",
                        "通道" to "未建立",
                    ),
                )
            }
        }
    }
}

@Composable
private fun BackendCard(
    icon: ImageVector,
    title: String,
    detail: String,
    state: String,
    current: Boolean,
    accent: Color,
    rows: List<Pair<String, String>>,
) {
    QyraCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(
                        brush = QyraTokens.Gradient,
                        shape = RoundedCornerShape(QyraTokens.RadiusSm),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(QyraTokens.GapMd))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (current) {
                        Spacer(Modifier.width(QyraTokens.GapSm))
                        // 「当前模式」的胶囊必须跟随模式色：写死 Cyan 会在 DeepSeek
                        // 模式下让紫蓝页面上多出一个青绿标记，一屏两个色相。
                        QyraStatusPill("当前模式", accent, mono = true)
                    }
                }
                Text(
                    text = detail,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 状态自己决定点色：能用的链路配 Ok 绿，没接的才配 Warn。
            // 写死 Warn 会让已经能用的那条链路挂着一个"警告"点。
            val dotColor = if (state == "已接入" || state == "部分接管") QyraTokens.Ok else QyraTokens.Warn
            QyraStatusPill(state, dotColor)
        }
        Spacer(Modifier.height(QyraTokens.GapMd))
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            shape = RoundedCornerShape(QyraTokens.RadiusSm),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = QyraTokens.GapSm)) {
                rows.forEach { (k, v) -> QyraKeyValue(k, v) }
            }
        }
    }
}
