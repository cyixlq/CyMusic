package top.cyixlq.cymusic.ui.batch

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.mylist.LocalStateMessage
import top.cyixlq.cymusic.ui.mylist.PlaylistPickerSheet
import top.cyixlq.cymusic.ui.widget.BatchSelectionState
import top.cyixlq.cymusic.ui.widget.PlatformTag
import top.cyixlq.cymusic.ui.widget.enqueueBatchDownload
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

private object BatchSongSnapshot {
    var songs: List<Song> = emptyList()

    /** 是否来自本地/下载页（决定底部条是否提供下载入口）。 */
    var localLibrary: Boolean = false

    /** 进入多选页的入口上下文：决定是否提供「批量换源」。 */
    var entry: BatchEntry = BatchEntry.Online
}

/**
 * 多选页的来源入口。
 *
 * 「批量换源」只对**自建歌单**有意义：那里才有可改写的本地记录。
 * 在线歌单是只读的服务端数据，本地没有可替换的对象。
 */
enum class BatchEntry {
    /** 在线歌单 / 榜单 / 搜索结果：只读。 */
    Online,

    /** 自建歌单：可换源、可移除。 */
    LocalPlaylist,

    /** 本地 / 下载页：文件已在设备上，没有其它音源可换。 */
    LocalLibrary,
}

/**
 * 打开多选页。
 *
 * [localLibrary] 表示这批歌来自「本地 / 下载」页：底部条只提供
 * 「添加到歌单」「加入播放队列」，不再出现下载（文件已在设备上）。
 * 显隐必须由入口决定而不是由勾选状态推导——未勾选时选中集合为空，
 * 用 `none { it.isLocalFile }` 判断会得到 true，导致按钮忽隐忽现。
 */
fun openBatchSongs(
    songs: List<Song>,
    removeFromPlaylistId: Long? = null,
    localLibrary: Boolean = false,
) {
    BatchSongSnapshot.songs = songs
    BatchSongSnapshot.localLibrary = localLibrary
    BatchSongSnapshot.entry = when {
        localLibrary -> BatchEntry.LocalLibrary
        removeFromPlaylistId != null -> BatchEntry.LocalPlaylist
        else -> BatchEntry.Online
    }
    LocalNavController.get()?.add(Route.BatchSongs(removeFromPlaylistId))
}

/** 多选页；[removeFromPlaylistId] 仅自建歌单传入，用于追加「从歌单移除」。 */
@Composable
fun BatchSongsScreen(
    removeFromPlaylistId: Long?,
    onBack: () -> Unit,
) {
    val songs = remember { BatchSongSnapshot.songs }
    val localLibrary = remember { BatchSongSnapshot.localLibrary }
    val entry = remember { BatchSongSnapshot.entry }
    val batch = remember { BatchSelectionState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showPicker by remember { mutableStateOf(false) }
    var switchState by remember { mutableStateOf<BatchSwitchUiState?>(null) }
    val allSelected = songs.isNotEmpty() && batch.count >= songs.size
    val removeFromPlaylist: (() -> Unit)? = removeFromPlaylistId?.let { playlistId ->
        {
            val selected = batch.songs
            scope.launch {
                runCatching { removeSongs(playlistId, selected) }
                    .onSuccess { onBack() }
                    .onFailure { R.string.batch_action_failed.getString().toastShort() }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        BatchTopBar(
            selectedCount = batch.count,
            allSelected = allSelected,
            toggleEnabled = songs.isNotEmpty(),
            onToggleAll = { if (allSelected) batch.clear() else batch.selectAll(songs) },
            onClose = onBack,
        )
        if (songs.isEmpty()) {
            LocalStateMessage(
                text = stringResource(R.string.home_no_songs),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(songs, key = { "${it.platform.id}:${it.id}" }) { song ->
                    BatchSongRow(
                        song = song,
                        selected = batch.isSelected(song),
                        onClick = { batch.toggle(song) },
                    )
                }
            }
        }
        BatchBottomBar(
            enabled = batch.count > 0,
            // 由入口决定，不随勾选变化：本地/下载页固定「添加到歌单 + 加入播放队列」，
            // 在线歌单才额外提供「下载」；批量换源只在自建歌单里出现。
            showAddToPlaylist = true,
            showDownload = !localLibrary,
            showSwitchSource = entry == BatchEntry.LocalPlaylist && removeFromPlaylistId != null,
            onAddToPlaylist = { showPicker = true },
            onDownload = {
                val selected = batch.songs
                scope.launch {
                    enqueueBatchDownload(context, selected)
                    R.string.download_started.getString().toastShort()
                    onBack()
                }
            },
            onAddToQueue = {
                PlaybackRepository.addSongs(batch.songs)
                R.string.added_to_play_list.getString().toastShort()
                onBack()
            },
            onSwitchSource = {
                val playlistId = removeFromPlaylistId
                if (playlistId == null) {
                    R.string.batch_switch_no_playlist.getString().toastShort()
                } else if (batch.count == 0) {
                    R.string.batch_switch_none_selected.getString().toastShort()
                } else {
                    val selected = batch.songs
                    switchState = BatchSwitchUiState(running = true, processed = 0, total = selected.size)
                    scope.launch {
                        runBatchSwitch(playlistId, selected) { progress ->
                            switchState = switchState?.copy(
                                processed = progress.first,
                                total = progress.second,
                            )
                        }.also { summary ->
                            switchState = BatchSwitchUiState(
                                running = false,
                                processed = summary.processed,
                                total = summary.total,
                                switched = summary.switched.size,
                                notFound = summary.notFound.size,
                                skipped = summary.skipped.size,
                                notFoundNames = summary.notFound.map { "${it.name} - ${it.artist}" },
                            )
                        }
                    }
                }
            },
            onRemoveFromPlaylist = removeFromPlaylist,
        )
    }

    if (showPicker) {
        PlaylistPickerSheet(
            songs = batch.songs,
            onDismiss = {
                showPicker = false
                onBack()
            },
        )
    }

    switchState?.let { state ->
        BatchSwitchDialog(
            running = state.running,
            processed = state.processed,
            total = state.total,
            switched = state.switched,
            notFound = state.notFound,
            skipped = state.skipped,
            notFoundNames = state.notFoundNames,
            onDismiss = { switchState = null },
        )
    }
}

/** 批量换源的界面状态。 */
private data class BatchSwitchUiState(
    val running: Boolean,
    val processed: Int,
    val total: Int,
    val switched: Int = 0,
    val notFound: Int = 0,
    val skipped: Int = 0,
    val notFoundNames: List<String> = emptyList(),
)

/**
 * 执行批量换源并落库。
 *
 * 搜索在 [BatchSourceSwitcher] 里做，写库一次性完成（[LibraryRepository.replaceSongs]），
 * 中途不会让界面看到「换了一半」的歌单。
 */
private suspend fun runBatchSwitch(
    playlistId: Long,
    songs: List<Song>,
    onProgress: (Pair<Int, Int>) -> Unit,
): top.cyixlq.cymusic.data.repository.BatchSwitchSummary {
    val switcher = top.cyixlq.cymusic.data.repository.BatchSourceSwitcher(AppContainer.sourceSwitcher())
    val summary = switcher.switchAll(
        songs = songs,
        onProgress = { processed, total -> onProgress(processed to total) },
    )
    if (summary.switched.isNotEmpty()) {
        runCatching {
            AppContainer.library().replaceSongs(
                playlistId = playlistId,
                pairs = summary.switched.map { it.origin to it.target },
            )
        }
    }
    return summary
}

private suspend fun removeSongs(playlistId: Long, songs: List<Song>) {
    val library = AppContainer.library()
    songs.forEach { library.removeSong(playlistId, it) }
}

@Composable
private fun BatchTopBar(
    selectedCount: Int,
    allSelected: Boolean,
    toggleEnabled: Boolean,
    onToggleAll: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            TextButton(onClick = onToggleAll, enabled = toggleEnabled) {
                Text(
                    text = stringResource(
                        if (allSelected) R.string.batch_select_none else R.string.batch_select_all,
                    ),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.batch_page_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.batch_selected_count, selectedCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            TextButton(onClick = onClose) {
                Text(text = stringResource(R.string.batch_close))
            }
        }
    }
}

@Composable
private fun BatchSongRow(song: Song, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(
                if (selected) R.drawable.baseline_check_circle_24 else R.drawable.outline_circle_24,
            ),
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = song.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PlatformTag(platform = song.platform)
                Text(
                    text = listOfNotNull(song.artist, song.album?.takeIf { it.isNotBlank() })
                        .joinToString(" - "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
    }
}

@Composable
private fun BatchBottomBar(
    enabled: Boolean,
    showAddToPlaylist: Boolean,
    showDownload: Boolean,
    showSwitchSource: Boolean,
    onAddToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onAddToQueue: () -> Unit,
    onSwitchSource: () -> Unit,
    onRemoveFromPlaylist: (() -> Unit)?,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            if (showAddToPlaylist) {
                BatchAction(
                    iconRes = R.drawable.outline_playlist_add_24,
                    label = stringResource(R.string.batch_add_to_playlist),
                    enabled = enabled,
                    onClick = onAddToPlaylist,
                )
            }
            if (showDownload) {
                BatchAction(
                    iconRes = R.drawable.baseline_download_24,
                    label = stringResource(R.string.batch_download),
                    enabled = enabled,
                    onClick = onDownload,
                )
            }
            BatchAction(
                iconRes = R.drawable.outline_queue_music_24,
                label = stringResource(R.string.add_to_queue),
                enabled = enabled,
                onClick = onAddToQueue,
            )
            if (showSwitchSource) {
                BatchAction(
                    iconRes = R.drawable.baseline_swap_horiz_24,
                    label = stringResource(R.string.batch_switch_source),
                    enabled = enabled,
                    onClick = onSwitchSource,
                )
            }
            onRemoveFromPlaylist?.let { onRemove ->
                BatchAction(
                    iconRes = R.drawable.clear,
                    label = stringResource(R.string.batch_remove_from_playlist),
                    enabled = enabled,
                    onClick = onRemove,
                )
            }
        }
    }
}

@Composable
private fun RowScope.BatchAction(
    @DrawableRes iconRes: Int,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            maxLines = 1,
        )
    }
}
