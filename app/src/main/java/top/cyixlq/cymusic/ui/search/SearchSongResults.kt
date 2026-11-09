package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.widget.PlayAllAction
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.utils.PlaybackRepository

/**
 * 单曲搜索结果。
 *
 * 列表头部是「播放全部 + 批量操作」一行（与参考 UI 一致），歌曲项左侧显示序号，
 * 右侧只保留三点菜单。滚动到接近底部时回调 [onLoadMore] 继续拉取下一页。
 */
@Composable
internal fun SearchSongResults(
    modifier: Modifier = Modifier,
    isRefreshing: Boolean,
    songs: List<Song>,
    hasError: Boolean,
    onRefresh: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    onOpenBatch: (() -> Unit)? = null,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    onLoadMore: () -> Unit = {},
) {
    val listState = rememberLazyListState()

    // 距底部还剩 4 项时开始预加载，避免滚到底才转圈。
    val shouldLoadMore by remember(hasMore) {
        derivedStateOf {
            if (!hasMore || loadingMore) return@derivedStateOf false
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= listState.layoutInfo.totalItemsCount - 4
        }
    }
    LaunchedEffect(shouldLoadMore, songs.size, hasMore) {
        if (shouldLoadMore) onLoadMore()
    }

    PullToRefreshBox(
        modifier = modifier,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
        ) {
            if (songs.isEmpty()) {
                item(key = "empty_state") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(if (hasError) R.string.search_error else R.string.no_result),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                item(key = "actions") {
                    SearchResultActions(
                        onPlayAll = { PlaybackRepository.playSongs(songs) },
                        onOpenBatch = onOpenBatch,
                    )
                }

                itemsIndexed(
                    songs,
                    key = { _, song -> "${song.platform.id}:${song.id}" },
                    contentType = { _, _ -> "song" },
                ) { index, song ->
                    SongListItem(
                        song = song,
                        onClick = { PlaybackRepository.playSong(song) },
                        index = index + 1,
                    )
                }

                if (loadingMore) {
                    item(key = "load_more") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
        }
    }
}

/** 「播放全部」与「批量操作」一行，对应参考 UI 的列表头部。 */
@Composable
private fun SearchResultActions(
    onPlayAll: () -> Unit,
    onOpenBatch: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayAllAction(onClick = onPlayAll)
        Spacer(modifier = Modifier.weight(1f))
        if (onOpenBatch != null) {
            Row(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onOpenBatch),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.outline_checklist_24),
                    contentDescription = stringResource(R.string.batch_mode),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(R.string.batch_mode),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
