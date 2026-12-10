package com.qyra.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.components.QyraCard
import com.qyra.ai.ui.config.QyraSkill
import com.qyra.ai.ui.theme.QyraTokens

/**
 * 【技能】—— 一份可复用提示词的清单（2.8）。
 *
 * 三件事：**装**（新建自定义技能）、**启停**（开关）、**挂到输入框**（插入）。
 *
 * 为什么"插入"而不是"发送时自动拼上"：模板一旦不可见地进入请求体，用户就永远
 * 不知道模型到底收到了什么；插进输入框是**看得见、改得动、能删一半再发**的。
 *
 * 为什么内置技能不能删只能停用：它们是"怎么问才问得清楚"的示例。删掉之后
 * 用户想恢复就只能重装，而它只占几行文字。
 */
@Composable
internal fun SkillSection(
    mode: QyraMode,
    skills: List<QyraSkill>,
    onSkillsSave: (List<QyraSkill>) -> Unit,
    onInsert: (QyraSkill) -> Unit,
    /** 二级设置页里整页已经叫「技能」，卡内再写一遍标题会重复。 */
    showHeader: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = mode.colors.last()
    // 展开中的那条：一次只展开一条。全部展开时这个卡片会有两三屏高，
    // 而用户点开它只是想知道"这段提示词到底写了什么"。
    var expandedId by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }

    QyraCard {
        if (showHeader) {
            Text(
                text = "技能",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "一段可复用的提示词。点「插入」把它填进对话输入框，改完再发。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(QyraTokens.GapSm))
        } else {
            Text(
                text = "开关只决定它是否出现在可插入列表里；「插入」把正文填进对话输入框，改完再发。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(QyraTokens.GapSm))
        }

        if (skills.isEmpty()) {
            Text(
                text = "还没有技能 · 下面可以新建一条",
                fontSize = 13.sp,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = QyraTokens.GapSm),
            )
        }

        skills.forEach { skill ->
            val expanded = expandedId == skill.id
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(QyraTokens.RadiusSm))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (expanded) "收起" else "展开提示词",
                        ) { expandedId = if (expanded) null else skill.id }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = skill.name,
                                fontSize = 13.5.sp,
                                // 停用的技能不抢注意力，但仍然可读 —— 灰到看不清
                                // 会让人以为它已经被删了。
                                color = if (skill.enabled) scheme.onSurface else scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (skill.builtin) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "内置",
                                    fontSize = 10.sp,
                                    color = accent,
                                )
                            }
                        }
                        Text(
                            text = skill.summary,
                            fontSize = 11.5.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Switch(
                        checked = skill.enabled,
                        onCheckedChange = { on ->
                            onSkillsSave(
                                skills.map { if (it.id == skill.id) it.copy(enabled = on) else it },
                            )
                        },
                        // 轨道必须跟**模式色**走。默认的 primary 是品牌紫，在 AiQyll
                        // （青绿）页面上就是一个外来颜色 —— 2.4 用户说的"配色杂乱"
                        // 指的就是这种：同一屏出现两套强调色。
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = accent,
                            checkedBorderColor = accent,
                            uncheckedThumbColor = scheme.onSurfaceVariant,
                            uncheckedTrackColor = scheme.surfaceVariant,
                            uncheckedBorderColor = scheme.outline,
                        ),
                        // 不套 .size() 压尺寸：Material3 的 Switch 内部按固定比例排布
                        // 轨道与滑块，硬压会把滑块挤成椭圆。默认 52×32 这一行放得下。
                    )
                }

                if (expanded) {
                    // 提示词正文用可读的 12.5sp 正文色，不用等宽字：
                    // 它是要被读懂的句子，不是日志。
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(QyraTokens.RadiusSm))
                            .background(scheme.surfaceVariant.copy(alpha = 0.4f))
                            .padding(QyraTokens.GapMd),
                    ) {
                        Text(
                            text = skill.prompt,
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = scheme.onSurface,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(QyraTokens.GapSm),
                    ) {
                        Text(
                            text = "插入到输入框",
                            fontSize = 13.sp,
                            color = if (skill.enabled) accent else scheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(QyraTokens.RadiusSm))
                                .clickable(enabled = skill.enabled) { onInsert(skill) }
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        if (!skill.builtin) {
                            Text(
                                text = "删除",
                                fontSize = 13.sp,
                                color = scheme.error,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(QyraTokens.RadiusSm))
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = "删除技能 ${skill.name}",
                                    ) { onSkillsSave(skills.filterNot { it.id == skill.id }) }
                                    .padding(vertical = 6.dp, horizontal = 2.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(color = scheme.outline.copy(alpha = 0.4f), thickness = 0.6.dp)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(QyraTokens.RadiusSm))
                .clickable(role = Role.Button, onClickLabel = "新建技能") { creating = true }
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = accent,
            )
            Spacer(Modifier.width(QyraTokens.GapSm))
            Text(text = "新建技能", fontSize = 13.sp, color = scheme.onSurface)
        }
    }

    if (creating) {
        SkillEditorDialog(
            onConfirm = { name, prompt ->
                creating = false
                val id = "custom-${System.currentTimeMillis().toString(36)}"
                // 自定义技能一律排在内置之后：内置那三条是"常用"，自己加的是"补充"。
                onSkillsSave(skills + QyraSkill(id = id, name = name, summary = "自定义", prompt = prompt))
            },
            onDismiss = { creating = false },
        )
    }
}

/** 新建技能：名字 + 正文。两栏都必填，正文是它唯一的价值所在。 */
@Composable
private fun SkillEditorDialog(
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    val ready = name.trim().isNotEmpty() && prompt.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(QyraTokens.RadiusMd),
        containerColor = scheme.surface,
        title = {
            Text(
                text = "新建技能",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
            )
        },
        text = {
            Column {
                SkillField(
                    value = name,
                    onValueChange = { if (it.length <= 20) name = it },
                    placeholder = "名字（最多 20 字）",
                    singleLine = true,
                )
                Spacer(Modifier.height(QyraTokens.GapSm))
                SkillField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    placeholder = "提示词正文",
                    singleLine = false,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${prompt.length} 字",
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = ready, onClick = { onConfirm(name.trim(), prompt.trim()) }) {
                Text(
                    text = "添加",
                    color = if (ready) QyraTokens.Seed else scheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消", color = scheme.onSurfaceVariant)
            }
        },
    )
}

@Composable
private fun SkillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    singleLine: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (singleLine) 44.dp else 120.dp)
            .clip(RoundedCornerShape(QyraTokens.RadiusSm))
            .background(scheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = QyraTokens.GapMd, vertical = 12.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(fontSize = 13.5.sp, color = scheme.onSurface),
            singleLine = singleLine,
            cursorBrush = SolidColor(QyraTokens.Seed),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 13.5.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                inner()
            },
        )
    }
}
