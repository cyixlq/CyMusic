package top.cyixlq.cymusic.ui.batch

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.widget.LocalStateMessage
import top.cyixlq.cymusic.ui.batch.BatchEntry
import top.cyixlq.cymusic.ui.batch.BatchSongSnapshot
import top.cyixlq.cymusic.ui.widget.BatchSelectionState
import top.cyixlq.cymusic.ui.widget.PlatformTag
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.ui.LocalDownloadPlatform
import top.cyixlq.cymusic.ui.LocalSongActionHost
import top.cyixlq.cymusic.ui.LocalToaster
import top.cyixlq.cymusic.ui.widget.LocalGlobalPlayerBar
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.add_to_queue
import top.cyixlq.cymusic.resources.added_to_play_list
import top.cyixlq.cymusic.resources.baseline_check_circle_24
import top.cyixlq.cymusic.resources.baseline_download_24
import top.cyixlq.cymusic.resources.baseline_swap_horiz_24
import top.cyixlq.cymusic.resources.batch_action_failed
import top.cyixlq.cymusic.resources.batch_add_to_playlist
import top.cyixlq.cymusic.resources.batch_close
import top.cyixlq.cymusic.resources.batch_download
import top.cyixlq.cymusic.resources.batch_page_title
import top.cyixlq.cymusic.resources.batch_remove_from_playlist
import top.cyixlq.cymusic.resources.batch_select_all
import top.cyixlq.cymusic.resources.batch_select_none
import top.cyixlq.cymusic.resources.batch_selected_count
import top.cyixlq.cymusic.resources.batch_switch_no_playlist
import top.cyixlq.cymusic.resources.batch_switch_none_selected
import top.cyixlq.cymusic.resources.batch_switch_source
import top.cyixlq.cymusic.resources.clear
import top.cyixlq.cymusic.resources.download_started
import top.cyixlq.cymusic.resources.home_no_songs
import top.cyixlq.cymusic.resources.outline_circle_24
import top.cyixlq.cymusic.resources.outline_playlist_add_24
import top.cyixlq.cymusic.resources.outline_queue_music_24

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
    val downloadPlatform = LocalDownloadPlatform.current
    val toaster = LocalToaster.current
    val playbackUi = LocalPlaybackUi.current
    val songActionHost = LocalSongActionHost.current
    val downloadsEnabled = LocalCapabilities.current.downloadsEnabled
    val scope = rememberCoroutineScope()
    val allSelected = songs.isNotEmpty() && batch.count >= songs.size
    val removeFromPlaylist: (() -> Unit)? = removeFromPlaylistId?.let { playlistId ->
        {
            val selected = batch.songs
            scope.launch {
                runCatching { songActionHost.removeFromPlaylist(playlistId, selected) }
                    .onSuccess { onBack() }
                    .onFailure { toaster.showRes(Res.string.batch_action_failed) }
            }
        }
    }

    Column(
        modifier = Modifier
            // 全屏页（需求 4）：卡片在壳层已隐藏，底部不再为它留白；
            // 内容在宽窗下限制宽度，窄屏时 widthIn 的上限不会生效，仍是全宽。
            .fillMaxHeight()
            .widthIn(max = FULL_SCREEN_CONTENT_MAX_WIDTH)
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
                text = stringResource(Res.string.home_no_songs),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(
                    songs,
                    key = { "${it.platform.id}:${it.id}" },
                    // 全是同一种行（BatchSongRow），常量即可。
                    contentType = { "batch_song" },
                ) { song ->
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
            // Std 渠道整体关闭下载。
            showDownload = !localLibrary && downloadsEnabled,
            showSwitchSource = entry == BatchEntry.LocalPlaylist && removeFromPlaylistId != null,
            onAddToPlaylist = { songActionHost.openAddToPlaylist(batch.songs) },
            onDownload = {
                val selected = batch.songs
                scope.launch {
                    // 批量下载优先音质读自设置；SettingsStore 已在 shared，无需平台介入。
                    val quality = SettingsStore(PreferenceStringStore).batchQuality()
                    selected.forEach { downloadPlatform?.enqueue(it, quality) }
                    toaster.showRes(Res.string.download_started)
                    onBack()
                }
            },
            onAddToQueue = {
                playbackUi.addSongs(batch.songs)
                toaster.showRes(Res.string.added_to_play_list)
                onBack()
            },
            onSwitchSource = {
                val playlistId = removeFromPlaylistId
                if (playlistId == null) {
                    // 入口已经限定了只有本地歌单才显示这个按钮，这里只是兜底。
                    toaster.showRes(Res.string.batch_switch_no_playlist)
                } else if (batch.count == 0) {
                    toaster.showRes(Res.string.batch_switch_none_selected)
                } else {
                    // 不再在这里直接跑完写库：跳转到批量换源页，先看建议再确认。
                    //
                    // 用**替换**而不是入栈：多选页这一步已经完成使命（用户选完了要换哪些歌），
                    // 留在栈上会让用户在换源页按返回时又落回一个没有意义的「已选好」的中间态，
                    // 还得再按一次返回才回到歌单。换源页退出应当直接回歌单详情。
                    BatchSwitchSnapshot.songs = batch.songs
                    val nav = LocalNavController.get()
                    if (nav == null || nav.isEmpty()) {
                        toaster.showRes(Res.string.batch_switch_no_playlist)
                    } else {
                        // 原位替换：一次列表变更，不会先闪回到歌单再推入新页。
                        nav[nav.lastIndex] = Route.BatchSwitch(playlistId)
                    }
                }
            },
            onRemoveFromPlaylist = removeFromPlaylist,
        )
    }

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
                        if (allSelected) Res.string.batch_select_none else Res.string.batch_select_all,
                    ),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(Res.string.batch_page_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(Res.string.batch_selected_count, selectedCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            TextButton(onClick = onClose) {
                Text(text = stringResource(Res.string.batch_close))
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
                if (selected) Res.drawable.baseline_check_circle_24 else Res.drawable.outline_circle_24,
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
                    icon = Res.drawable.outline_playlist_add_24,
                    label = stringResource(Res.string.batch_add_to_playlist),
                    enabled = enabled,
                    onClick = onAddToPlaylist,
                )
            }
            if (showDownload) {
                BatchAction(
                    icon = Res.drawable.baseline_download_24,
                    label = stringResource(Res.string.batch_download),
                    enabled = enabled,
                    onClick = onDownload,
                )
            }
            BatchAction(
                icon = Res.drawable.outline_queue_music_24,
                label = stringResource(Res.string.add_to_queue),
                enabled = enabled,
                onClick = onAddToQueue,
            )
            if (showSwitchSource) {
                BatchAction(
                    icon = Res.drawable.baseline_swap_horiz_24,
                    label = stringResource(Res.string.batch_switch_source),
                    enabled = enabled,
                    onClick = onSwitchSource,
                )
            }
            onRemoveFromPlaylist?.let { onRemove ->
                BatchAction(
                    icon = Res.drawable.clear,
                    label = stringResource(Res.string.batch_remove_from_playlist),
                    enabled = enabled,
                    onClick = onRemove,
                )
            }
        }
    }
}

@Composable
private fun RowScope.BatchAction(
    icon: DrawableResource,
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
            painter = painterResource(icon),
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

/** 全屏页内容的最大宽度：窄屏占满，宽屏限宽（由 [AppNav] 的全屏内容区居中）。 */
private val FULL_SCREEN_CONTENT_MAX_WIDTH = 840.dp
