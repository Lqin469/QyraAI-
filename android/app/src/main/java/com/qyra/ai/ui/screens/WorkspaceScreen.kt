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
import androidx.compose.ui.graphics.Brush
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
 * 2.8 起归属关系变了：**内置引擎是两种模式共用的**（同一把密钥、同一个模型、
 * 同一条 SSE 流），只有本机终端与远程主机是 AiQyll 独占。所以「内置引擎」这张卡
 * 挂的徽标是「两种模式共用」而不是「当前模式」——否则 AiQyll 下会出现两个
 * 「当前模式」胶囊，等于什么都没说。
 *
 * 卡片文字只写真做得到的事：第三张卡是「本机终端」，不是「本地容器」。没有
 * Alpine、没有 rootfs、没有 proot，用的就是 App 自己 uid 下的 /system/bin/sh。
 */
@Composable
fun WorkspaceScreen(mode: QyraMode, modelName: String = "") {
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
                    detail = "随应用启动，两种模式共用",
                    state = "已接入",
                    badge = "两类共用",
                    accent = mode.colors,
                    rows = listOf(
                        "模型" to modelName.ifBlank { "未选择" },
                        "协议" to "OpenAI 兼容 · SSE",
                        "端点" to "设置 → 连接与密钥",
                    ),
                )
            }
            item {
                BackendCard(
                    icon = Icons.Rounded.CloudQueue,
                    title = "本机终端",
                    detail = "sh + 文件操作 · AiQyll 模式",
                    state = "运行中",
                    badge = if (mode == QyraMode.AiQyll) "当前模式" else null,
                    accent = mode.colors,
                    rows = listOf(
                        "终端" to "本机 /system/bin/sh",
                        // 与 TerminalScreen 顶条的 cwdLabel 同一套相对显示：~ = <data>/files/terminal
                        "工作目录" to "~/workspace",
                        "权限" to "App 私有目录",
                    ),
                )
            }
            item {
                BackendCard(
                    icon = Icons.Rounded.Hub,
                    title = "远程主机",
                    detail = "SSH / 加密隧道 · AiQyll 模式",
                    state = "未配置",
                    badge = null,
                    accent = mode.colors,
                    rows = listOf(
                        "主机" to "—",
                        "认证" to "—",
                        "通道" to "—",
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
    badge: String?,
    /** 模式色两端：第一端到第二端做图标底渐变，第二端做徽标色。 */
    accent: List<Color>,
    rows: List<Pair<String, String>>,
) {
    QyraCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(
                        brush = Brush.linearGradient(accent),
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
                    if (badge != null) {
                        Spacer(Modifier.width(QyraTokens.GapSm))
                        // 徽标必须跟随模式色：写死 Cyan 会在 DeepSeek 模式下让紫蓝页面
                        // 上多出一个青绿标记，一屏两个色相。
                        QyraStatusPill(badge, accent.last(), mono = true)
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
            val dotColor = if (state != "未配置") QyraTokens.Ok else QyraTokens.Warn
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
