package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.search_hot

/** 折叠状态下最多展示几条热搜。 */
private const val VISIBLE_HOT_WORD_COUNT = 10

/**
 * 热门搜索面板（搜索页历史记录下方）。
 *
 * 与搜索历史分开：热搜词来自固定的热词接口、与当前音源平台无关，
 * 因此没有删除/编辑能力，只提供点击搜索。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HotSearchPanel(
    hotWords: List<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (hotWords.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Text(
            text = stringResource(Res.string.search_hot),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 20.dp, bottom = 12.dp),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            hotWords.take(VISIBLE_HOT_WORD_COUNT).forEachIndexed { index, word ->
                HotWordChip(
                    // 前几个用主色突出，与常见音乐应用的热搜样式一致。
                    highlighted = index < HIGHLIGHTED_HOT_WORD_COUNT,
                    word = word,
                    onClick = { onSelect(word) },
                )
            }
        }
    }
}

/** 前几条热搜用主色显示。 */
private const val HIGHLIGHTED_HOT_WORD_COUNT = 3

@Composable
private fun HotWordChip(word: String, highlighted: Boolean, onClick: () -> Unit) {
    Text(
        text = word,
        style = MaterialTheme.typography.bodyMedium,
        color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}
