package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.add_to_play_list
import top.cyixlq.cymusic.resources.added_to_play_list
import top.cyixlq.cymusic.resources.outline_playlist_add_24
import top.cyixlq.cymusic.resources.play_all
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.LocalToaster

@Composable
fun RefreshSongList(
    modifier: Modifier = Modifier,
    isRefreshing: Boolean,
    songList: List<Song>,
    onRefresh: () -> Unit,
    headerContent: (@Composable () -> Unit)? = null,
    actionsContent: (@Composable (onPlayAll: () -> Unit, onAddToPlaylist: () -> Unit) -> Unit)? = null,
    featuredContent: (@Composable (Song) -> Unit)? = null,
    songContent: (@Composable (song: Song, index: Int, onClick: () -> Unit) -> Unit)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
    content: (@Composable BoxScope.() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues()
) {
    val hasFeaturedSong = featuredContent != null && songList.isNotEmpty()
    val firstSongIndex = if (hasFeaturedSong) 1 else 0
    val playbackUi = LocalPlaybackUi.current
    val toaster = LocalToaster.current
    val onPlayAll = { playbackUi.playSongs(songList) }
    // stringResource 是 @Composable，lambda 里调不到，先取出来
    val addedToPlaylistMessage = stringResource(Res.string.added_to_play_list)
    val onAddToPlaylist = {
        playbackUi.addSongs(songList)
        toaster.show(addedToPlaylistMessage)
    }

    PullToRefreshBox(
        modifier = modifier,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding
        ) {
            headerContent?.let { collectionHeader ->
                item(key = "collection_header") {
                    collectionHeader()
                }
            }

            if (songList.isEmpty()) {
                emptyContent?.let { emptyState ->
                    item(key = "empty_state") {
                        emptyState()
                    }
                }
            } else {
                actionsContent?.let { customActions ->
                    item(key = "collection_actions") {
                        customActions(onPlayAll, onAddToPlaylist)
                    }
                }

                if (hasFeaturedSong) {
                    val featuredSong = songList.first()
                    item(key = "featured_${featuredSong.platform.id}:${featuredSong.id}") {
                        featuredContent(featuredSong)
                    }
                }

                if (actionsContent == null) {
                    item(key = "collection_actions") {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Button(onClick = onPlayAll) {
                                Text(text = stringResource(Res.string.play_all))
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            IconButton(
                                modifier = Modifier.size(30.dp).align(Alignment.CenterVertically),
                                onClick = onAddToPlaylist
                            ) {
                                Icon(
                                    modifier = Modifier.size(30.dp),
                                    painter = painterResource(Res.drawable.outline_playlist_add_24),
                                    contentDescription = stringResource(Res.string.add_to_play_list)
                                )
                            }
                        }
                    }
                }

                items(
                    count = songList.size - firstSongIndex,
                    key = { index -> songList[index + firstSongIndex].let { "${it.platform.id}:${it.id}" } },
                    contentType = { "song" }
                ) { index ->
                    val song = songList[index + firstSongIndex]
                    val onSongClick = { playbackUi.playSong(song) }
                    if (songContent != null) {
                        songContent(song, index + firstSongIndex + 1, onSongClick)
                    } else {
                        SongCard(
                            modifier = Modifier.fillMaxWidth(),
                            song = song,
                            onClick = onSongClick
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                }
            }
        }
        if (content != null) {
            content()
        }
    }
}