package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import top.cyixlq.cymusic.model.bean.SearchSuggestion
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.search

/**
 * 搜索联想列表（对标项目：输入时在搜索框下方弹出候选词）。
 *
 * 每行一个候选：左侧放大镜图标 + 关键词；[SearchSuggestion.hint] 不为空时在右侧
 * 用次要色显示（如歌手名、专辑），点击整行即用该候选去搜索。
 */
@Composable
fun SearchSuggestionPanel(
    suggestions: List<SearchSuggestion>,
    onSelect: (SearchSuggestion) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (suggestions.isEmpty()) return

    LazyColumn(modifier = modifier.fillMaxWidth()) {
        itemsIndexed(
            items = suggestions,
            key = { _, item -> item.keyword },
            contentType = { _, _ -> "suggestion" },
        ) { _, suggestion ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSelect(suggestion) }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.search),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(12.dp))
                Text(
                    text = suggestion.keyword,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                suggestion.hint?.takeIf { it.isNotBlank() }?.let { hint ->
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 搜索联想（含「先搜原词」入口）。
 *
 * 首位固定为「搜索“xxx”」：用户输入完整歌名时可以直接搜，不必等联想结果点选。
 */
@Composable
fun SearchSuggestionSheet(
    query: String,
    suggestions: List<SearchSuggestion>,
    onSearchRaw: () -> Unit,
    onSelect: (SearchSuggestion) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SearchRawQueryRow(query = query, onClick = onSearchRaw)
        SearchSuggestionPanel(suggestions = suggestions, onSelect = onSelect)
    }
}

@Composable
private fun SearchRawQueryRow(query: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(Res.drawable.search),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.size(12.dp))
        Text(
            text = query,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
