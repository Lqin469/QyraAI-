package com.qyra.ai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraSessionGroup
import com.qyra.ai.ui.QyraSessionItem
import com.qyra.ai.ui.formatSessionWhen
import com.qyra.ai.ui.matchedExcerpt
import com.qyra.ai.ui.pillPanel
import com.qyra.ai.ui.theme.QyraTokens
import com.qyra.ai.ui.theme.qyraSurfaceIsLight

/**
 * 会话列表的三件事：搜索框、分组标题、行。
 *
 * 做成共享组件而不是让抽屉/会话页各写一遍：这两处展示的是**同一张表**，
 * 连"多选态行怎么点"都必须一致 —— 一处点是勾选、一处点是打开，用户会记错。
 *
 * [QyraSessionSlots] 是"谁来做"的部分（回调 + 当前搜索词 + 多选集合），
 * 由 QyraRoot 统一持有：动作面板、重命名弹窗、批量删除都挂在根上，
 * 列表只负责把点击转成意图。
 */
data class QyraSessionSlots(
    val query: String,
    val onQueryChange: (String) -> Unit,
    val multiSelect: Boolean,
    val checked: Set<String>,
    val onToggleCheck: (String) -> Unit,
    val onOpen: (QyraSessionItem) -> Unit,
    val onLongPress: (QyraSessionItem) -> Unit,
)

/**
 * 往 [LazyListScope] 里铺"分组标题 + 一组会话行"。
 *
 * 用 `LazyListScope` 扩展而不是一个 Composable：外层可能还要在列表尾部追加
 * "＋ 新对话"这类条目（抽屉就是），套一层 Column 会把 LazyColumn 的懒加载废掉。
 * 标题的 key 带 `header-` 前缀 —— 会话 id 是时间戳 36 进制串，理论上不会撞，
 * 但"理论不会撞"不该出现在一个要长期迭代的列表里。
 */
fun LazyListScope.qyraSessionGroups(
    groups: List<QyraSessionGroup>,
    activeId: String,
    slots: QyraSessionSlots,
    rowHeight: Dp? = null,
) {
    groups.forEach { group ->
        item(key = "header-${group.label}") {
            Text(
                text = "${group.label} · ${group.items.size}",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = QyraTokens.GapSm,
                        end = QyraTokens.GapSm,
                        top = QyraTokens.GapSm,
                        bottom = 2.dp,
                    ),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        items(group.items, key = { it.id }) { session ->
            QyraSessionRow(
                title = session.title,
                // 正文命中时把副标题换成片段：用户搜的是内容，看不到那一段就不知道为啥它在这。
                subtitle = session.matchedExcerpt(slots.query)
                    ?: "${formatSessionWhen(session.updatedAt)} · ${session.count} 条",
                // 多选态下"高亮"表达的是勾选，不是"当前会话"：两种含义共用一个描边
                // 会让人以为勾中的就等于打开了。
                selected = if (slots.multiSelect) {
                    session.id in slots.checked
                } else {
                    session.id == activeId
                },
                mode = session.mode,
                pinned = session.pinned,
                query = slots.query,
                height = rowHeight,
                onOpen = {
                    if (slots.multiSelect) slots.onToggleCheck(session.id) else slots.onOpen(session)
                },
                // 多选态里长按没有意义（唯一的动作已经变成"勾选"），传 null 让手势直接失效。
                onLongPress = if (slots.multiSelect) null else ({ slots.onLongPress(session) }),
                trailing = if (slots.multiSelect) {
                    {
                        SessionCheckCircle(
                            checked = session.id in slots.checked,
                            accent = session.mode.colors.last(),
                        )
                    }
                } else {
                    null
                },
            )
        }
    }
}

/**
 * 多选态的勾选圈：22dp 的圈，选中时填充模式色并画勾。
 *
 * 画在行尾而不是行首：行首是模式色点，两个圆形贴在一起会看起来像一个小图标。
 * 不可点（整行点击已经负责切换）—— 一个可点的圈嵌在可点的行里，
 * 就必须处理"点圈的边缘算谁的"，而这里没有必要制造这个歧义。
 */
@Composable
fun SessionCheckCircle(checked: Boolean, accent: Color) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(34.dp)
            .padding(end = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(21.dp)
                .clip(CircleShape)
                .background(if (checked) accent else Color.Transparent)
                .border(
                    width = if (checked) 0.dp else 1.4.dp,
                    color = if (checked) Color.Transparent else scheme.outline,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已选中",
                    modifier = Modifier.size(14.dp),
                    tint = Color.White,
                )
            }
        }
    }
}

/**
 * 搜索框：高 38，左放大镜 + 输入 + 有值时右清空。
 *
 * 列表为空也要能用：它真的在过滤，不是装饰。
 * 用 BasicTextField 而不是 TextField：Material 的 TextField 自带 56dp 高度和一条
 * 取不掉的下划线，塞进 38dp 的胶囊里要覆盖一堆内部实现，不如自己拼一行。
 *
 * 2.8 起提示语改成「搜索标题和内容」：只写"搜索会话"会让人以为只能匹配标题，
 * 而他明明记得"上周聊过 proguard 的那个"，却不知道正文也能搜。
 */
@Composable
fun QyraSessionSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val muted = if (qyraSurfaceIsLight()) scheme.onSurfaceVariant else QyraTokens.OnDarkMuted
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(QyraTokens.SearchH)
            .pillPanel(RoundedCornerShape(QyraTokens.RadiusSm))
            .padding(horizontal = QyraTokens.GapMd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = muted,
        )
        Spacer(Modifier.width(6.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            textStyle = TextStyle(fontSize = 13.sp, color = scheme.onSurface),
            singleLine = true,
            // 光标色跟主色走：默认光标是系统蓝，和这套紫青渐变不是一伙的。
            cursorBrush = SolidColor(QyraTokens.Seed),
            decorationBox = { inner ->
                if (query.isEmpty()) {
                    Text(
                        text = "搜索标题和内容",
                        fontSize = 13.sp,
                        // 占位符走三级色：和真正输入进去的正文（一级色）拉开，
                        // 一眼能分清"这里还空着"。
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                inner()
            },
        )
        // 有值才出现清空键：空的时候留一个点了没反应的 X 是最常见的假控件。
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .clickable(onClickLabel = "清空搜索") { onQueryChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "清空搜索",
                    modifier = Modifier.size(14.dp),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
    }
}
