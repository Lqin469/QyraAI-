package com.qyra.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.QyraSessionGroup
import com.qyra.ai.ui.components.QyraMultiSelectBar
import com.qyra.ai.ui.components.QyraSessionSearchField
import com.qyra.ai.ui.components.QyraSessionSlots
import com.qyra.ai.ui.components.QyraStatusPill
import com.qyra.ai.ui.components.qyraSessionGroups
import com.qyra.ai.ui.sessionCardHairline
import com.qyra.ai.ui.statusDot
import com.qyra.ai.ui.theme.QyraTokens

/**
 * 会话页。
 *
 * 数据全部来自 Dart 的 `sessions` 推送（宿主不存消息），所以这一页只做四件事：
 * 把总数说清楚、给一个新建入口、把列表按 Dart 的顺序**分组**画出来、
 * 提供一个能搜正文的搜索框。
 *
 * 2.8 与抽屉对齐：分组、搜索、长按动作面板、多选批量删除 —— 两处是同一张表的两扇窗，
 * 一处能重命名另一处不能，用户会以为"这一页是只读的"。所以列表本身
 * （分组标题 + 行）来自同一个 [qyraSessionGroups]，[QyraSessionSlots] 由 QyraRoot 提供。
 *
 * 仍然**不排序**：Dart 已经按 updatedAt 倒序排好，宿主再排一次只会两套规则打架。
 * 分组只是把这张已排好的表切成段（[com.qyra.ai.ui.groupSessions]）。
 */
@Composable
fun SessionsScreen(
    mode: QyraMode,
    groups: List<QyraSessionGroup>,
    /** 未过滤的总条数：搜索时用它说"筛出几条 / 共几条"。 */
    total: Int,
    activeId: String,
    slots: QyraSessionSlots,
    onNew: () -> Unit,
    onSelectAll: () -> Unit,
    onCancelMultiSelect: () -> Unit,
    onDeleteChecked: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QyraTokens.GapLg, vertical = QyraTokens.GapSm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                // 这句话承担两件事：告诉用户"一共几条"，以及"关掉应用就没了"这个前提 ——
                // 很多人默认聊天记录在云上，直到卸载才发现不在。
                text = if (slots.query.isBlank()) {
                    "共 $total 条 · 消息只存在本机"
                } else {
                    "筛出 ${groups.sumOf { it.items.size }} 条 · 共 $total 条"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            QyraStatusPill(mode.status, mode.statusDot())
        }

        QyraSessionSearchField(
            query = slots.query,
            onQueryChange = slots.onQueryChange,
            modifier = Modifier.padding(horizontal = QyraTokens.GapLg),
        )
        Spacer(Modifier.height(QyraTokens.GapSm))

        // 新建会话：本页的主操作。实底卡 + 发丝线，和下面的会话卡同一套材质，
        // 只是多一颗模式色 + 号 —— 不靠填色抢注意力，靠位置（永远在列表上方）。
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QyraTokens.GapLg)
                .clickable(role = Role.Button, onClickLabel = "新建会话", onClick = onNew),
            shape = RoundedCornerShape(QyraTokens.RadiusMd),
            // 深色下 surface == SurfaceCard(#141A26)，浅色下是白：一个值覆盖两档，
            // 写死亮色会让浅色主题里出现一块深卡片。
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, sessionCardHairline()),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = QyraTokens.GapMd, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    // 模式色：和顶栏 ⊕、抽屉 Tab 的选中色同源，不做第五种颜色。
                    tint = mode.colors.last(),
                )
                Spacer(Modifier.width(QyraTokens.GapSm))
                Text(
                    text = "新建会话",
                    fontSize = 13.5.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Spacer(Modifier.height(QyraTokens.GapMd))

        // 多选条浮在列表上方（weight 区之外）：它出现时列表高度会变一次，
        // 但那一次变化刚好和"进入多选态"同时发生，用户不会觉得是列表自己跳了。
        if (slots.multiSelect) {
            QyraMultiSelectBar(
                count = slots.checked.size,
                onSelectAll = onSelectAll,
                onCancel = onCancelMultiSelect,
                onDelete = onDeleteChecked,
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics { selectableGroup() },
                contentPadding = PaddingValues(
                    start = QyraTokens.GapLg,
                    end = QyraTokens.GapLg,
                    bottom = QyraTokens.GapXxl,
                ),
                verticalArrangement = Arrangement.spacedBy(QyraTokens.GapSm),
            ) {
                if (groups.isEmpty()) {
                    item {
                        Text(
                            // 空态分两种：真没有会话 / 搜不到。两种都说"暂无数据"的话，
                            // 搜不到的人会以为会话被删了。
                            text = if (slots.query.isBlank()) {
                                "还没有会话 · 在对话页说一句话就会留下一条"
                            } else {
                                "没有匹配「${slots.query.trim()}」的会话 · 换个词试试"
                            },
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = QyraTokens.GapSm),
                        )
                    }
                } else {
                    qyraSessionGroups(
                        groups = groups,
                        activeId = activeId,
                        slots = slots,
                    )
                }
            }
        }
    }
}
