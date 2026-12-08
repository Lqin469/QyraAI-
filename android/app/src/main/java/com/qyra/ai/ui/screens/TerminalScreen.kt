package com.qyra.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.components.QyraStatusPill
import com.qyra.ai.ui.theme.MonoFont
import com.qyra.ai.ui.theme.QyraTokens

/**
 * 终端页。
 *
 * 里程碑 1 不接管真实 shell：这一页把「将要显示什么」画出来，并明确标注
 * 未接管。真实终端来自 AiCode 的 terminal-emulator / terminal-view 两个模块
 * （Termux 组件，经 JitPack 引入），随容器后端一起接入。
 */
@Composable
fun TerminalScreen(mode: QyraMode) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QyraTokens.GapLg, vertical = QyraTokens.GapSm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Alpine 容器内 shell / 远程主机",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            QyraStatusPill("未接管", QyraTokens.Warn, mono = true)
        }

        Column(
            modifier = Modifier
                .padding(horizontal = QyraTokens.GapLg)
                .fillMaxSize(),
        ) {
            if (mode == QyraMode.DeepSeek) {
                // 模式与功能的对应关系要写清楚：终端只在 AiQyll 模式下有意义。
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(QyraTokens.RadiusSm),
                    color = QyraTokens.Warn.copy(alpha = 0.12f),
                    border = androidx.compose.foundation.BorderStroke(0.8.dp, QyraTokens.Warn.copy(alpha = 0.4f)),
                ) {
                    Text(
                        text = "当前是内置 DeepSeek 模式：终端属于 AiQyll 的执行链路，切到 AiQyll 后才会接管。",
                        modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = 9.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(QyraTokens.GapMd))
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(QyraTokens.RadiusMd),
                color = QyraTokens.DarkBg,
                border = androidx.compose.foundation.BorderStroke(
                    0.8.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                ),
            ) {
                Column(modifier = Modifier.padding(QyraTokens.GapMd)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(Color(0xFFF2555A))
                        Dot(Color(0xFFF5A524))
                        Dot(Color(0xFF3DD68C))
                        Spacer(Modifier.width(QyraTokens.GapSm))
                        Text(
                            text = "qyra@local  ~/workspace",
                            fontFamily = MonoFont,
                            fontSize = 11.5.sp,
                            color = Color(0xFF9AA4B8),
                        )
                    }
                    Spacer(Modifier.height(QyraTokens.GapMd))
                    HorizontalDivider(color = Color(0xFF1E2534), thickness = 0.8.dp)
                    Spacer(Modifier.height(QyraTokens.GapMd))

                    Column(
                        modifier = Modifier
                            .height(300.dp)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TermLine("\$ ", "echo \$SHELL", Color(0xFF9FF6FF))
                        TermLine("", "/bin/sh", Color(0xFFE8ECF6))
                        TermLine("\$ ", "apk --version", Color(0xFF9FF6FF))
                        TermLine("", "apk-tools 未安装（容器未接管）", Color(0xFFF5A524))
                        TermLine("\$ ", "qyra --status", Color(0xFF9FF6FF))
                        TermLine("", "backend: none", Color(0xFF9AA4B8))
                        TermLine("", "container: none", Color(0xFF9AA4B8))
                        TermLine("", "engine: none", Color(0xFF9AA4B8))
                    }
                }
            }

            Spacer(Modifier.height(QyraTokens.GapMd))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(QyraTokens.RadiusMd),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "›",
                        fontFamily = MonoFont,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(QyraTokens.GapSm))
                    Text(
                        text = "终端未接管，输入已禁用",
                        fontFamily = MonoFont,
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Dot(color: Color) {
    Surface(
        modifier = Modifier
            .padding(end = 5.dp)
            .height(8.dp)
            .width(8.dp),
        shape = androidx.compose.foundation.shape.CircleShape,
        color = color,
    ) {}
}

@Composable
private fun TermLine(glyph: String, text: String, color: Color) {
    Row {
        if (glyph.isNotEmpty()) {
            Text(
                text = glyph,
                fontFamily = MonoFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF7A9BFF),
            )
        }
        Text(
            text = text,
            fontFamily = MonoFont,
            fontSize = 12.5.sp,
            color = color,
        )
    }
}
