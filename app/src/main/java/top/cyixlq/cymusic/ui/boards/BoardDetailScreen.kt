package top.cyixlq.cymusic.ui.boards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.ui.mylist.LocalStateMessage
import top.cyixlq.cymusic.ui.mylist.PlaylistPickerSheet
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.BatchActionBar
import top.cyixlq.cymusic.ui.widget.BatchSelectionState
import top.cyixlq.cymusic.ui.widget.CollapsingCoverHeader
import top.cyixlq.cymusic.ui.widget.FloatingToolbarPlayerScaffold
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.widget.ToolbarCircleButton
import top.cyixlq.cymusic.ui.widget.batchBarOrNull
import top.cyixlq.cymusic.ui.widget.enqueueBatchDownload
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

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
    val batch = remember { BatchSelectionState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showBatchPicker by remember { mutableStateOf(false) }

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
        batchBar = batchBarOrNull(batch.isActive) {
            BatchActionBar(
                count = batch.count,
                total = state.songs.size,
                onExit = { batch.exit() },
                onSelectAll = { batch.selectAll(state.songs) },
                onSelectNone = { batch.clear() },
                onDownload = {
                    val selected = batch.songs
                    batch.exit()
                    scope.launch {
                        enqueueBatchDownload(context, selected)
                        R.string.download_started.getString().toastShort()
                    }
                },
                secondaryLabel = stringResource(R.string.batch_add_to_playlist),
                secondaryIconRes = R.drawable.outline_playlist_add_24,
                onSecondary = { showBatchPicker = true },
            )
        },
        toolbar = { fraction ->
            AppToolBar(
                title = boardName,
                subtitle = boardUpdateNote,
                collapsedFraction = fraction,
                titleOnCollapseOnly = true,
                onBack = onBack,
                actions = {
                    if (!batch.isActive && state.songs.isNotEmpty()) {
                        ToolbarCircleButton(onClick = { batch.enter() }) {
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
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { PlaybackRepository.playSongs(state.songs) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_play_circle_fill),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = stringResource(R.string.play_all_songs),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = stringResource(R.string.add_to_queue),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { PlaybackRepository.addSongs(state.songs) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                    itemsIndexed(state.songs, key = { _, it -> "${it.platform.id}:${it.id}" }) { index, song ->
                        SongListItem(
                            song = song,
                            onClick = {
                                if (batch.isActive) batch.toggle(song) else PlaybackRepository.playSong(song)
                            },
                            selectionMode = batch.isActive,
                            selected = batch.isSelected(song),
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

    if (showBatchPicker) {
        PlaylistPickerSheet(
            songs = batch.songs,
            onDismiss = {
                showBatchPicker = false
                batch.exit()
            },
        )
    }
}

