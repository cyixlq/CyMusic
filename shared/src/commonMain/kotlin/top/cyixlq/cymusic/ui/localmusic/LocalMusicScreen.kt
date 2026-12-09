package top.cyixlq.cymusic.ui.localmusic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.navgation.isDetailPane
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.data.DownloadTask
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.appViewModel
import top.cyixlq.cymusic.ui.batch.openBatchSongs
import top.cyixlq.cymusic.ui.download.DownloadTaskList
import top.cyixlq.cymusic.ui.widget.LocalStateMessage
import top.cyixlq.cymusic.ui.songfilter.openSongFilter
import top.cyixlq.cymusic.ui.widget.DeleteConfirmDialog
import top.cyixlq.cymusic.ui.widget.PlayerScaffold
import top.cyixlq.cymusic.ui.widget.SongListActions
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.widget.ToolbarCircleButton
import top.cyixlq.cymusic.ui.LocalToaster
import top.cyixlq.cymusic.ui.LocalDownloadPlatform
import top.cyixlq.cymusic.ui.LocalLocalMusicPlatform
import top.cyixlq.cymusic.ui.NoopDownloadPlatform
import top.cyixlq.cymusic.ui.NoopLocalMusicPlatform
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.back
import top.cyixlq.cymusic.resources.baseline_download_24
import top.cyixlq.cymusic.resources.baseline_more_vert_24
import top.cyixlq.cymusic.resources.delete
import top.cyixlq.cymusic.resources.delete_local_confirm_message
import top.cyixlq.cymusic.resources.download_delete_from_device_failed
import top.cyixlq.cymusic.resources.download_empty
import top.cyixlq.cymusic.resources.download_removed
import top.cyixlq.cymusic.resources.ic_add_24
import top.cyixlq.cymusic.resources.local_music
import top.cyixlq.cymusic.resources.local_music_count
import top.cyixlq.cymusic.resources.local_music_download
import top.cyixlq.cymusic.resources.local_music_empty
import top.cyixlq.cymusic.resources.local_music_permission_needed
import top.cyixlq.cymusic.resources.local_scan
import top.cyixlq.cymusic.resources.local_scan_done
import top.cyixlq.cymusic.resources.local_scan_songs
import top.cyixlq.cymusic.resources.local_scanning
import top.cyixlq.cymusic.resources.more_options
import top.cyixlq.cymusic.resources.outline_arrow_back_24

/** 本地 / 下载两个页签。顺序即 pager 顺序（Std 渠道只有 LOCAL）。 */
enum class LocalMusicTab { LOCAL, DOWNLOAD }

/** 当前渠道可用的页签：Pro 为「本地 + 下载」，Std 只有「本地」。 */
/**
 * 页签集合的纯逻辑：开放下载就有「下载」页签，否则只有「本地」。
 *
 * 单独拆出来是为了能在普通单元测试里验证渠道契约——`@Composable` 版本没法在
 * JUnit 里直接调，而「渠道 → 页签」正是需要锁住的东西。
 */
fun localMusicTabs(downloadsEnabled: Boolean): List<LocalMusicTab> =
    if (downloadsEnabled) LocalMusicTab.entries else listOf(LocalMusicTab.LOCAL)

@Composable
internal fun localMusicTabs(): List<LocalMusicTab> =
    localMusicTabs(LocalCapabilities.current.downloadsEnabled)

/**
 * 「本地」二级页（我的 → 本地）。
 *
 * 工具栏只有返回与页签，没有标题；页签右侧的操作菜单随页签变化：
 * 本地多一个「扫描歌曲」，下载页签不显示。两个页签都支持多选。
 */
@Composable
fun LocalMusicScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playbackUi = LocalPlaybackUi.current
    val localPlatform = LocalLocalMusicPlatform.current
    val downloadPlatform = LocalDownloadPlatform.current
    val toaster = LocalToaster.current
    val viewModel: LocalMusicViewModel = appViewModel { deps ->
        LocalMusicViewModel(
            localPlatform = localPlatform ?: NoopLocalMusicPlatform,
            downloadPlatform = downloadPlatform ?: NoopDownloadPlatform,
            localStore = deps.localMusic,
            store = deps.download,
        )
    }
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    val downloadedSongs by viewModel.downloadedSongs.collectAsStateWithLifecycle()

    // Std 渠道不提供下载，页签只剩「本地」。
    val tabs = localMusicTabs()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val currentTab = tabs[pagerState.currentPage]

    // 授权回调：拿到权限后立刻补一次扫描，用户点完授权就看到结果。
    val requestPermission = (localPlatform ?: NoopLocalMusicPlatform).rememberPermissionRequester()
    val scanNow: () -> Unit = {
        viewModel.scan { count -> toaster.showRes(Res.string.local_scan_done, count) }
    }
    val requestScan: () -> Unit = {
        if (viewModel.hasAudioPermission()) {
            scanNow()
        } else {
            requestPermission { granted ->
                if (granted) scanNow() else toaster.showRes(Res.string.local_music_permission_needed)
            }
        }
    }

    // 本地歌曲删除确认：勾选「同时删除本地文件」才动磁盘。
    var pendingLocalDelete by remember { mutableStateOf<Song?>(null) }

    val allLocalSongs = songs.orEmpty()

    PlayerScaffold(
        modifier = modifier,
        toolbar = {
            LocalMusicToolbar(
                tabs = tabs,
                selected = currentTab,
                onSelect = { target -> scope.launch { pagerState.animateScrollToPage(target.ordinal) } },
                onBack = onBack,
                showScan = currentTab == LocalMusicTab.LOCAL,
                onScan = requestScan,
            )
        },
    ) { contentPadding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 0,
        ) { page ->
            val bottomPadding = contentPadding.calculateBottomPadding()
            // 文案在 composable 作用域里取好：onSearch 是普通 lambda，不能在里面调 stringResource。
            val localTitle = stringResource(Res.string.local_music)
            val downloadTitle = stringResource(Res.string.local_music_download)
            when (tabs.getOrNull(page)) {
                LocalMusicTab.LOCAL -> LocalSongsTab(
                    songs = allLocalSongs,
                    scanning = scanning,
                    onScan = requestScan,
                    contentPadding = PaddingValues(bottom = bottomPadding),
                    onSearch = { openSongFilter(allLocalSongs, localTitle) },
                    onDelete = { song -> pendingLocalDelete = song },
                )

                LocalMusicTab.DOWNLOAD -> DownloadTab(
                    tasks = tasks,
                    downloadedSongs = downloadedSongs,
                    onSearch = { openSongFilter(downloadedSongs, downloadTitle) },
                    onRetry = viewModel::retry,
                    onDelete = viewModel::deleteDownload,
                    contentPadding = PaddingValues(bottom = bottomPadding),
                )

                null -> Unit
            }
        }
    }

    pendingLocalDelete?.let { song ->
        DeleteConfirmDialog(
            message = stringResource(Res.string.delete_local_confirm_message, song.name),
            onDismiss = { pendingLocalDelete = null },
            onConfirm = { deleteFile ->
                pendingLocalDelete = null
                viewModel.deleteLocal(song, deleteFile) { fileRemoved ->
                    if (deleteFile && !fileRemoved) {
                        toaster.showRes(Res.string.download_delete_from_device_failed)
                    } else {
                        toaster.showRes(Res.string.download_removed)
                    }
                }
            },
        )
    }
}

/** 无标题工具栏：返回键 + 居中的两个页签 + 右侧操作菜单。 */
@Composable
fun LocalMusicToolbar(
    tabs: List<LocalMusicTab>,
    selected: LocalMusicTab,
    onSelect: (LocalMusicTab) -> Unit,
    onBack: () -> Unit,
    showScan: Boolean,
    onScan: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 双窗格下左侧列表常驻，返回箭头多余（与 `AppToolBar` 的 `showBackButton` 同理）。
        // 窄屏单栏时仍要它：那一栏就是整屏。
        if (!isDetailPane()) {
            ToolbarCircleButton(onClick = onBack) {
                Icon(
                    painter = painterResource(Res.drawable.outline_arrow_back_24),
                    contentDescription = stringResource(Res.string.back),
                )
            }
        } else {
            // 与返回键等宽的占位（40dp 外框 + 4dp 内边距）：少了它两个页签会往左挪一截，
            // 与右侧「下载页签不留空菜单」的占位是同一个理由。
            Spacer(Modifier.size(48.dp))
        }
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                TabLabel(
                    text = stringResource(
                        when (tab) {
                            LocalMusicTab.LOCAL -> Res.string.local_music
                            LocalMusicTab.DOWNLOAD -> Res.string.local_music_download
                        },
                    ),
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                )
            }
        }
        // 下载页签没有任何菜单项，按钮留着只会点开一个空菜单，干脆不渲染。
        // 但留出等宽占位：ToolbarCircleButton 是 40dp 外框 + 4dp 内边距，
        // 少了它两个页签会往右挪一截，切换时看起来像跳了一下。
        if (showScan) {
            Box {
                ToolbarCircleButton(onClick = { showMenu = true }) {
                    Icon(
                        painter = painterResource(Res.drawable.baseline_more_vert_24),
                        contentDescription = stringResource(Res.string.more_options),
                    )
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    // 多选与搜索都在列表头部那一行；菜单只留「扫描」。
                    DropdownMenuItem(
                        text = { Text(text = stringResource(Res.string.local_scan)) },
                        onClick = {
                            showMenu = false
                            onScan()
                        },
                    )
                }
            }
        } else {
            Spacer(Modifier.size(48.dp))
        }
    }
}

/** 页签文字：选中态加重并带下划线，与参考 UI 一致。 */
@Composable
private fun TabLabel(text: String, selected: Boolean, onClick: () -> Unit) {
    val color = if (selected) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = color,
        )
        Box(
            modifier = Modifier
                .width(18.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) color else androidx.compose.ui.graphics.Color.Transparent),
        )
    }
}

@Composable
fun LocalSongsTab(
    songs: List<Song>,
    scanning: Boolean,
    onScan: () -> Unit,
    contentPadding: PaddingValues,
    onSearch: () -> Unit = {},
    onDelete: (Song) -> Unit = {},
) {
    val playbackUi = LocalPlaybackUi.current
    when {
        scanning && songs.isEmpty() -> Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator()
                Text(
                    text = stringResource(Res.string.local_scanning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        songs.isEmpty() -> Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            LocalStateMessage(
                text = stringResource(Res.string.local_music_empty),
                modifier = Modifier.fillMaxWidth().height(120.dp),
            )
            Button(onClick = onScan) {
                Icon(
                    painter = painterResource(Res.drawable.ic_add_24),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(text = stringResource(Res.string.local_scan_songs))
            }
        }

        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
        ) {
            item(key = "actions") {
                SongListActions(
                    onPlayAll = { playbackUi.playSongs(songs) },
                    enabled = songs.isNotEmpty(),
                    onSearch = onSearch,
                    // 本地页在第三栏：多选页入栈，返回落回本地列表。
                    onBatch = { openBatchSongs(songs, localLibrary = true, asChild = true) },
                    trailingText = stringResource(Res.string.local_music_count, songs.size),
                )
            }
            itemsIndexed(
                songs,
                key = { _, it -> "${it.platform.id}:${it.id}" },
                contentType = { _, _ -> "song" },
            ) { index, song ->
                SongListItem(
                    song = song,
                    onClick = { playbackUi.playSong(song) },
                    index = index + 1,
                    // 本地文件已在设备上，不需要下载入口。
                    showDownload = false,
                    menuExtras = { dismiss ->
                        DropdownMenuItem(
                            text = { Text(text = stringResource(Res.string.delete)) },
                            onClick = {
                                dismiss()
                                onDelete(song)
                            },
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun DownloadTab(
    tasks: List<DownloadTask>?,
    downloadedSongs: List<Song>,
    onSearch: () -> Unit,
    onRetry: (DownloadTask) -> Unit,
    onDelete: (DownloadTask, Boolean) -> Unit,
    contentPadding: PaddingValues,
) {
    val playbackUi = LocalPlaybackUi.current
    if (tasks.isNullOrEmpty()) {
        LocalStateMessage(
            text = stringResource(Res.string.download_empty),
            icon = Res.drawable.baseline_download_24,
        )
        return
    }
    Column(modifier = Modifier.fillMaxSize()) {
        SongListActions(
            onPlayAll = { playbackUi.playSongs(downloadedSongs) },
            enabled = downloadedSongs.isNotEmpty(),
            onSearch = onSearch,
            onBatch = { openBatchSongs(downloadedSongs, localLibrary = true, asChild = true) },
            trailingText = stringResource(Res.string.local_music_count, downloadedSongs.size),
        )
        DownloadTaskList(
            tasks = tasks,
            onRetry = onRetry,
            onDelete = onDelete,
            contentPadding = contentPadding,
            // 上方已有播放全部那一行，列表只占剩下的高度。
            modifier = Modifier.weight(1f),
        )
    }
}
