package com.qyra.ai.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.components.QyraBrandMark
import com.qyra.ai.ui.components.QyraCard
import com.qyra.ai.ui.components.QyraStatusPill
import com.qyra.ai.ui.config.QyraConfig
import com.qyra.ai.ui.config.QyraModelOption
import com.qyra.ai.ui.config.QyraPrompt
import com.qyra.ai.ui.config.QyraSkill
import com.qyra.ai.ui.screens.settings.SettingsGroup
import com.qyra.ai.ui.screens.settings.SettingsGroupHeader
import com.qyra.ai.ui.screens.settings.SettingsMenuRow
import com.qyra.ai.ui.screens.settings.SettingsPage
import com.qyra.ai.ui.screens.settings.SettingsPageHeader
import com.qyra.ai.ui.theme.QyraTokens

/**
 * 设置页（2.9.1 重构）。
 *
 * 结构照 AiQyll：**一级分组菜单 → 二级详情页**。返回栈只用 `SettingsPage?`
 * 的 null / 非 null 表达，不用 List —— 这里最多两级且不存在"详情里再进详情"，
 * 上栈只会多一个永远为空的判断。
 *
 * 只放**真能落地**的入口（判定标准见 [SettingsPage]）。AiQyll 的「运行环境」整组
 * （容器 / 代理 / 远程 / 局域网）以及 MCP、子代理、悬浮窗、设备访问、Token 统计、
 * 使用统计、日志、重新引导、背景图、语言，在 QyraAI 侧还没有对应能力 ——
 * 摆上去只能做占位，按规则不做。
 *
 * 视觉与动效是 QyraAI 自己的，不照抄 AiQyll：
 * · 卡片组 + 中性图标方块底，模式色只出现在顶栏徽标（一屏 ≤2 处）；
 * · 按压只缩 0.985 + 淡底，一条 tween 收完，没有回弹过冲；
 * · 二级页水平位移 + 淡入，进入从右来、返回从左来。
 */
@Composable
fun SettingsScreen(
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    mode: QyraMode,
    config: QyraConfig,
    onConfigSave: (QyraConfig) -> Unit,
    onModelsSave: (List<QyraModelOption>) -> Unit,
    skills: List<QyraSkill>,
    onSkillsSave: (List<QyraSkill>) -> Unit,
    onInsertSkill: (QyraSkill) -> Unit,
    prompts: List<QyraPrompt>,
    onPromptsSave: (List<QyraPrompt>) -> Unit,
    onInsertPrompt: (QyraPrompt) -> Unit,
    terminalTimeout: Int,
    onTerminalTimeoutChange: (Int) -> Unit,
    onOpenTerminal: () -> Unit,
    onClose: () -> Unit,
) {
    var page by remember { mutableStateOf<SettingsPage?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        if (page == null) {
            SettingsMenuHeader(mode = mode, onClose = onClose)
        }

        AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val forward = targetState != null
                // sizeTransform 给 null：新旧页尺寸本就一致，默认的尺寸补间会把
                // 退出页裁成窄条拖影。
                ContentTransform(
                    targetContentEnter = if (forward) {
                        slideInHorizontally(tween(QyraTokens.StandardMs)) { it / 5 } +
                            fadeIn(tween(QyraTokens.QuickMs))
                    } else {
                        slideInHorizontally(tween(QyraTokens.StandardMs)) { -it / 5 } +
                            fadeIn(tween(QyraTokens.QuickMs))
                    },
                    initialContentExit = if (forward) {
                        slideOutHorizontally(tween(QyraTokens.StandardMs)) { -it / 8 } +
                            fadeOut(tween(QyraTokens.QuickMs))
                    } else {
                        slideOutHorizontally(tween(QyraTokens.StandardMs)) { it / 8 } +
                            fadeOut(tween(QyraTokens.QuickMs))
                    },
                    sizeTransform = null,
                )
            },
            label = "settingsPage",
        ) { current ->
            if (current == null) {
                SettingsMenu(onOpen = { page = it })
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    SettingsPageHeader(
                        title = current.title,
                        subtitle = current.subtitle,
                        onBack = { page = null },
                    )
                    SettingsPageBody(
                        page = current,
                        mode = mode,
                        themeMode = themeMode,
                        config = config,
                        skills = skills,
                        prompts = prompts,
                        terminalTimeout = terminalTimeout,
                        onThemeModeChange = onThemeModeChange,
                        onConfigSave = onConfigSave,
                        onModelsSave = onModelsSave,
                        onSkillsSave = onSkillsSave,
                        onInsertSkill = onInsertSkill,
                        onPromptsSave = onPromptsSave,
                        onInsertPrompt = onInsertPrompt,
                        onTerminalTimeoutChange = onTerminalTimeoutChange,
                        onOpenTerminal = onOpenTerminal,
                    )
                }
            }
        }
    }
}

/** 一级首页顶栏：关闭 + 品牌 + 标题 + 模式徽标。 */
@Composable
private fun SettingsMenuHeader(mode: QyraMode, onClose: () -> Unit) {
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
                .clickable(role = Role.Button, onClickLabel = "关闭设置", onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = null,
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
        // 整屏唯一的模式色；第二处留给二级页的主按钮。
        QyraStatusPill(text = mode.label, color = mode.colors.last())
    }
}

/**
 * 一级菜单：按分组排卡片。
 *
 * 组内行紧排（同一张卡内部有分隔线），组与组之间隔一个小标题。
 */
@Composable
private fun SettingsMenu(onOpen: (SettingsPage) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = QyraTokens.GapLg),
        verticalArrangement = Arrangement.spacedBy(QyraTokens.GapSm),
    ) {
        SettingsGroup.entries.forEach { group ->
            val pages = SettingsPage.of(group)
            if (pages.isEmpty()) return@forEach
            SettingsGroupHeader(text = group.label)
            QyraCard(padding = 0.dp) {
                pages.forEachIndexed { index, entry ->
                    SettingsMenuRow(
                        page = entry,
                        onOpen = { onOpen(entry) },
                        showDivider = index != pages.lastIndex,
                    )
                }
            }
        }
        // 底部留白：最后一行紧贴手势条时容易误触。
        Spacer(Modifier.size(QyraTokens.GapXl))
    }
}
