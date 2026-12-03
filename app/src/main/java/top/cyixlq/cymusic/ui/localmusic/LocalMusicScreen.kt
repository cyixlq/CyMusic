package top.cyixlq.cymusic.ui.localmusic

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.ChannelConfig
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.data.DownloadTask
import top.cyixlq.cymusic.data.repository.LocalMusicRepository
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.appViewModel
import top.cyixlq.cymusic.ui.batch.openBatchSongs
import top.cyixlq.cymusic.ui.download.DownloadTaskList
import top.cyixlq.cymusic.ui.mylist.LocalStateMessage
import top.cyixlq.cymusic.ui.songfilter.openSongFilter
import top.cyixlq.cymusic.ui.widget.DeleteConfirmDialog
import top.cyixlq.cymusic.ui.widget.PlayerScaffold
import top.cyixlq.cymusic.ui.widget.SongListActions
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.widget.ToolbarCircleButton
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

/** 本地 / 下载两个页签。顺序即 pager 顺序（Std 渠道只有 LOCAL）。 */
internal enum class LocalMusicTab { LOCAL, DOWNLOAD }

/** 当前渠道可用的页签：Pro 为「本地 + 下载」，Std 只有「本地」。 */
internal fun localMusicTabs(): List<LocalMusicTab> =
    if (ChannelConfig.downloadsEnabled) LocalMusicTab.entries else listOf(LocalMusicTab.LOCAL)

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
    val context = LocalContext.current
    val viewModel: LocalMusicViewModel = appViewModel { deps ->
        val appContext = context.applicationContext
        LocalMusicViewModel(
            app = appContext,
            localMusic = LocalMusicRepository(appContext),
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
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.scan { count ->
                R.string.local_scan_done.getString(count).toastShort()
            }
        } else {
            R.string.local_music_permission_needed.getString().toastShort()
        }
    }
    val requestScan: () -> Unit = {
        if (viewModel.hasAudioPermission()) {
            viewModel.scan { count ->
                R.string.local_scan_done.getString(count).toastShort()
            }
        } else {
            val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            permissionLauncher.launch(permission)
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
            val localTitle = stringResource(R.string.local_music)
            val downloadTitle = stringResource(R.string.local_music_download)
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
            message = stringResource(R.string.delete_local_confirm_message, song.name),
            onDismiss = { pendingLocalDelete = null },
            onConfirm = { deleteFile ->
                pendingLocalDelete = null
                viewModel.deleteLocal(song, deleteFile) { fileRemoved ->
                    if (deleteFile && !fileRemoved) {
                        R.string.download_delete_from_device_failed.getString().toastShort()
                    } else {
                        R.string.download_removed.getString().toastShort()
                    }
                }
            },
        )
    }
}

/** 无标题工具栏：返回键 + 居中的两个页签 + 右侧操作菜单。 */
@Composable
internal fun LocalMusicToolbar(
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
        ToolbarCircleButton(onClick = onBack) {
            Icon(
                painter = painterResource(R.drawable.outline_arrow_back_24),
                contentDescription = stringResource(R.string.back),
            )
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
                            LocalMusicTab.LOCAL -> R.string.local_music
                            LocalMusicTab.DOWNLOAD -> R.string.local_music_download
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
                        painter = painterResource(R.drawable.baseline_more_vert_24),
                        contentDescription = stringResource(R.string.more_options),
                    )
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    // 多选与搜索都在列表头部那一行；菜单只留「扫描」。
                    DropdownMenuItem(
                        text = { Text(text = stringResource(R.string.local_scan)) },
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
internal fun LocalSongsTab(
    songs: List<Song>,
    scanning: Boolean,
    onScan: () -> Unit,
    contentPadding: PaddingValues,
    onSearch: () -> Unit = {},
    onDelete: (Song) -> Unit = {},
) {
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
                    text = stringResource(R.string.local_scanning),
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
                text = stringResource(R.string.local_music_empty),
                modifier = Modifier.fillMaxWidth().height(120.dp),
            )
            Button(onClick = onScan) {
                Icon(
                    painter = painterResource(R.drawable.ic_add_24),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(text = stringResource(R.string.local_scan_songs))
            }
        }

        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
        ) {
            item(key = "actions") {
                SongListActions(
                    onPlayAll = { PlaybackRepository.playSongs(songs) },
                    enabled = songs.isNotEmpty(),
                    onSearch = onSearch,
                    onBatch = { openBatchSongs(songs, localLibrary = true) },
                    trailingText = stringResource(R.string.local_music_count, songs.size),
                )
            }
            itemsIndexed(songs, key = { _, it -> "${it.platform.id}:${it.id}" }) { index, song ->
                SongListItem(
                    song = song,
                    onClick = { PlaybackRepository.playSong(song) },
                    index = index + 1,
                    // 本地文件已在设备上，不需要下载入口。
                    showDownload = false,
                    menuExtras = { dismiss ->
                        DropdownMenuItem(
                            text = { Text(text = stringResource(R.string.delete)) },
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
    if (tasks.isNullOrEmpty()) {
        LocalStateMessage(
            text = stringResource(R.string.download_empty),
            iconRes = R.drawable.baseline_download_24,
        )
        return
    }
    Column(modifier = Modifier.fillMaxSize()) {
        SongListActions(
            onPlayAll = { PlaybackRepository.playSongs(downloadedSongs) },
            enabled = downloadedSongs.isNotEmpty(),
            onSearch = onSearch,
            onBatch = { openBatchSongs(downloadedSongs, localLibrary = true) },
            trailingText = stringResource(R.string.local_music_count, downloadedSongs.size),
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
