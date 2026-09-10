package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.SongInfo
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.utils.MusicPlayerController

@Composable
fun PlayerCard(modifier: Modifier = Modifier) {
    val currentPlayInfo by MusicPlayerController.currentPlayInfo.collectAsStateWithLifecycle()
    val isPlaying by MusicPlayerController.isPlaying.collectAsStateWithLifecycle()
    val position by MusicPlayerController.position.collectAsStateWithLifecycle()
    val duration by MusicPlayerController.duration.collectAsStateWithLifecycle()
    var isShowBottomSheet by rememberSaveable { mutableStateOf(false) }
    currentPlayInfo?.let {
        PlayerCardContent(
            modifier,
            it.songInfo,
            isPlaying,
            if (duration <= 0) 0f else position / duration.toFloat(),
            isShowBottomSheet,
            { isShowBottomSheet = true },
            { isShowBottomSheet = false }
        )
    }
}

@Composable
private fun PlayerCardContent(
    modifier: Modifier,
    songInfo: SongInfo,
    isPlaying: Boolean,
    progress: Float,
    isShowBottomSheet: Boolean,
    onPlayListClick: () -> Unit,
    onDismissRequest: () -> Unit
) {
    Box(modifier = modifier
        .fillMaxWidth()
        .clickable(onClick = {
            LocalNavController.get()?.add(Route.Player)
        })
    ) {
        PlayListSheet(isShowBottomSheet, onDismissRequest)
        Column {
            HorizontalDivider()
            LinearProgressIndicator(
                progress = { progress },
                strokeCap = StrokeCap.Butt,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
            )
            Row {
                AsyncImage(
                    model = songInfo.pic,
                    placeholder = painterResource(R.drawable.ic_thumb_placeholder),
                    error = painterResource(R.drawable.ic_thumb_placeholder),
                    contentDescription = stringResource(R.string.song_cover),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .align(Alignment.CenterVertically)
                )
                Column(modifier = Modifier
                    .padding(vertical = 4.dp, horizontal = 6.dp)
                    .weight(1f)) {
                    Text(
                        text = songInfo.name,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = songInfo.artist,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        MusicPlayerController.togglePlayState()
                    },
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) {
                    Icon(
                        painter = painterResource(if (isPlaying) R.drawable.baseline_pause_circle_outline_24 else R.drawable.baseline_play_circle_outline_24),
                        contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                        modifier = Modifier.size(30.dp)
                    )
                }
                IconButton(
                    onClick = onPlayListClick,
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.outline_playlist_play_24),
                        contentDescription = stringResource(R.string.play_list),
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
    }
}