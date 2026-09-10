package top.cyixlq.cymusic.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.widget.LyricComponent
import top.cyixlq.cymusic.ui.widget.LyricsUI
import top.cyixlq.cymusic.ui.widget.PlayListSheet
import top.cyixlq.cymusic.ui.widget.PlayModeToggleButton
import top.cyixlq.cymusic.utils.LrcParser
import top.cyixlq.cymusic.utils.MusicPlayerController
import top.cyixlq.cymusic.utils.Utils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen() {
    var isExpand by remember { mutableStateOf(false) }
    var isDraggingSlider by remember { mutableStateOf(false) } // 是否正在拖动Slider
    var position by remember { mutableLongStateOf(0L) } // Slider当前值
    var isShowBottomSheet by rememberSaveable { mutableStateOf(false) }
    val currentPlayInfo by MusicPlayerController.currentPlayInfo.collectAsStateWithLifecycle()
    val currentLrc by MusicPlayerController.currentLrc.collectAsStateWithLifecycle()
    val duration by MusicPlayerController.duration.collectAsStateWithLifecycle()
    val isPlaying by MusicPlayerController.isPlaying.collectAsStateWithLifecycle()
    val playMode by MusicPlayerController.playMode.collectAsStateWithLifecycle()
    val progressCallback: (Long) -> Unit  = {
        if (!isDraggingSlider && isPlaying) {
            position = it
        }
    }
    MusicPlayerController.addProgressUpdateCallback(progressCallback)

    LaunchedEffect(currentPlayInfo) {
        if (currentPlayInfo == null) {
            LocalNavController.get()?.remove(Route.Player)
        }
    }
    DisposableEffect(key1 = Unit) {
        onDispose {
            MusicPlayerController.removeProgressUpdateCallback(progressCallback)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = currentPlayInfo?.songInfo?.name ?: stringResource(R.string.unknow_song_name),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = currentPlayInfo?.songInfo?.artist ?: stringResource(R.string.unknow_song_artists),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 14.sp
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = { LocalNavController.get()?.removeLastOrNull() }
                    ) {
                        Icon(painter = painterResource(R.drawable.outline_arrow_back_24), contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            isExpand = true
                        }
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.baseline_download_24),
                            contentDescription = stringResource(R.string.download)
                        )
                    }
                    DropdownMenu(
                        expanded = isExpand,
                        onDismissRequest = {
                            isExpand = false
                        }
                    ) {
                        val downloadItems = currentPlayInfo?.songInfo?.getDownloadItem() ?: emptyList()
                        for (downloadItem in downloadItems) {
                            DropdownMenuItem(
                                text = {
                                    Text(downloadItem.first)
                                },
                                onClick = {
                                    Utils.startBrowserUrl(downloadItem.second)
                                    isExpand = false
                                }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column(modifier = Modifier.padding(horizontal = 12.dp).windowInsetsPadding(NavigationBarDefaults.windowInsets)) {
                Slider(
                    value = position.toFloat(),
                    onValueChange = {
                        isDraggingSlider = true
                        position = it.toLong()
                    },
                    valueRange = 0f..duration.toFloat(),
                    onValueChangeFinished = {
                        isDraggingSlider = false
                        MusicPlayerController.seekTo(position)
                    },
                    enabled = true
                )
                Row {
                    Text(text = Utils.formatMusicTime(position), fontSize = 12.sp)
                    Spacer(modifier = Modifier.weight(1f))
                    Text(text = Utils.formatMusicTime(duration), fontSize = 12.sp)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.SpaceAround,
                    itemVerticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PlayModeToggleButton(
                        modifier = Modifier.size(35.dp),
                        mode = playMode,
                        onClick = {
                            MusicPlayerController.togglePlaybackMode()
                        }
                    )
                    IconButton(
                        modifier = Modifier.size(35.dp),
                        onClick = {
                            MusicPlayerController.skipToPrevious()
                        }
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.previous),
                            contentDescription = stringResource(R.string.previous),
                            modifier = Modifier.size(35.dp)
                        )
                    }
                    IconButton(
                        modifier = Modifier.size(50.dp),
                        onClick = {
                            MusicPlayerController.togglePlayState()
                        }
                    ) {
                        Icon(
                            painter = painterResource(if (isPlaying) R.drawable.ic_pause_circle_fill else R.drawable.ic_play_circle_fill),
                            contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                            modifier = Modifier.size(50.dp)
                        )
                    }
                    IconButton(
                        modifier = Modifier.size(35.dp),
                        onClick = {
                            MusicPlayerController.skipToNext()
                        }
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.next),
                            contentDescription = stringResource(R.string.next),
                            modifier = Modifier.size(35.dp)
                        )
                    }
                    IconButton(
                        modifier = Modifier.size(35.dp),
                        onClick = {
                            isShowBottomSheet = true
                        }
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.outline_playlist_play_24),
                            contentDescription = stringResource(R.string.play_list),
                            modifier = Modifier.size(35.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            Spacer(modifier = Modifier.size(10.dp))
            Box(
                modifier = Modifier.padding(start = 24.dp)
            ) {
                AsyncImage(
                    model = currentPlayInfo?.songInfo?.pic,
                    placeholder = painterResource(R.drawable.ic_thumb_placeholder),
                    error = painterResource(R.drawable.ic_thumb_placeholder),
                    contentDescription = stringResource(R.string.song_cover),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(140.dp).clip(RoundedCornerShape(10.dp))
                )
            }
            Spacer(modifier = Modifier.size(10.dp))
            LyricComponent(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                lyric = LrcParser.parse(currentLrc),
                currentTime = position,
                onSeekToTime = {
                    MusicPlayerController.seekTo(it)
                }
            )
        }
        PlayListSheet(isShowBottomSheet) {
            isShowBottomSheet = false
        }
    }
}