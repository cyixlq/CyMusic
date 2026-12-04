package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.no_result
import top.cyixlq.cymusic.resources.search_error
import top.cyixlq.cymusic.ui.widget.SongListActions
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.LocalPlaybackUi

/**
 * 单曲搜索结果。
 *
 * 列表头部是「播放全部 + 多选」一行（与参考 UI 一致），歌曲项左侧显示序号，
 * 右侧只保留三点菜单。滚动到接近底部时回调 [onLoadMore] 继续拉取下一页。
 */
@Composable
fun SearchSongResults(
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
    val playbackUi = LocalPlaybackUi.current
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
                            text = stringResource(
                                if (hasError) Res.string.search_error else Res.string.no_result,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                item(key = "actions") {
                    SearchResultActions(
                        onPlayAll = { playbackUi.playSongs(songs) },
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
                        onClick = { playbackUi.playSong(song) },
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

/** 「播放全部」与「多选」一行，对应参考 UI 的列表头部。 */
@Composable
private fun SearchResultActions(
    onPlayAll: () -> Unit,
    onOpenBatch: (() -> Unit)?,
) {
    SongListActions(
        onPlayAll = onPlayAll,
        onBatch = onOpenBatch,
        modifier = Modifier.padding(bottom = 4.dp),
    )
}
