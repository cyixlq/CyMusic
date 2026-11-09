package top.cyixlq.cymusic.ui.playlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.ui.batch.openBatchSongs
import top.cyixlq.cymusic.ui.mylist.LocalStateMessage
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.CollapsingCoverHeader
import top.cyixlq.cymusic.ui.widget.FloatingToolbarPlayerScaffold
import top.cyixlq.cymusic.ui.widget.PlayAllAction
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.widget.ToolbarCircleButton
import top.cyixlq.cymusic.utils.PlaybackRepository

/** 工具栏开始淡出的滚动距离（dp）。超过后能保证 ToolBar 不遮挡列表内容。 */
private val TOOLBAR_FADE_START_DP = 220.dp

@Composable
fun PlaylistDetailScreen(
    platform: String,
    playlistId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlaylistDetailViewModel = viewModel {
        PlaylistDetailViewModel(
            Platform.entries.firstOrNull { it.id == platform } ?: Platform.KW,
            playlistId,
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

    // 折叠标题栏：滚动超过阈值后工具栏淡出，避免压住列表内容。
    val density = LocalDensity.current
    val fadeStartPx = with(density) { TOOLBAR_FADE_START_DP.toPx() }
    val scrollOffset = remember {
        derivedStateOf {
            val item = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset
            if (item > 0) fadeStartPx * 2f else offset.toFloat()
        }
    }
    val collapsedFraction by remember {
        derivedStateOf { (scrollOffset.value / fadeStartPx).coerceIn(0f, 1f) }
    }

    FloatingToolbarPlayerScaffold(
        modifier = modifier,
        collapsedFraction = collapsedFraction,
        toolbar = { fraction ->
            AppToolBar(
                title = state.summary?.name ?: stringResource(R.string.tab_playlists),
                subtitle = state.summary?.author,
                collapsedFraction = fraction,
                // 折叠标题栏：展开时由封面大图承担标题，收起后才显示工具栏标题。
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

            state.error != null && state.songs.isEmpty() ->
                LocalStateMessage(text = stringResource(R.string.home_load_failed))

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
            ) {
                state.summary?.let { summary ->
                    item(key = "header") {
                        PlaylistHeader(
                            summary = summary,
                            songCount = state.songs.size,
                            collapsedFraction = collapsedFraction,
                        )
                    }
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

/**
 * 歌单头部：大封面 + 名称 + 作者 + 歌曲数。
 *
 * 作为列表首项，随列表上滑**自然滚出屏幕**（Material 3 折叠标题栏的标准做法），
 * 不再与列表层叠，因此不会被遮挡。
 */
@Composable
private fun PlaylistHeader(summary: PlaylistSummary, songCount: Int, collapsedFraction: Float) {
    CollapsingCoverHeader(
        cover = summary.cover,
        title = summary.name,
        collapsedFraction = collapsedFraction,
        subtitle = summary.author,
        songCount = songCount,
        description = summary.description,
    )
}

/** 播放全部 / 加入队列两个主操作。 */
@Composable
internal fun PlaybackActions(
    enabled: Boolean,
    onPlayAll: () -> Unit,
    onAddToQueue: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayAllAction(onClick = onPlayAll, enabled = enabled)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = stringResource(R.string.add_to_queue),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = enabled, onClick = onAddToQueue)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/** 状态栏高度，用于列表顶部留白。 */
@Composable
internal fun statusBarsTopPadding(): androidx.compose.ui.unit.Dp {
    val density = LocalDensity.current
    return with(density) {
        androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(this).toDp()
    }
}
