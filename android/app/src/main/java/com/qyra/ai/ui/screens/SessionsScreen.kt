package com.qyra.ai.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qyra.ai.ui.QyraMode
import com.qyra.ai.ui.statusDot
import com.qyra.ai.ui.QyraSessionItem
import com.qyra.ai.ui.components.QyraDeleteSessionDialog
import com.qyra.ai.ui.components.QyraSessionRow
import com.qyra.ai.ui.components.QyraStatusPill
import com.qyra.ai.ui.formatSessionWhen
import com.qyra.ai.ui.sessionCardHairline
import com.qyra.ai.ui.theme.QyraTokens

/**
 * 会话页。
 *
 * 数据全部来自 Dart 的 `sessions` 推送（宿主不存消息），所以这一页只做三件事：
 * 把总数说清楚、给一个新建入口、把列表按原顺序画出来。**不排序、不过滤** ——
 * Dart 已经按 updatedAt 倒序排好，宿主再排一次只会两套规则打架。
 *
 * 行组件与抽屉共用 [QyraSessionRow]：同一份数据在"窄、宽"两处出现，长得不一样
 * 会让人以为是两份数据。
 */
@Composable
fun SessionsScreen(
    mode: QyraMode,
    sessions: List<QyraSessionItem>,
    activeId: String,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onDelete: (String) -> Unit,
) {
    // 待删项放在页面这一层而不是行里：LazyColumn 会回收行，状态跟着行走的话，
    // 弹窗还没确认、行已经滑出屏幕，弹窗就会凭空消失。
    var pendingDelete by remember { mutableStateOf<QyraSessionItem?>(null) }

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
                text = "共 ${sessions.size} 条 · 消息只存在本机",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            QyraStatusPill(mode.status, mode.statusDot())
        }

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
            border = androidx.compose.foundation.BorderStroke(1.dp, sessionCardHairline()),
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
            if (sessions.isEmpty()) {
                item {
                    Text(
                        // 空态不写"暂无数据"：那读起来像加载中，用户会一直等。写清楚
                        // "怎么才会有"，而且给的动作是他本来就要做的（去说一句话）。
                        text = "还没有会话 · 在对话页说一句话就会留下一条",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = QyraTokens.GapSm),
                    )
                }
            } else {
                items(sessions, key = { it.id }) { session ->
                    QyraSessionRow(
                        title = session.title,
                        subtitle = "${formatSessionWhen(session.updatedAt)} · ${session.count} 条",
                        selected = session.id == activeId,
                        mode = session.mode,
                        onOpen = { onOpen(session.id) },
                        onDelete = { pendingDelete = session },
                    )
                }
            }
        }
    }

    val toDelete = pendingDelete
    if (toDelete != null) {
        QyraDeleteSessionDialog(
            title = toDelete.title,
            onConfirm = {
                pendingDelete = null
                onDelete(toDelete.id)
            },
            onDismiss = { pendingDelete = null },
        )
    }
}
