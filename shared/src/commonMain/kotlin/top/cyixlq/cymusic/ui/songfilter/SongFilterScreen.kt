package top.cyixlq.cymusic.ui.songfilter

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.back
import top.cyixlq.cymusic.resources.outline_arrow_back_24
import top.cyixlq.cymusic.resources.song_search_empty
import top.cyixlq.cymusic.resources.song_search_hint
import top.cyixlq.cymusic.ui.widget.LocalGlobalPlayerBar
import top.cyixlq.cymusic.ui.widget.LocalStateMessage
import top.cyixlq.cymusic.ui.widget.SearchInput
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.widget.matchSong
import top.cyixlq.cymusic.ui.LocalPlaybackUi

/**
 * 歌曲筛选页的入参快照。
 *
 * 路由只传得出可序列化的键，而这里要搜的是一份已经加载在内存里的列表
 * （本地歌曲、下载、自建/导入歌单），因此沿用多选页的做法用快照传递。
 */
object SongFilterSnapshot {
    var songs: List<Song> = emptyList()

    /** 页面标题，如「本地歌曲」「欧美R&B」；为空时标题区不显示文字。 */
    var title: String? = null
}

/**
 * 打开歌曲筛选页。
 *
 * 走 [top.cyixlq.cymusic.navgation.openAsChild]：筛选页的入口全都在**第三栏**
 * （歌单详情、榜单详情、本地/下载），保留当前页面才能让「返回」落回那个列表。
 */
fun openSongFilter(songs: List<Song>, title: String? = null) {
    SongFilterSnapshot.songs = songs
    SongFilterSnapshot.title = title
    top.cyixlq.cymusic.navgation.LocalNavController.openAsChild(
        top.cyixlq.cymusic.navgation.Route.SongFilter,
    )
}

/**
 * 歌曲筛选页：顶部返回 + 搜索框 + 取消，列表按歌名 / 歌手 / 专辑模糊过滤。
 *
 * 过滤全在内存里做，不发网络请求——这是「在当前列表里找歌」，不是平台搜索。
 */
@Composable
fun SongFilterScreen(onBack: () -> Unit) {
    val playbackUi = LocalPlaybackUi.current
    val songs = remember { SongFilterSnapshot.songs }
    val title = remember { SongFilterSnapshot.title }
    var query by rememberSaveable { mutableStateOf("") }
    val visible = songs.filter { matchSong(query, it.name, it.artist, it.album) }

    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // 进页即聚焦并弹出键盘：用户点搜索图标就是为了马上打字。
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    // 过场是「新页滑入 + 旧页缩小」，这里必须铺不透明背景，否则会透出上一页。
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // 全局播放卡片叠在内容区底部：整列让出它的高度，
            // 否则列表最后几行会落在卡片下面。
            .padding(bottom = LocalGlobalPlayerBar.current),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 始终显示返回：筛选页只会从本地/下载页或歌单详情**再点进来**，
            // 是第三栏的子页，不是第三栏的底页。宽屏藏掉返回会让桌面端无路可退
            // （桌面没有系统返回键，Esc 只退全屏）。
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(Res.drawable.outline_arrow_back_24),
                    contentDescription = stringResource(Res.string.back),
                )
            }
            // 返回键就在左边，不再放「取消」——两个按钮做同一件事。
            SearchInput(
                query = query,
                onQueryChange = { query = it },
                placeholder = stringResource(Res.string.song_search_hint),
                onSearch = { keyboard?.hide() },
                onClear = { query = "" },
                focusRequester = focusRequester,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
        }

        title?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        SongFilterList(
            songs = visible,
            query = query,
            onQueryChange = { query = it },
            onSongClick = { song ->
                keyboard?.hide()
                playbackUi.playSong(song)
            },
            showField = false,
        )
    }
}

/**
 * 筛选页的主体：筛选框 + 结果列表。
 *
 * [showField] 为 false 时只渲染列表——页面版把筛选框放在顶栏里，
 * 测试则直接驱动这一层验证过滤行为。
 */
@Composable
fun SongFilterList(
    songs: List<Song>,
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSongClick: ((Song) -> Unit)? = null,
    showField: Boolean = true,
) {
    Column(modifier = modifier.fillMaxSize()) {
        if (showField) {
            SearchInput(
                query = query,
                onQueryChange = onQueryChange,
                placeholder = stringResource(Res.string.song_search_hint),
                onClear = { onQueryChange("") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (songs.isEmpty()) {
            LocalStateMessage(
                text = stringResource(Res.string.song_search_empty, query.trim()),
                modifier = Modifier.fillMaxWidth().height(200.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                itemsIndexed(
                    songs,
                    key = { _, it -> "${it.platform.id}:${it.id}" },
                    contentType = { _, _ -> "song" },
                ) { _, song ->
                    SongListItem(
                        song = song,
                        onClick = { onSongClick?.invoke(song) },
                    )
                }
            }
        }
    }
}
