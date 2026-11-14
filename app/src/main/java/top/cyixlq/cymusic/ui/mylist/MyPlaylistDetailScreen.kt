package top.cyixlq.cymusic.ui.mylist

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.ui.batch.openBatchSongs
import top.cyixlq.cymusic.ui.playlists.PlaybackActions
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.CollapsingCoverHeader
import top.cyixlq.cymusic.ui.widget.FloatingToolbarPlayerScaffold
import top.cyixlq.cymusic.ui.widget.SongFilterField
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.widget.ToolbarCircleButton
import top.cyixlq.cymusic.ui.widget.matchSong
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

/** 工具栏开始淡出的滚动距离（dp），与在线歌单详情保持一致。 */
private val TOOLBAR_FADE_START_DP = 220.dp

@Composable
fun MyPlaylistDetailScreen(
    playlistId: Long,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MyPlaylistDetailViewModel = viewModel { MyPlaylistDetailViewModel(playlistId) },
) {
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val name by viewModel.name.collectAsStateWithLifecycle()
    val cover by viewModel.cover.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showActions by remember { mutableStateOf(false) }
    var showSync by remember { mutableStateOf(false) }
    // 详情页内的筛选词：只在本地列表上过滤，不发网络请求。
    var filterQuery by remember { mutableStateOf("") }

    val listState = rememberLazyListState()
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
                title = name.orEmpty().ifBlank { stringResource(R.string.tab_mine) },
                collapsedFraction = fraction,
                titleOnCollapseOnly = true,
                onBack = onBack,
                actions = {
                    Box {
                        ToolbarCircleButton(onClick = { showActions = true }) {
                            Icon(
                                painter = painterResource(R.drawable.baseline_more_vert_24),
                                contentDescription = stringResource(R.string.more_options),
                            )
                        }
                        DropdownMenu(
                            expanded = showActions,
                            onDismissRequest = { showActions = false },
                        ) {
                            // 导入歌单多一个「同步歌单」：只补在线有、本地没有的歌。
                            if (viewModel.isImported) {
                                DropdownMenuItem(
                                    text = { Text(text = stringResource(R.string.sync_playlist)) },
                                    onClick = {
                                        showActions = false
                                        showSync = true
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.rename_playlist)) },
                                onClick = {
                                    showActions = false
                                    showRename = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.delete_playlist)) },
                                onClick = {
                                    showActions = false
                                    showDelete = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.batch_mode)) },
                                onClick = {
                                    showActions = false
                                    openBatchSongs(songs.orEmpty(), removeFromPlaylistId = playlistId)
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { contentPadding ->
        when {
            error != null -> LocalStateMessage(
                text = stringResource(R.string.home_load_failed),
            )
            songs == null -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
            ) {
                item(key = "header") {
                    CollapsingCoverHeader(
                        cover = cover,
                        title = name.orEmpty().ifBlank { stringResource(R.string.tab_mine) },
                        collapsedFraction = collapsedFraction,
                        songCount = songs.orEmpty().size,
                    )
                }
                if (songs.isNullOrEmpty()) {
                    item(key = "empty") {
                        LocalStateMessage(
                            text = stringResource(R.string.home_no_songs),
                            modifier = Modifier.fillMaxWidth().height(200.dp),
                        )
                    }
                } else {
                    val visible = songs.orEmpty().filter {
                        matchSong(filterQuery, it.name, it.artist, it.album)
                    }
                    item(key = "filter") {
                        SongFilterField(
                            query = filterQuery,
                            onQueryChange = { filterQuery = it },
                        )
                    }
                    if (visible.isEmpty()) {
                        item(key = "filter-empty") {
                            LocalStateMessage(
                                text = stringResource(R.string.song_filter_empty, filterQuery.trim()),
                                modifier = Modifier.fillMaxWidth().height(200.dp),
                            )
                        }
                    } else {
                        item(key = "actions") {
                            PlaybackActions(
                                enabled = true,
                                // 播放全部 / 加入队列跟随筛选结果：只筛出十首时播的就是这十首。
                                onPlayAll = { PlaybackRepository.playSongs(visible) },
                                onAddToQueue = { PlaybackRepository.addSongs(visible) },
                            )
                        }
                        itemsIndexed(visible, key = { _, it -> "${it.platform.id}:${it.id}" }) { index, song ->
                            SongListItem(
                                song = song,
                                onClick = { PlaybackRepository.playSong(song) },
                                onRemoveFromPlaylist = { viewModel.remove(song) },
                                index = index + 1,
                                playlistId = playlistId,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSync) {
        AlertDialog(
            onDismissRequest = { if (!syncing) showSync = false },
            title = { Text(text = stringResource(R.string.sync_playlist)) },
            text = { Text(text = stringResource(R.string.sync_playlist_confirm)) },
            confirmButton = {
                TextButton(
                    enabled = !syncing,
                    onClick = {
                        viewModel.sync { added ->
                            showSync = false
                            when {
                                added < 0 -> R.string.sync_playlist_failed.getString().toastShort()
                                added == 0 -> R.string.sync_playlist_up_to_date.getString().toastShort()
                                else -> R.string.sync_playlist_done.getString(added).toastShort()
                            }
                        }
                    },
                ) {
                    Text(text = stringResource(if (syncing) R.string.syncing_playlist else R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSync = false }, enabled = !syncing) {
                    Text(text = stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showRename) {
        PlaylistNameDialog(
            title = stringResource(R.string.rename_playlist),
            initialName = name.orEmpty(),
            onDismiss = { showRename = false },
            onConfirm = { newName ->
                viewModel.rename(newName)
                showRename = false
            },
        )
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(text = stringResource(R.string.delete_playlist)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.delete_playlist_confirm,
                        name.orEmpty(),
                        songs?.size ?: 0,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    viewModel.delete(onBack)
                }) {
                    Text(text = stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) {
                    Text(text = stringResource(R.string.cancel))
                }
            },
        )
    }
}
