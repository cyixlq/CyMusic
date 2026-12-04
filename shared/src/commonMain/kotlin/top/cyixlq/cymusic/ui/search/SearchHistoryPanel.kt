package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.rotate
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.baseline_delete_24
import top.cyixlq.cymusic.resources.baseline_expand_more_24
import top.cyixlq.cymusic.resources.clear
import top.cyixlq.cymusic.resources.search_history
import top.cyixlq.cymusic.resources.search_history_clear_all
import top.cyixlq.cymusic.resources.search_history_collapse
import top.cyixlq.cymusic.resources.search_history_delete
import top.cyixlq.cymusic.resources.search_history_delete_one
import top.cyixlq.cymusic.resources.search_history_done
import top.cyixlq.cymusic.resources.search_history_expand

/** 折叠状态下最多显示几条历史词。 */
private const val COLLAPSED_HISTORY_COUNT = 4

/**
 * 搜索历史面板（参考竞品搜索页）。
 *
 * 两种形态：
 * - 浏览态：标题「搜索历史」+ 右侧垃圾桶图标；词条为可点击的圆角标签，超出 [COLLAPSED_HISTORY_COUNT]
 *   时显示展开按钮。
 * - 编辑态（点垃圾桶进入）：每个词条右上角带叉号，右侧垃圾桶换成「全部删除 / 完成」文字按钮。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchHistoryPanel(
    history: List<String>,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }

    if (history.isEmpty()) return

    // 编辑态必须展示全部词条，否则用户看不到所有可删除项。
    val showAll = editing || expanded
    val visible = if (showAll) history else history.take(COLLAPSED_HISTORY_COUNT)
    val canExpand = history.size > COLLAPSED_HISTORY_COUNT

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.search_history),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            if (editing) {
                TextButton(
                    onClick = {
                        onClearAll()
                        editing = false
                    },
                ) {
                    Text(
                        text = stringResource(Res.string.search_history_clear_all),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(onClick = { editing = false }) {
                    Text(
                        text = stringResource(Res.string.search_history_done),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                IconButton(onClick = { editing = true }) {
                    Icon(
                        painter = painterResource(Res.drawable.baseline_delete_24),
                        contentDescription = stringResource(Res.string.search_history_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            visible.forEach { word ->
                HistoryChip(
                    word = word,
                    editable = editing,
                    onClick = { if (!editing) onSelect(word) },
                    onRemove = { onRemove(word) },
                )
            }
            if (!editing && canExpand) {
                HistoryExpandButton(
                    expanded = expanded,
                    onClick = { expanded = !expanded },
                )
            }
        }
    }
}

@Composable
private fun HistoryChip(
    word: String,
    editable: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (editable) Modifier else Modifier.clickable(onClick = onClick))
            .padding(start = 12.dp, end = if (editable) 4.dp else 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = word,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (editable) {
            Icon(
                painter = painterResource(Res.drawable.clear),
                contentDescription = stringResource(Res.string.search_history_delete_one, word),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .size(17.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onRemove),
            )
        }
    }
}

/** 圆形展开按钮：箭头随展开状态翻转 180°。 */
@Composable
private fun HistoryExpandButton(expanded: Boolean, onClick: () -> Unit) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "historyExpandRotation",
    )
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(Res.drawable.baseline_expand_more_24),
            contentDescription = stringResource(
                if (expanded) Res.string.search_history_collapse else Res.string.search_history_expand,
            ),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(20.dp)
                .rotate(rotation),
        )
    }
}
