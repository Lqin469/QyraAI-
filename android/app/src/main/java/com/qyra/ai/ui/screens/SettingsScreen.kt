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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.components.QyraBrandMark
import com.qyra.ai.ui.components.QyraCard
import com.qyra.ai.ui.components.QyraKeyValue
import com.qyra.ai.ui.components.QyraStatusPill
import com.qyra.ai.ui.theme.QyraTokens

/**
 * 设置页。
 *
 * 2.3 起只保留"外观 / 关于 / 来源 / 能力边界"这类**一次性、低频**的项：
 * 「运行模式」与「模型与参数」都搬到了「模型与参数」面板（侧栏入口、对话页状态胶囊
 * 两处可达），因为切换后需要立刻看到对话页的配色变化 —— 放在半屏面板里比藏在设置深处更快。
 *
 * 2.5 重排：**外观 → 能力边界 → 开源与来源 → 应用信息**。
 * 判据是"越常看越靠上"：外观是唯一会反复改的项；能力边界是用户最容易误解的地方
 * （以为已经能跑容器），必须紧跟在后面说清楚；许可与版本号是声明，沉底即可。
 * 2.4 把版本号写死在品牌介绍里（还停在 2.3.0），既是旧值又抢了品牌行的注意力。
 */
@Composable
fun SettingsScreen(
    dark: Boolean,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    mode: QyraMode,
) {
    val context = LocalContext.current
    // 版本号从 PackageManager 读：写死的字符串一定会过期（2.4 的界面上就是 2.3.0 (5)），
    // 而 build.gradle.kts 里的 versionName/versionCode 是唯一真源。
    val versionName = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "—"

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = QyraTokens.GapLg),
            verticalArrangement = Arrangement.spacedBy(QyraTokens.GapMd),
        ) {
            // ① 外观：唯一会反复改的项，放最上面。
            QyraCard {
                Text(
                    text = "外观",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(QyraTokens.GapMd))
                Row(horizontalArrangement = Arrangement.spacedBy(QyraTokens.GapSm)) {
                    ThemeChoice("跟随系统", 0, themeMode, mode, onThemeModeChange, Modifier.weight(1f))
                    ThemeChoice("深色", 1, themeMode, mode, onThemeModeChange, Modifier.weight(1f))
                    ThemeChoice("浅色", 2, themeMode, mode, onThemeModeChange, Modifier.weight(1f))
                }
                Spacer(Modifier.height(QyraTokens.GapSm))
                Text(
                    text = "对话页的玻璃材质会随深浅色自动切换明暗，不需要单独设置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ② 能力边界：一句话说清"哪些真能用、哪些只是界面"，用正文排版而不是等宽字。
            QyraCard {
                Text(
                    text = "当前版本的能力边界",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "界面上标注「未接入 / 未接管」的，就是真的还不能用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(QyraTokens.GapSm))
                CapabilityRow("已完成", "自适应外壳、对话页、本地会话、参数面板", QyraTokens.Ok)
                CapabilityRow("已接入", "内置 DeepSeek：填好密钥即可真实对话", QyraTokens.Cyan)
                CapabilityRow("未接管", "容器 / 终端 / 远程主机（AiQyll 链路）", QyraTokens.Warn)
            }

            // ③ 开源与来源：声明性内容，段落压到三行以内。
            QyraCard {
                Text(
                    text = "开源与来源",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(QyraTokens.GapSm))
                Text(
                    text = "由 dsh-Go（AGPL-3.0，Dart UI 骨架与材质系统）与 "
                        + "AiCode / 13-Qyaill（GPL-3.0，容器与终端能力）合并重构。"
                        + "整体以 AGPL-3.0 发布，修改与分发需保留同样的许可与来源声明。",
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

            // ④ 应用信息：品牌 + 构建事实，版本号从构建产物读。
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
                QyraKeyValue("版本", versionName)
                QyraKeyValue("当前模式", mode.label + " · " + mode.status)
                QyraKeyValue("包名", "com.qyra.ai")
                QyraKeyValue("内核契约", "qyra-contract/1")
            }

            Spacer(Modifier.height(QyraTokens.GapXl))
        }
    }
}

/**
 * 能力边界的一行：色点 + 状态词 + 说明。
 *
 * 2.4 用的是 `MonoFont` 12sp 三行 —— 等宽字是给路径与命令的，用来写中文说明会让
 * 每一行看起来都像日志输出，读者会跳过。这里换成正文 13sp + 一个 6dp 圆点。
 */
@Composable
private fun CapabilityRow(label: String, detail: String, dot: Color) {
    Row(
        modifier = Modifier.padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 7.dp)
                .size(6.dp)
                .background(dot, CircleShape),
        )
        Spacer(Modifier.width(QyraTokens.GapSm))
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = detail,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ThemeChoice(
    label: String,
    value: Int,
    current: Int,
    mode: QyraMode,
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
            Color.Transparent
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        },
        border = BorderStroke(
            0.8.dp,
            if (active) Color.Transparent else MaterialTheme.colorScheme.outline,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    // 2.5：选中底色跟着**当前运行模式**走。
                    // 2.4 这里写死的是品牌紫→蓝→青渐变，于是 AiQyll（青绿）模式下
                    // 会同时出现紫和青两套强调色 —— 用户说的"配色杂乱"里最刺眼的一处。
                    if (active) {
                        Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(mode.colors))
                    } else {
                        Modifier
                    },
                ),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
