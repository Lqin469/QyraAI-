package com.qyra.ai.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.components.QyraBrandMark
import com.qyra.ai.ui.components.QyraCard
import com.qyra.ai.ui.components.QyraKeyValue
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.components.QyraStatusPill
import com.qyra.ai.ui.theme.MonoFont
import com.qyra.ai.ui.theme.QyraTokens

/**
 * 设置页。
 *
 * 首版只放"现在就能生效"的项：外观三态。其余能力（引擎、容器、远程主机、
 * 权限、动效档位）随对应模块接入后再出现 —— 不放点了没反应的假开关。
 */
@Composable
fun SettingsScreen(
    dark: Boolean,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    mode: QyraMode,
    onModeChange: (QyraMode) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = QyraTokens.GapLg),
            verticalArrangement = Arrangement.spacedBy(QyraTokens.GapMd),
        ) {
            QyraCard {
                Text(
                    text = "运行模式",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(QyraTokens.GapSm))
                QyraMode.entries.forEach { m ->
                    ModeOption(
                        mode = m,
                        selected = m == mode,
                        onSelect = { onModeChange(m) },
                    )
                    if (m != QyraMode.entries.last()) Spacer(Modifier.height(QyraTokens.GapSm))
                }
                Spacer(Modifier.height(QyraTokens.GapSm))
                Text(
                    text = "两种模式共用同一套版式与动效，只切换执行链路、配色与起步预设。"
                        + "切换后对话页会立刻跟着变，不需要重启。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            QyraCard {
                Text(
                    text = "外观",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(QyraTokens.GapMd))
                Row(horizontalArrangement = Arrangement.spacedBy(QyraTokens.GapSm)) {
                    ThemeChoice("跟随系统", 0, themeMode, onThemeModeChange, Modifier.weight(1f))
                    ThemeChoice("深色", 1, themeMode, onThemeModeChange, Modifier.weight(1f))
                    ThemeChoice("浅色", 2, themeMode, onThemeModeChange, Modifier.weight(1f))
                }
                Spacer(Modifier.height(QyraTokens.GapSm))
                Text(
                    text = "对话页的玻璃材质会随深浅色自动切换明暗，不需要单独设置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "手机上的 AI 开发工作站",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(QyraTokens.GapMd))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), thickness = 0.8.dp)
                Spacer(Modifier.height(QyraTokens.GapSm))
                QyraKeyValue("版本", "2.2.0 (4)")
                QyraKeyValue("当前模式", mode.label + " · " + mode.status)
                QyraKeyValue("内核契约", "qyra-contract/1")
                QyraKeyValue("Flutter 引擎", "add-to-app / 单引擎")
            }

            QyraCard {
                Text(
                    text = "开源与来源",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(QyraTokens.GapSm))
                Text(
                    text = "本应用由两个上游项目合并重构：dsh-Go（AGPL-3.0，提供 Dart UI 骨架、动效与材质系统）"
                        + "与 AiCode / 13-Qyaill（GPL-3.0，提供 Android 原生容器与终端能力）。"
                        + "合并后的整体以 AGPL-3.0 发布，修改与分发需保留同样的许可与来源声明。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    text = "当前版本的能力边界",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(QyraTokens.GapSm))
                listOf(
                    "已完成 · 自适应外壳（手机底部导航 / 平板侧栏）",
                    "已完成 · 对话页玻璃材质与动效（本地演示数据）",
                    "未接入 · DSH 引擎、容器、终端、远程主机",
                ).forEach { line ->
                    Text(
                        text = line,
                        fontFamily = MonoFont,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }

            Spacer(Modifier.height(QyraTokens.GapXl))
        }
    }
}

@Composable
private fun ThemeChoice(
    label: String,
    value: Int,
    current: Int,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = current == value
    Surface(
        modifier = modifier
            .height(42.dp)
            .clickable { onPick(value) },
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        color = if (active) {
            androidx.compose.ui.graphics.Color.Transparent
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        },
        border = BorderStroke(
            0.8.dp,
            if (active) QyraTokens.Cyan.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (active) {
                        Modifier.background(QyraTokens.Gradient)
                    } else {
                        Modifier
                    },
                ),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = 12.5.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 模式选项：单选行。选中时左侧色条 + 渐变描边 + 右侧对勾，未选中只有细线。
 *
 * 为什么放在设置页：2.2 把模式切换从主界面移走，它属于"一次性配置"而不是
 * 高频操作；放在这里能让输入容器只保留一个焦点。
 */
@Composable
private fun ModeOption(mode: QyraMode, selected: Boolean, onSelect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(QyraTokens.RadiusSm),
        color = if (selected) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        } else {
            Color.Transparent
        },
        border = BorderStroke(
            0.8.dp,
            if (selected) mode.colors.last().copy(alpha = 0.7f) else scheme.outline,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左侧色条：模式色的最小化表达，比整行染色克制。
            Box(
                modifier = Modifier
                    .size(width = 4.dp, height = 30.dp)
                    .background(Brush.linearGradient(mode.colors), RoundedCornerShape(2.dp)),
            )
            Spacer(Modifier.width(QyraTokens.GapMd))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = mode.label,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.width(QyraTokens.GapSm))
                    Text(
                        text = mode.status,
                        fontFamily = MonoFont,
                        fontSize = 10.5.sp,
                        color = QyraTokens.Warn,
                    )
                }
                Text(
                    text = mode.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (selected) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = "已选中",
                    modifier = Modifier.size(18.dp),
                    tint = mode.colors.last(),
                )
            }
        }
    }
}
