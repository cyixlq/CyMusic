package top.cyixlq.cymusic.ui.songfilter

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.mylist.LocalStateMessage
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.widget.matchSong
import top.cyixlq.cymusic.utils.PlaybackRepository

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

/** 打开歌曲筛选页。 */
fun openSongFilter(songs: List<Song>, title: String? = null) {
    SongFilterSnapshot.songs = songs
    SongFilterSnapshot.title = title
    top.cyixlq.cymusic.navgation.LocalNavController.get()
        ?.add(top.cyixlq.cymusic.navgation.Route.SongFilter)
}

/**
 * 歌曲筛选页：顶部返回 + 搜索框 + 取消，列表按歌名 / 歌手 / 专辑模糊过滤。
 *
 * 过滤全在内存里做，不发网络请求——这是「在当前列表里找歌」，不是平台搜索。
 */
@Composable
fun SongFilterScreen(onBack: () -> Unit) {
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
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.outline_arrow_back_24),
                    contentDescription = stringResource(R.string.back),
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                placeholder = {
                    Text(
                        text = stringResource(R.string.song_search_hint),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.search),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                painter = painterResource(R.drawable.clear),
                                contentDescription = stringResource(R.string.clear),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(percent = 50),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
            // 取消回到上一页，与参考 UI 一致。
            TextButton(onClick = onBack) {
                Text(text = stringResource(R.string.cancel))
            }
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
                PlaybackRepository.playSong(song)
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
internal fun SongFilterList(
    songs: List<Song>,
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSongClick: ((Song) -> Unit)? = null,
    showField: Boolean = true,
) {
    Column(modifier = modifier.fillMaxSize()) {
        if (showField) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                placeholder = {
                    Text(
                        text = stringResource(R.string.song_search_hint),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.search),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(percent = 50),
            )
        }
        if (songs.isEmpty()) {
            LocalStateMessage(
                text = stringResource(R.string.song_search_empty, query.trim()),
                modifier = Modifier.fillMaxWidth().height(200.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                itemsIndexed(songs, key = { _, it -> "${it.platform.id}:${it.id}" }) { _, song ->
                    SongListItem(
                        song = song,
                        onClick = { onSongClick?.invoke(song) },
                    )
                }
            }
        }
    }
}
