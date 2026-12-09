package top.cyixlq.cymusic.ui.playlists

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.ui.appViewModel
import top.cyixlq.cymusic.ui.batch.openBatchSongs
import top.cyixlq.cymusic.ui.widget.LocalStateMessage
import top.cyixlq.cymusic.navgation.isDetailPane
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.CollapsingCoverHeader
import top.cyixlq.cymusic.ui.widget.FloatingToolbarPlayerScaffold
import top.cyixlq.cymusic.ui.widget.SongListActions
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.home_load_failed
import top.cyixlq.cymusic.resources.home_no_songs
import top.cyixlq.cymusic.resources.tab_playlists

/**
 * 工具栏开始淡出的滚动距离（dp）。
 *
 * 头部改成「方形封面 + 右侧信息」后展开高度只有约 140dp（原通栏封面是屏宽的 78%），
 * 这里必须跟着调小：仍用 220dp 会让头部完全滚出屏幕后才开始出标题，
 * 中间有一段「既没有头部标题、也没有工具栏标题」的空窗。
 * 实测 120dp 时工具栏在头部收缩过半后出现，与头部淡出节奏衔接。
 */
private val TOOLBAR_FADE_START_DP = 120.dp

@Composable
fun PlaylistDetailScreen(
    platform: String,
    playlistId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlaylistDetailViewModel = appViewModel { deps ->
        PlaylistDetailViewModel(
            deps.platform,
            Platform.entries.firstOrNull { it.id == platform } ?: Platform.KW,
            playlistId,
        )
    },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playbackUi = LocalPlaybackUi.current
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
                title = state.summary?.name ?: stringResource(Res.string.tab_playlists),
                subtitle = state.summary?.author,
                collapsedFraction = fraction,
                // 折叠标题栏：展开时由封面大图承担标题，收起后才显示工具栏标题。
                titleOnCollapseOnly = true,
                onBack = onBack,
                // 双窗格下左侧列表常驻，返回箭头多余。
                showBackButton = !isDetailPane(),
                // 「多选」移到列表头部那一行（与参考 UI 一致），工具栏不再放重复入口。
            )
        },
    ) { contentPadding ->
        when {
            state.loading && state.songs.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            state.error != null && state.songs.isEmpty() ->
                LocalStateMessage(text = stringResource(Res.string.home_load_failed))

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
                            text = stringResource(Res.string.home_no_songs),
                            modifier = Modifier.fillMaxWidth().height(200.dp),
                        )
                    }
                } else {
                    item(key = "actions") {
                        // 在线歌单是分页取回的，只搜已加载的部分会漏歌，因此不给搜索入口；
                        // 「加入播放队列」由「多选」页承担。
                        SongListActions(
                            onPlayAll = { playbackUi.playSongs(state.songs) },
                            enabled = state.songs.isNotEmpty(),
                            // 歌单详情在第三栏：多选页入栈，返回落回这个歌单。
                            onBatch = { openBatchSongs(state.songs, asChild = true) },
                        )
                    }
                    itemsIndexed(
                        state.songs,
                        key = { _, it -> "${it.platform.id}:${it.id}" },
                        contentType = { _, _ -> "song" },
                    ) { index, song ->
                        SongListItem(
                            song = song,
                            onClick = { playbackUi.playSong(song) },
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

/** 状态栏高度，用于列表顶部留白。 */
@Composable
internal fun statusBarsTopPadding(): androidx.compose.ui.unit.Dp {
    val density = LocalDensity.current
    return with(density) {
        androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(this).toDp()
    }
}
