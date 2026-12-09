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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.cyixlq.cymusic.ui.appViewModel
import top.cyixlq.cymusic.ui.batch.openBatchSongs
import top.cyixlq.cymusic.ui.songfilter.openSongFilter
import top.cyixlq.cymusic.navgation.isDetailPane
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.CollapsingCoverHeader
import top.cyixlq.cymusic.ui.widget.FloatingToolbarPlayerScaffold
import top.cyixlq.cymusic.ui.widget.SongListActions
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.widget.ToolbarCircleButton
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.widget.LocalStateMessage
import top.cyixlq.cymusic.ui.LocalToaster
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.baseline_more_vert_24
import top.cyixlq.cymusic.resources.cancel
import top.cyixlq.cymusic.resources.confirm
import top.cyixlq.cymusic.resources.delete_playlist
import top.cyixlq.cymusic.resources.delete_playlist_confirm
import top.cyixlq.cymusic.resources.home_load_failed
import top.cyixlq.cymusic.resources.home_no_songs
import top.cyixlq.cymusic.resources.more_options
import top.cyixlq.cymusic.resources.rename_playlist
import top.cyixlq.cymusic.resources.sync_playlist
import top.cyixlq.cymusic.resources.sync_playlist_confirm
import top.cyixlq.cymusic.resources.sync_playlist_done
import top.cyixlq.cymusic.resources.sync_playlist_failed
import top.cyixlq.cymusic.resources.sync_playlist_up_to_date
import top.cyixlq.cymusic.resources.syncing_playlist
import top.cyixlq.cymusic.resources.tab_mine

/** 工具栏开始淡出的滚动距离（dp），与在线歌单详情保持一致（头部已改为方形封面，见那边的注释）。 */
private val TOOLBAR_FADE_START_DP = 120.dp

@Composable
fun MyPlaylistDetailScreen(
    playlistId: Long,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MyPlaylistDetailViewModel = appViewModel { deps ->
        MyPlaylistDetailViewModel(playlistId, deps.library, deps.playlistImporter)
    },
) {
    val toaster = LocalToaster.current
    val playbackUi = LocalPlaybackUi.current
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val name by viewModel.name.collectAsStateWithLifecycle()
    val cover by viewModel.cover.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showActions by remember { mutableStateOf(false) }
    var showSync by remember { mutableStateOf(false) }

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
                title = name.orEmpty().ifBlank { stringResource(Res.string.tab_mine) },
                collapsedFraction = fraction,
                titleOnCollapseOnly = true,
                onBack = onBack,
                // 双窗格下左侧列表常驻，返回箭头多余。
                showBackButton = !isDetailPane(),
                actions = {
                    Box {
                        ToolbarCircleButton(onClick = { showActions = true }) {
                            Icon(
                                painter = painterResource(Res.drawable.baseline_more_vert_24),
                                contentDescription = stringResource(Res.string.more_options),
                            )
                        }
                        DropdownMenu(
                            expanded = showActions,
                            onDismissRequest = { showActions = false },
                        ) {
                            // 导入歌单多一个「同步歌单」：只补在线有、本地没有的歌。
                            if (viewModel.isImported) {
                                DropdownMenuItem(
                                    text = { Text(text = stringResource(Res.string.sync_playlist)) },
                                    onClick = {
                                        showActions = false
                                        showSync = true
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(text = stringResource(Res.string.rename_playlist)) },
                                onClick = {
                                    showActions = false
                                    showRename = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(text = stringResource(Res.string.delete_playlist)) },
                                onClick = {
                                    showActions = false
                                    showDelete = true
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
                text = stringResource(Res.string.home_load_failed),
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
                        title = name.orEmpty().ifBlank { stringResource(Res.string.tab_mine) },
                        collapsedFraction = collapsedFraction,
                        songCount = songs.orEmpty().size,
                    )
                }
                if (songs.isNullOrEmpty()) {
                    item(key = "empty") {
                        LocalStateMessage(
                            text = stringResource(Res.string.home_no_songs),
                            modifier = Modifier.fillMaxWidth().height(200.dp),
                        )
                    }
                } else {
                    val all = songs.orEmpty()
                    item(key = "actions") {
                        // 本地列表已全量在内存里，点搜索图标进入独立筛选页。
                        SongListActions(
                            onPlayAll = { playbackUi.playSongs(all) },
                            enabled = all.isNotEmpty(),
                            onSearch = { openSongFilter(all, name) },
                            // 自建歌单详情在第三栏：多选页入栈，返回落回这个歌单
                            // （批量换源做完也要能退回来，不能把歌单弹掉）。
                            onBatch = {
                                openBatchSongs(
                                    all,
                                    removeFromPlaylistId = playlistId,
                                    asChild = true,
                                )
                            },
                        )
                    }
                    itemsIndexed(
                        all,
                        key = { _, it -> "${it.platform.id}:${it.id}" },
                        contentType = { _, _ -> "song" },
                    ) { index, song ->
                        SongListItem(
                            song = song,
                            onClick = { playbackUi.playSong(song) },
                            onRemoveFromPlaylist = { viewModel.remove(song) },
                            index = index + 1,
                            playlistId = playlistId,
                        )
                    }
                }
            }
        }
    }

    if (showSync) {
        AlertDialog(
            onDismissRequest = { if (!syncing) showSync = false },
            title = { Text(text = stringResource(Res.string.sync_playlist)) },
            text = { Text(text = stringResource(Res.string.sync_playlist_confirm)) },
            confirmButton = {
                TextButton(
                    enabled = !syncing,
                    onClick = {
                        viewModel.sync { added ->
                            showSync = false
                            when {
                                added < 0 -> toaster.showRes(Res.string.sync_playlist_failed)
                                added == 0 -> toaster.showRes(Res.string.sync_playlist_up_to_date)
                                else -> toaster.showRes(Res.string.sync_playlist_done, added)
                            }
                        }
                    },
                ) {
                    Text(
                        text = stringResource(
                            if (syncing) Res.string.syncing_playlist else Res.string.confirm,
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showSync = false }, enabled = !syncing) {
                    Text(text = stringResource(Res.string.cancel))
                }
            },
        )
    }

    if (showRename) {
        PlaylistNameDialog(
            title = stringResource(Res.string.rename_playlist),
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
            title = { Text(text = stringResource(Res.string.delete_playlist)) },
            text = {
                Text(
                    text = stringResource(
                        Res.string.delete_playlist_confirm,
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
                    Text(text = stringResource(Res.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) {
                    Text(text = stringResource(Res.string.cancel))
                }
            },
        )
    }
}
