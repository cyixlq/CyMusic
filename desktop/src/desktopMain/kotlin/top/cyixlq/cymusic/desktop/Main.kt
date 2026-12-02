package top.cyixlq.cymusic.desktop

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
import androidx.compose.material3.Card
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.ui.res.ComposeResourcesIconTable
import top.cyixlq.cymusic.ui.res.ComposeResourcesStringTable
import top.cyixlq.cymusic.ui.res.LocalIconTable
import top.cyixlq.cymusic.ui.res.UiStringsProvider
import top.cyixlq.cymusic.ui.res.LocalStringTable
import top.cyixlq.cymusic.ui.widget.PlayAllAction
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.utils.CLog

fun main() = application {
    installDesktopWiring()

    Window(
        onCloseRequest = ::exitApplication,
        title = "Cy 音乐助手",
    ) {
        DesktopTheme {
            CompositionLocalProvider(
                LocalStringTable provides ComposeResourcesStringTable,
                LocalIconTable provides ComposeResourcesIconTable,
            ) {
                DesktopApp()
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
 * 当前阶段验证的是「共享数据层 + 共享主题 + 桌面 Compose」的端到端链路：
 * 布局按窗口宽度自适应（左侧导航栏，宽屏下内容区再分栏），
 * 歌单与榜单数据直接来自 `:shared` 的 `PlatformRepository`，与 Android 走同一套平台接口。
 */
@Composable
private fun DesktopApp() {
    var tab by remember { mutableStateOf(TAB_PLAYLISTS) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxSize()) {
            DesktopNavigationRail(tab, onSelect = { tab = it })
            VerticalDivider()
            Box(modifier = Modifier.fillMaxSize()) {
                when (tab) {
                    TAB_PLAYLISTS -> PlaylistsPane()
                    else -> BoardsPane()
                }
            }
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

@Composable
private fun PlaylistsPane() {
    val repository = remember { PlatformRepository(cache = ListCache(PreferenceStringStore)) }
    var platform by remember { mutableStateOf(Platform.KW) }
    var sort by remember { mutableStateOf(PlaylistSort.HOT) }
    var items by remember { mutableStateOf<List<PlaylistSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }

    LaunchedEffect(platform, sort, reloadKey) {
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { repository.playlists(platform, sort, page = 1).items }
        }
        result.onSuccess { items = it }
            .onFailure { error = it.message ?: it::class.simpleName ?: "未知错误" }
        loading = false
    }

    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("歌单", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(24.dp))
            // 复用 :shared 里的组件——与 Android 端是同一份实现
            PlayAllAction(onClick = {}, enabled = items.isNotEmpty())
        }
        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { sort = PlaylistSort.HOT }) {
                Text("最热", color = if (sort == PlaylistSort.HOT) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { sort = PlaylistSort.NEW }) {
                Text("最新", color = if (sort == PlaylistSort.NEW) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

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
                items(items) { playlist -> PlaylistRow(playlist) }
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
private fun PlaylistRow(playlist: PlaylistSummary) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(playlist.name, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(playlist.author, style = MaterialTheme.typography.bodySmall)
                Text("${playlist.songCount} 首", style = MaterialTheme.typography.bodySmall)
                playlist.playCount.takeIf { it > 0 }?.let {
                    Text("播放 ${formatCount(it)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun BoardsPane() {
    val repository = remember { PlatformRepository(cache = ListCache(PreferenceStringStore)) }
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
                items(boards) { board ->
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
