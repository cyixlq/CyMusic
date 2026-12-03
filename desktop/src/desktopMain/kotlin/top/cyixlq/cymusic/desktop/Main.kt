package top.cyixlq.cymusic.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.desktop.playback.DesktopPlaybackHost
import top.cyixlq.cymusic.desktop.source.DesktopSourcePlatform
import top.cyixlq.cymusic.desktop.ui.DesktopPlayerBar
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.res.ComposeResourcesIconTable
import top.cyixlq.cymusic.ui.res.ComposeResourcesStringTable
import top.cyixlq.cymusic.ui.res.LocalIconTable
import top.cyixlq.cymusic.ui.res.LocalStringTable
import top.cyixlq.cymusic.ui.res.UiStringsProvider
import top.cyixlq.cymusic.utils.CLog

fun main() {
    // 应用级协程作用域：比任何一个 Composable 活得久。
    // 播放宿主的长任务（解析地址、拉歌单）不能挂在 `rememberCoroutineScope` 上——
    // 那个作用域会随组件离开组合而取消，而窗口关闭时才该停。
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    application {
        installDesktopWiring()
        val host = remember { DesktopPlaybackHost(DesktopSourcePlatform(), appScope) }

        Window(
            onCloseRequest = {
                // 顺序要紧：先让宿主落盘并释放引擎，再取消作用域，最后退出。
                host.shutdown()
                appScope.cancel()
                exitApplication()
            },
            title = "Cy 音乐助手",
            state = rememberWindowState(width = 1180.dp, height = 760.dp),
        ) {
            DesktopTheme {
                CompositionLocalProvider(
                    LocalStringTable provides ComposeResourcesStringTable,
                    LocalIconTable provides ComposeResourcesIconTable,
                ) {
                    DesktopApp(host)
                }
            }
        }
    }
}

/** 桌面端的平台接线：日志与偏好存储。 */
private fun installDesktopWiring() {
    CLog.sink = DesktopLogSink
    CLog.isEnabled = true
    PreferenceStringStore.install(DesktopPreferencesStore())
    UiStringsProvider.install(ComposeResourcesStringTable, ComposeResourcesIconTable)
}

private const val TAB_PLAYLISTS = 0
private const val TAB_BOARDS = 1

/**
 * 桌面宿主。
 *
 * 布局：左侧导航栏 → 内容区 → 底部常驻播放栏。
 * 歌单页是多栏的：歌单列表在左，选中的歌单详情（歌曲列表）在右——
 * 只有进到详情才能拿到 `Song`，而 `Song` 才是点歌的入参。
 */
@Composable
private fun DesktopApp(host: DesktopPlaybackHost) {
    var tab by remember { mutableStateOf(TAB_PLAYLISTS) }
    val repository = remember { PlatformRepository(cache = ListCache(PreferenceStringStore)) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                DesktopNavigationRail(tab, onSelect = { tab = it })
                VerticalDivider()
                Box(modifier = Modifier.fillMaxSize()) {
                    when (tab) {
                        TAB_PLAYLISTS -> PlaylistsPane(repository, host)
                        else -> BoardsPane(repository)
                    }
                }
            }
            DesktopPlayerBar(host = host)
        }
    }
}

@Composable
private fun DesktopNavigationRail(selected: Int, onSelect: (Int) -> Unit) {
    NavigationRail(modifier = Modifier.fillMaxHeight()) {
        Spacer(Modifier.height(16.dp))
        Text("Cy", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 16.dp))
        NavigationRailItem(
            selected = selected == TAB_PLAYLISTS,
            onClick = { onSelect(TAB_PLAYLISTS) },
            icon = {},
            label = { Text("歌单") },
        )
        NavigationRailItem(
            selected = selected == TAB_BOARDS,
            onClick = { onSelect(TAB_BOARDS) },
            icon = {},
            label = { Text("榜单") },
        )
    }
}

// ---- 歌单页：列表 + 详情 ----

/**
 * 歌单页。
 *
 * 左侧筛选与列表，右侧是选中歌单的歌曲。点一首歌就调 [DesktopPlaybackHost.playSong]——
 * 解析地址与入队都在后台线程，点击立即返回。
 */
@Composable
private fun PlaylistsPane(repository: PlatformRepository, host: DesktopPlaybackHost) {
    var platform by remember { mutableStateOf(Platform.KW) }
    var sort by remember { mutableStateOf(PlaylistSort.HOT) }
    var items by remember { mutableStateOf<List<PlaylistSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<PlaylistSummary?>(null) }

    LaunchedEffect(platform, sort, reloadKey) {
        loading = true
        error = null
        // 换平台/排序时清掉选中的歌单：旧歌单属于旧平台，留着点进去全是解析不了的歌。
        selected = null
        val result = withContext(Dispatchers.IO) {
            runCatching { repository.playlists(platform, sort, page = 1).items }
        }
        result.onSuccess { items = it }
            .onFailure { error = it.message ?: it::class.simpleName ?: "未知错误" }
        loading = false
    }

    Row(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.width(420.dp).fillMaxHeight().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("歌单", style = MaterialTheme.typography.headlineMedium)
            }
            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Platform.entries.filter { it != Platform.LOCAL }.forEach { p ->
                    TextButton(onClick = { platform = p }) {
                        Text(
                            platformName(p),
                            color = if (p == platform) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { sort = PlaylistSort.HOT }) {
                    Text(
                        "最热",
                        color = if (sort == PlaylistSort.HOT) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { sort = PlaylistSort.NEW }) {
                    Text(
                        "最新",
                        color = if (sort == PlaylistSort.NEW) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("加载失败", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(error ?: "", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = { reloadKey++ }) { Text("重试") }
                    }
                }
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(items, key = { "${it.platform.id}:${it.id}:${it.name}" }) { playlist ->
                        PlaylistRow(
                            playlist = playlist,
                            selected = selected?.let { it.platform == playlist.platform && it.id == playlist.id } == true,
                            onClick = { selected = playlist },
                        )
                    }
                }
            }
        }

        VerticalDivider()

        Box(modifier = Modifier.fillMaxSize()) {
            val playlist = selected
            if (playlist == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "从左侧选择一个歌单",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                PlaylistSongsPane(playlist = playlist, repository = repository, host = host)
            }
        }
    }
}

@Composable
private fun PlaylistRow(playlist: PlaylistSummary, selected: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = if (selected) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                playlist.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(playlist.author, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${playlist.songCount} 首", style = MaterialTheme.typography.bodySmall)
                playlist.playCount.takeIf { it > 0 }?.let {
                    Text("播放 ${formatCount(it)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/**
 * 歌单详情：分页取歌曲，点一首即播放。
 *
 * 分页状态自己维护（`page` + `nextPage`）：歌单动辄几十上百首，一次全拉会卡住右侧面板；
 * 而播放地址只解析被点的那一首（`playSong` 是单曲入队），不会被歌单长度拖慢。
 */
@Composable
private fun PlaylistSongsPane(playlist: PlaylistSummary, repository: PlatformRepository, host: DesktopPlaybackHost) {
    var songs by remember(playlist.platform, playlist.id) { mutableStateOf<List<Song>>(emptyList()) }
    var nextPage by remember(playlist.platform, playlist.id) { mutableStateOf<Int?>(1) }
    var loading by remember(playlist.platform, playlist.id) { mutableStateOf(false) }
    var error by remember(playlist.platform, playlist.id) { mutableStateOf<String?>(null) }
    val playbackState by host.coordinator.state.collectAsState()
    val paneScope = rememberCoroutineScope()

    suspend fun loadPage(page: Int) {
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { repository.playlistSongs(playlist.platform, playlist.id, page) }
        }
        result.onSuccess { pageResult: PageResult<Song> ->
            songs = if (page == 1) pageResult.items else songs + pageResult.items
            nextPage = pageResult.nextPage
        }.onFailure {
            error = it.message ?: it::class.simpleName ?: "未知错误"
        }
        loading = false
    }

    LaunchedEffect(playlist.platform, playlist.id) {
        songs = emptyList()
        nextPage = 1
        loadPage(1)
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text(playlist.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(
            "${playlist.author} · ${songs.size} / ${playlist.songCount} 首",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        when {
            loading && songs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null && songs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("加载失败", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(error ?: "", style = MaterialTheme.typography.bodySmall)
                }
            }
            songs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("这个歌单没有可播放的歌曲", style = MaterialTheme.typography.bodyMedium)
            }
            else -> {
                val playingSong = playbackState.currentPlayInfo?.song
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    // 用下标做 key 而不是歌曲 ID：歌单里允许出现重复曲目（同一首歌排两遍），
                    // 用 ID 会在那种歌单上撞键直接崩。这与编排层 entryKeyOf 加索引前缀是同一个理由。
                    itemsIndexed(songs) { _, song ->
                        SongRow(
                            song = song,
                            playing = playingSong != null && playingSong.platform == song.platform && playingSong.id == song.id,
                            onClick = { host.playSong(song) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (nextPage != null) {
                        TextButton(
                            onClick = { nextPage?.let { page -> paneScope.launch { loadPage(page) } } },
                            enabled = !loading,
                        ) {
                            Text(if (loading) "加载中…" else "加载更多")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    error?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** 详情里的一行歌曲。正在播放的那首高亮，让「点了哪首」有即时反馈。 */
@Composable
private fun SongRow(song: Song, playing: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        color = if (playing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    song.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (playing) {
                Text("播放中", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** 平台中文名。共享层只认 `Platform` 枚举，展示名由界面负责。 */
private fun platformName(platform: Platform): String = when (platform) {
    Platform.KW -> "酷我"
    Platform.KG -> "酷狗"
    Platform.TX -> "QQ"
    Platform.WY -> "网易云"
    Platform.MG -> "咪咕"
    Platform.LOCAL -> "本地"
}

@Composable
private fun BoardsPane(repository: PlatformRepository) {
    var platform by remember { mutableStateOf(Platform.KW) }
    var boards by remember { mutableStateOf<List<Board>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(platform) {
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { repository.boards(platform) }
        }
        result.onSuccess { boards = it }
            .onFailure { error = it.message ?: "未知错误" }
        loading = false
    }

    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Text("榜单", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Platform.entries.filter { it != Platform.LOCAL }.forEach { p ->
                TextButton(onClick = { platform = p }) { Text(platformName(p)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null -> Text("加载失败：$error")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(boards, key = { "${it.platform.id}:${it.id}" }) { board ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(board.name, style = MaterialTheme.typography.titleMedium)
                            board.updateNote?.let {
                                Spacer(Modifier.height(4.dp))
                                Text(it, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatCount(count: Long): String = when {
    count >= 100_000_000 -> "%.1f 亿".format(count / 100_000_000.0)
    count >= 10_000 -> "%.1f 万".format(count / 10_000.0)
    else -> count.toString()
}
