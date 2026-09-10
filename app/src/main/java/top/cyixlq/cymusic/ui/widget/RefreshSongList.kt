package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.SongInfo
import top.cyixlq.cymusic.utils.MusicPlayerController
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

@Composable
fun RefreshSongList(
    modifier: Modifier = Modifier,
    isRefreshing: Boolean,
    songList: List<SongInfo>,
    onRefresh: () -> Unit,
    content: (@Composable BoxScope.() -> Unit)? = null
) {
    PullToRefreshBox(
        modifier = modifier,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh
    ) {
        LazyColumn(Modifier.fillMaxSize()) {
            items(
                count = if (songList.isEmpty()) 0 else songList.size + 1,
                key = {
                    if (it == 0) "0" else songList[it - 1].rid
                },
                contentType = {
                    if (it == 0) "0" else "1"
                }
            ) {
                if (it == 0) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                MusicPlayerController.playSongs(songList)
                            }
                        ) {
                            Text(text = stringResource(R.string.play_all))
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(
                            modifier = Modifier.size(30.dp).align(Alignment.CenterVertically),
                            onClick = {
                                MusicPlayerController.addSongs(songList)
                                R.string.added_to_play_list.getString().toastShort()
                            }
                        ) {
                            Icon(
                                modifier = Modifier.size(30.dp),
                                painter = painterResource(R.drawable.outline_playlist_add_24),
                                contentDescription = stringResource(R.string.add_to_play_list)
                            )
                        }
                    }
                } else {
                    SongCard(modifier = Modifier.fillMaxWidth(), songList[it - 1]) {
                        MusicPlayerController.playSong(songList[it - 1])
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
        if (content != null) {
            content()
        }
    }
}