package com.qyra.ai.ui.screens.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.theme.QyraTokens

/**
 * 设置页的一级分组。
 *
 * 分组名照 AiQyll 的骨架原样搬（通用设置 / AI 配置 / 数据与诊断 / 权限与后台 /
 * 帮助与关于），因为它已经按"用户会为什么事来翻设置"分好了类：调外观、调模型、
 * 清东西、给权限、看说明。自己再发明一套分组，用户从别的 App 过来就得重学一遍。
 *
 * **只保留有真实入口的组**：AiQyll 的「运行环境」组在 QyraAI 侧一个能做的都没有
 * （容器 / 代理 / 远程 / 局域网全未接入），空组或占位行都只会让人白点一次。
 */
enum class SettingsGroup(val label: String) {
    General("通用设置"),
    Ai("AI 配置"),
    Data("数据与诊断"),
    System("权限与后台"),
    Help("帮助与关于"),
}

/**
 * 一级菜单的入口。
 *
 * 每一条都必须点得进去、进去有真东西。判定标准只有一条：**这一页的改动会落地吗**——
 * 会写配置、会改本机文件、会真的跳系统页，才配出现在这里。
 */
enum class SettingsPage(
    val title: String,
    val subtitle: String,
    val group: SettingsGroup,
    val icon: ImageVector,
) {
    Appearance("主题外观", "跟随系统 / 深色 / 浅色", SettingsGroup.General, Icons.Rounded.Palette),
    Terminal("终端设置", "命令超时与本机 shell", SettingsGroup.General, Icons.Rounded.Terminal),

    Provider("AI 供应商", "密钥、端点与模型列表", SettingsGroup.Ai, Icons.Rounded.Cloud),
    DefaultModel("默认模型", "这一轮对话用哪个模型", SettingsGroup.Ai, Icons.Rounded.Memory),
    Params("模型与参数", "温度、Top-P 与上下文", SettingsGroup.Ai, Icons.Rounded.Tune),
    Skills("技能", "可复用的整套提示词", SettingsGroup.Ai, Icons.Rounded.Extension),
    Prompts("提示词", "常用片段，一点插入", SettingsGroup.Ai, Icons.Rounded.FormatQuote),

    Balance("账户余额", "服务商那边还剩多少", SettingsGroup.Data, Icons.Rounded.AccountBalanceWallet),
    Storage("存储", "本机占用与清理", SettingsGroup.Data, Icons.Rounded.Storage),
    Backup("备份与还原", "导出 / 导入配置", SettingsGroup.Data, Icons.Rounded.Backup),

    AppPermissions("应用权限", "系统里的开关", SettingsGroup.System, Icons.Rounded.Shield),

    Manual("使用手册", "从哪儿开始点", SettingsGroup.Help, Icons.AutoMirrored.Rounded.MenuBook),
    Licenses("开源与来源", "许可与上游", SettingsGroup.Help, Icons.Rounded.Code),
    About("关于", "版本与构建事实", SettingsGroup.Help, Icons.Rounded.Info),
    ;

    companion object {
        /** 按分组取出入口，顺序与枚举声明一致。 */
        fun of(group: SettingsGroup): List<SettingsPage> = entries.filter { it.group == group }
    }
}

/**
 * 分组小标题：11.5sp 灰字，左缩进对齐卡片内文。
 *
 * 不用全大写、不加底色 —— AiQyll 用的是同一档灰字，用户已经习惯"灰字就是分组标题"。
 */
@Composable
fun SettingsGroupHeader(text: String) {
    Text(
        text = text,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = QyraTokens.GapXs, bottom = QyraTokens.GapSm),
    )
}

/**
 * 一级菜单的一行：方块图标底 + 标题 + 副标题 + 右箭头。
 *
 * **图标底用中性色，不用模式色**：一屏 14 行如果都铺模式色渐变，强调就彻底失效了
 * （项目铁律：一屏模式色 ≤2 处）。这里模式色只留给顶栏徽标与二级页的按钮。
 *
 * 按压反馈是 QyraAI 自己的做法：**只缩到 0.985 + 淡底**，用 [QyraTokens.PressMs]
 * 一条 tween 收完，没有 AiQyll 那种松手回弹过冲 —— 回弹在长列表里连点几行会显得
 * 界面在抖。缩放在 graphicsLayer 上做，不触发布局重排。
 */
@Composable
fun SettingsMenuRow(
    page: SettingsPage,
    onOpen: () -> Unit,
    showDivider: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = tween(QyraTokens.PressMs),
        label = "settingsRowScale",
    )

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .background(
                    if (pressed) scheme.surfaceVariant.copy(alpha = 0.45f) else Color.Transparent,
                )
                .clickable(
                    interactionSource = interaction,
                    // 自己画按压底，不再叠一层水波纹：两层反馈叠在一起会显得"点一下闪两下"。
                    indication = null,
                    role = Role.Button,
                    onClickLabel = page.title,
                    onClick = onOpen,
                )
                .padding(horizontal = QyraTokens.GapLg, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(
                        // 中性底 + 细描边：深色下不至于和卡片糊在一起，浅色下也不会发灰。
                        scheme.surfaceVariant,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = page.icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = scheme.onSurface,
                )
            }
            Spacer(Modifier.width(QyraTokens.GapMd))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = page.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                )
                Text(
                    text = page.subtitle,
                    fontSize = 11.5.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = scheme.onSurfaceVariant,
            )
        }
        if (showDivider) {
            // 分隔线左对齐到标题文字（30 图标 + 12 间距 = 42），不横贯整张卡。
            HorizontalDivider(
                modifier = Modifier.padding(start = 42.dp + QyraTokens.GapLg, end = QyraTokens.GapLg),
                thickness = 0.6.dp,
                color = scheme.outline.copy(alpha = 0.45f),
            )
        }
    }
}

/**
 * 二级页顶栏：返回 + 标题 + 一行说明。
 *
 * 返回箭头 44dp 热区；标题不用 17sp 的大字（二级页内容密度比首页高，大字会把
 * 首屏内容挤下去），用 16sp + 副标题 11.5sp。
 */
@Composable
fun SettingsPageHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = QyraTokens.GapSm, end = QyraTokens.GapLg, top = QyraTokens.GapXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(50))
                .clickable(role = Role.Button, onClickLabel = "返回设置", onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = scheme.onSurface,
            )
        }
        Spacer(Modifier.width(QyraTokens.GapXs))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}
