package top.cyixlq.cymusic.ui.mylist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.data.repository.LocalPlaylist
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.appViewModel
import top.cyixlq.cymusic.ui.LocalToaster
import top.cyixlq.cymusic.ui.widget.LocalGlobalPlayerBar
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.already_in_playlist
import top.cyixlq.cymusic.resources.batch_add_to_playlist
import top.cyixlq.cymusic.resources.cancel
import top.cyixlq.cymusic.resources.ic_add_24
import top.cyixlq.cymusic.resources.ic_check_24
import top.cyixlq.cymusic.resources.ic_thumb_placeholder
import top.cyixlq.cymusic.resources.new_playlist
import top.cyixlq.cymusic.resources.no_playlist
import top.cyixlq.cymusic.resources.playlist_song_count_short

/**
 * 「添加到歌单」页的入参快照：要收藏的歌曲。
 *
 * 路由只传得出口袋里的可序列化键，歌曲列表已经加载在内存里，沿用快照传递。
 */
object AddToPlaylistSnapshot {
    var songs: List<Song> = emptyList()
}

/**
 * 打开「添加到歌单」页（替代原先的底部弹框）。
 *
 * 用 [LocalNavController.openAsChild] 而不是直接 `add`：这个入口来自**歌曲菜单**，
 * 可能出现在任何一层。栈里只有首页时它退化成「直接压入」（与 openAsDetail 同结果）；
 * 出现在第三栏的列表里时则保留那一页，取消/收藏完能回到原处。
 *
 * 从播放页进来时 `openAsChild` 会先把 `Player` 弹掉：播放页没有窗格元数据，
 * 留在栈里会让场景计算拼出空窗格（spec §4.5）。
 */
fun openAddToPlaylist(songs: List<Song>) {
    if (songs.isEmpty()) return
    AddToPlaylistSnapshot.songs = songs
    LocalNavController.openAsChild(Route.AddToPlaylist)
}

/**
 * 「添加到歌单」页。
 *
 * 与原来的底部弹框相比，这一页能容纳「新建歌单」入口，且列表不会把键盘顶起来
 * 压住歌单行；点某一行即收藏，收藏完自动返回调用页。
 */
@Composable
fun AddToPlaylistScreen(
    onBack: () -> Unit,
    viewModel: PlaylistPickerViewModel = appViewModel { deps ->
        PlaylistPickerViewModel(AddToPlaylistSnapshot.songs, deps.library)
    },
) {
    val toaster = LocalToaster.current
    val songs = remember { AddToPlaylistSnapshot.songs }
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val membership by viewModel.membership.collectAsStateWithLifecycle()
    val rows = playlists.orEmpty()
    // 新建歌单直接弹名字框，与「我的」页的新建入口同一套交互。
    var showCreateDialog by remember { mutableStateOf(false) }

    // 过场是「新页滑入 + 旧页缩小」，这里必须铺不透明背景，否则会透出播放页。
    // 整页（需求 6）：宽窗下内容限宽；卡片**保留**，所以底部按
    // `LocalGlobalPlayerBar` 让出高度，最后几行不会被卡片盖住。
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(max = FULL_SCREEN_CONTENT_MAX_WIDTH)
            .background(MaterialTheme.colorScheme.background)
            .padding(bottom = LocalGlobalPlayerBar.current),
    ) {
        // 左「取消」右无按钮：用 Box 让标题在整行居中，不必靠等宽占位撑出来。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(Res.string.batch_add_to_playlist),
                style = MaterialTheme.typography.titleMedium,
            )
            Box(modifier = Modifier.align(Alignment.CenterStart)) {
                TextButton(onClick = onBack) {
                    Text(text = stringResource(Res.string.cancel))
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "new") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showCreateDialog = true }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_add_24),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Text(
                        text = stringResource(Res.string.new_playlist),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }

            if (playlists != null && rows.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(Res.string.no_playlist),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            items(
                rows,
                key = { it.id },
                contentType = { "playlist_row" },
            ) { playlist ->
                AddToPlaylistRow(
                    playlist = playlist,
                    checked = playlist.id in membership,
                    onClick = {
                        if (playlist.id in membership) {
                            toaster.showRes(Res.string.already_in_playlist)
                        } else {
                            viewModel.addTo(playlist.id) { added ->
                                if (added > 0) {
                                    toaster.showRes(Res.string.batch_add_to_playlist)
                                    onBack()
                                } else {
                                    toaster.showRes(Res.string.already_in_playlist)
                                }
                            }
                        }
                    },
                )
            }
        }
    }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = stringResource(Res.string.new_playlist),
            initialName = "",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                showCreateDialog = false
                // 建完顺手把歌放进去，用户不用回列表再点一次。
                viewModel.createAndAdd(name) { added ->
                    if (added > 0) {
                        toaster.showRes(Res.string.batch_add_to_playlist)
                    }
                    onBack()
                }
            },
        )
    }
}

@Composable
private fun AddToPlaylistRow(playlist: LocalPlaylist, checked: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(
            model = playlist.cover,
            placeholder = painterResource(Res.drawable.ic_thumb_placeholder),
            error = painterResource(Res.drawable.ic_thumb_placeholder),
            contentDescription = null,
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(Res.string.playlist_song_count_short, playlist.songCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (checked) {
            Icon(
                painter = painterResource(Res.drawable.ic_check_24),
                contentDescription = stringResource(Res.string.already_in_playlist),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 整页内容的最大宽度：窄屏占满，宽屏不横向拉满。 */
private val FULL_SCREEN_CONTENT_MAX_WIDTH = 720.dp
