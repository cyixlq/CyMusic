package top.cyixlq.cymusic.ui.boards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.ui.batch.openBatchSongs
import top.cyixlq.cymusic.ui.mylist.LocalStateMessage
import top.cyixlq.cymusic.ui.playlists.PlaybackActions
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.CollapsingCoverHeader
import top.cyixlq.cymusic.ui.widget.FloatingToolbarPlayerScaffold
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.widget.ToolbarCircleButton
import top.cyixlq.cymusic.utils.PlaybackRepository

/** 工具栏开始淡出的滚动距离（dp），与歌单详情保持一致。 */
private val TOOLBAR_FADE_START_DP = 220.dp

/**
 * 榜单详情（Q22 已解除暂缓）。
 *
 * 结构照搬歌单详情的折叠标题栏：榜单信息作为列表首项随滚动收起，
 * 工具栏按滚动距离淡入，底部保留迷你播放器。
 */
@Composable
fun BoardDetailScreen(
    platform: String,
    boardId: String,
    boardName: String,
    boardCover: String?,
    boardUpdateNote: String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BoardDetailViewModel = viewModel {
        BoardDetailViewModel(
            Platform.entries.firstOrNull { it.id == platform } ?: Platform.KW,
            boardId,
        )
    },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    val shouldLoadMore by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 4
        }
    }
    LaunchedEffect(shouldLoadMore, state.nextPage, state.loading) {
        if (shouldLoadMore && state.nextPage != null && !state.loading) viewModel.loadMore()
    }

    val density = LocalDensity.current
    val fadeStartPx = with(density) { TOOLBAR_FADE_START_DP.toPx() }
    val collapsedFraction by remember {
        derivedStateOf {
            val index = listState.firstVisibleItemIndex
            val offset = if (index > 0) fadeStartPx * 2f else listState.firstVisibleItemScrollOffset.toFloat()
            (offset / fadeStartPx).coerceIn(0f, 1f)
        }
    }

    FloatingToolbarPlayerScaffold(
        modifier = modifier,
        collapsedFraction = collapsedFraction,
        toolbar = { fraction ->
            AppToolBar(
                title = boardName,
                subtitle = boardUpdateNote,
                collapsedFraction = fraction,
                titleOnCollapseOnly = true,
                onBack = onBack,
                actions = {
                    if (state.songs.isNotEmpty()) {
                        ToolbarCircleButton(onClick = { openBatchSongs(state.songs) }) {
                            Icon(
                                painter = painterResource(R.drawable.outline_checklist_24),
                                contentDescription = stringResource(R.string.batch_mode),
                            )
                        }
                    }
                },
            )
        },
    ) { contentPadding ->
        when {
            state.loading && state.songs.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            state.error != null && state.songs.isEmpty() -> LocalStateMessage(
                text = stringResource(R.string.home_load_failed),
            )

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
            ) {
                item(key = "header") {
                    CollapsingCoverHeader(
                        cover = boardCover,
                        title = boardName,
                        collapsedFraction = collapsedFraction,
                        subtitle = boardUpdateNote,
                        songCount = state.songs.size,
                    )
                }

                if (state.songs.isEmpty()) {
                    item(key = "empty") {
                        LocalStateMessage(
                            text = stringResource(R.string.home_no_songs),
                            modifier = Modifier.fillMaxWidth().height(200.dp),
                        )
                    }
                } else {
                    item(key = "actions") {
                        PlaybackActions(
                            enabled = state.songs.isNotEmpty(),
                            onPlayAll = { PlaybackRepository.playSongs(state.songs) },
                            onAddToQueue = { PlaybackRepository.addSongs(state.songs) },
                        )
                    }
                    itemsIndexed(state.songs, key = { _, it -> "${it.platform.id}:${it.id}" }) { index, song ->
                        SongListItem(
                            song = song,
                            onClick = { PlaybackRepository.playSong(song) },
                            index = index + 1,
                        )
                    }
                    if (state.loadingMore) {
                        item(key = "loading_more") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                contentAlignment = Alignment.Center,
                            ) { CircularProgressIndicator() }
                        }
                    }
                }
            }
        }
    }
}
