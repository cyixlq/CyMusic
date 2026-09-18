package top.cyixlq.cymusic.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.LyricItem
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.widget.LyricComponent
import top.cyixlq.cymusic.ui.widget.PlayListSheet
import top.cyixlq.cymusic.ui.widget.PlayModeToggleButton
import top.cyixlq.cymusic.utils.LrcParser
import top.cyixlq.cymusic.utils.MusicPlayerController
import top.cyixlq.cymusic.utils.Utils

private val COMPACT_BREAKPOINT = 600.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen() {
    var isDownloadMenuExpanded by remember { mutableStateOf(false) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var isShowBottomSheet by rememberSaveable { mutableStateOf(false) }
    var isControlsExpanded by rememberSaveable { mutableStateOf(false) }
    val currentPlayInfo by MusicPlayerController.currentPlayInfo.collectAsStateWithLifecycle()
    val currentLrc by MusicPlayerController.currentLrc.collectAsStateWithLifecycle()
    val duration by MusicPlayerController.duration.collectAsStateWithLifecycle()
    val isPlaying by MusicPlayerController.isPlaying.collectAsStateWithLifecycle()
    val playMode by MusicPlayerController.playMode.collectAsStateWithLifecycle()
    val progressCallback: (Long) -> Unit = {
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

    val songName = currentPlayInfo?.songInfo?.name
    val artist = currentPlayInfo?.songInfo?.artist
    val pic = currentPlayInfo?.songInfo?.pic
    val downloadItems = currentPlayInfo?.songInfo?.getDownloadItem() ?: emptyList()
    val lyric = LrcParser.parse(currentLrc)

    BoxWithConstraints(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
        val isExpanded = maxWidth >= COMPACT_BREAKPOINT

        if (isExpanded) {
            // ===== 横排：透明悬浮按钮 + 浮动卡片控件 =====
            Box(modifier = Modifier.fillMaxSize().background(color = MaterialTheme.colorScheme.background)) {
                ExpandedContent(
                    modifier = Modifier.fillMaxSize(),
                    pic = pic,
                    songName = songName,
                    artist = artist,
                    lyric = lyric,
                    position = position,
                    onSeekToTime = { MusicPlayerController.seekTo(it) }
                )

                TransparentTopBar(
                    modifier = Modifier.align(Alignment.TopCenter),
                    isDownloadMenuExpanded = isDownloadMenuExpanded,
                    onBack = { LocalNavController.get()?.removeLastOrNull() },
                    onDownloadClick = { isDownloadMenuExpanded = true },
                    downloadItems = downloadItems,
                    onDownloadItemClick = { url ->
                        Utils.startBrowserUrl(url)
                        isDownloadMenuExpanded = false
                    },
                    onDismissDownload = { isDownloadMenuExpanded = false }
                )

                // 浮动卡片控件 — 右下角，展开时滑入+淡入
                AnimatedVisibility(
                    visible = isControlsExpanded,
                    enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 60.dp, bottom = 16.dp)
                ) {
                    FloatingControlCard(
                        playMode = playMode,
                        isPlaying = isPlaying,
                        position = position,
                        duration = duration,
                        onSeek = {
                            isDraggingSlider = true
                            position = it.toLong()
                        },
                        onSeekFinished = {
                            isDraggingSlider = false
                            MusicPlayerController.seekTo(position)
                        },
                        onTogglePlay = { MusicPlayerController.togglePlayState() },
                        onPrev = { MusicPlayerController.skipToPrevious() },
                        onNext = { MusicPlayerController.skipToNext() },
                        onShowPlaylist = { isShowBottomSheet = true },
                        onTogglePlayMode = { MusicPlayerController.togglePlaybackMode() }
                    )
                }

                // 展开/收起FAB — 右下角固定
                FloatingActionButton(
                    onClick = {
                        isControlsExpanded = !isControlsExpanded
                        // 收起卡片时 Slider 被移除，onValueChangeFinished 不会再回调，
                        // 重置拖动标记避免进度回调被永久屏蔽
                        if (!isControlsExpanded) isDraggingSlider = false
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp)
                        .size(40.dp),
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Icon(
                        painter = painterResource(
                            if (isControlsExpanded) R.drawable.ic_chevron_right_24
                            else R.drawable.ic_chevron_left_24
                        ),
                        contentDescription = stringResource(if (isControlsExpanded) R.string.collapse else R.string.expand),
                        modifier = Modifier.size(22.dp)
                    )
                }

                PlayListSheet(isShowBottomSheet) {
                    isShowBottomSheet = false
                }
            }
        } else {
            // ===== 竖排：原始布局，TopAppBar + Scaffold + 直接底部控件 =====
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = songName ?: stringResource(R.string.unknow_song_name),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = artist ?: stringResource(R.string.unknow_song_artists),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 14.sp
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { LocalNavController.get()?.removeLastOrNull() }) {
                                Icon(
                                    painter = painterResource(R.drawable.outline_arrow_back_24),
                                    contentDescription = stringResource(R.string.back)
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = { isDownloadMenuExpanded = true }) {
                                Icon(
                                    painter = painterResource(R.drawable.baseline_download_24),
                                    contentDescription = stringResource(R.string.download)
                                )
                            }
                            DropdownMenu(
                                expanded = isDownloadMenuExpanded,
                                onDismissRequest = { isDownloadMenuExpanded = false }
                            ) {
                                for (downloadItem in downloadItems) {
                                    DropdownMenuItem(
                                        text = { Text(downloadItem.first) },
                                        onClick = {
                                            Utils.startBrowserUrl(downloadItem.second)
                                            isDownloadMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    )
                },
                bottomBar = {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .windowInsetsPadding(NavigationBarDefaults.windowInsets)
                    ) {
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
                                onClick = { MusicPlayerController.togglePlaybackMode() }
                            )
                            IconButton(
                                modifier = Modifier.size(35.dp),
                                onClick = { MusicPlayerController.skipToPrevious() }
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.previous),
                                    contentDescription = stringResource(R.string.previous),
                                    modifier = Modifier.size(35.dp)
                                )
                            }
                            IconButton(
                                modifier = Modifier.size(50.dp),
                                onClick = { MusicPlayerController.togglePlayState() }
                            ) {
                                Icon(
                                    painter = painterResource(if (isPlaying) R.drawable.ic_pause_circle_fill else R.drawable.ic_play_circle_fill),
                                    contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                                    modifier = Modifier.size(50.dp)
                                )
                            }
                            IconButton(
                                modifier = Modifier.size(35.dp),
                                onClick = { MusicPlayerController.skipToNext() }
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.next),
                                    contentDescription = stringResource(R.string.next),
                                    modifier = Modifier.size(35.dp)
                                )
                            }
                            IconButton(
                                modifier = Modifier.size(35.dp),
                                onClick = { isShowBottomSheet = true }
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
                CompactContent(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    pic = pic,
                    lyric = lyric,
                    position = position,
                    onSeekToTime = { MusicPlayerController.seekTo(it) }
                )
                PlayListSheet(isShowBottomSheet) {
                    isShowBottomSheet = false
                }
            }
        }
    }
}

@Composable
private fun TransparentTopBar(
    modifier: Modifier = Modifier,
    isDownloadMenuExpanded: Boolean,
    onBack: () -> Unit,
    onDownloadClick: () -> Unit,
    downloadItems: List<Pair<String, String>>,
    onDownloadItemClick: (String) -> Unit,
    onDismissDownload: () -> Unit
) {
    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleIconButton(
                iconRes = R.drawable.outline_arrow_back_24,
                contentDesc = stringResource(R.string.back),
                onClick = onBack
            )
            Box {
                CircleIconButton(
                    iconRes = R.drawable.baseline_download_24,
                    contentDesc = stringResource(R.string.download),
                    onClick = onDownloadClick
                )
                DropdownMenu(
                    expanded = isDownloadMenuExpanded,
                    onDismissRequest = onDismissDownload
                ) {
                    for (downloadItem in downloadItems) {
                        DropdownMenuItem(
                            text = { Text(downloadItem.first) },
                            onClick = { onDownloadItemClick(downloadItem.second) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CircleIconButton(
    iconRes: Int,
    contentDesc: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.3f))
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDesc,
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
internal fun FloatingControlCard(
    playMode: Int,
    isPlaying: Boolean,
    position: Long,
    duration: Long,
    onSeek: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onShowPlaylist: () -> Unit,
    onTogglePlayMode: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 8.dp,
        tonalElevation = 4.dp,
        modifier = Modifier.wrapContentWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            // 与竖排一致的标准 Slider，时间文本分列进度条两端
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = Utils.formatMusicTime(position), fontSize = 12.sp)
                Slider(
                    value = position.toFloat(),
                    onValueChange = onSeek,
                    valueRange = 0f..duration.toFloat(),
                    onValueChangeFinished = onSeekFinished,
                    enabled = true,
                    modifier = Modifier.weight(1f)
                )
                Text(text = Utils.formatMusicTime(duration), fontSize = 12.sp)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            ) {
                Spacer(modifier = Modifier.weight(1f))
                PlayModeToggleButton(
                    modifier = Modifier.size(35.dp),
                    mode = playMode,
                    onClick = onTogglePlayMode
                )
                IconButton(
                    modifier = Modifier.size(35.dp),
                    onClick = onPrev
                ) {
                    Icon(
                        painter = painterResource(R.drawable.previous),
                        contentDescription = stringResource(R.string.previous),
                        modifier = Modifier.size(30.dp)
                    )
                }
                IconButton(
                    modifier = Modifier.size(50.dp),
                    onClick = onTogglePlay
                ) {
                    Icon(
                        painter = painterResource(if (isPlaying) R.drawable.ic_pause_circle_fill else R.drawable.ic_play_circle_fill),
                        contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                        modifier = Modifier.size(50.dp)
                    )
                }
                IconButton(
                    modifier = Modifier.size(35.dp),
                    onClick = onNext
                ) {
                    Icon(
                        painter = painterResource(R.drawable.next),
                        contentDescription = stringResource(R.string.next),
                        modifier = Modifier.size(30.dp)
                    )
                }
                IconButton(
                    modifier = Modifier.size(35.dp),
                    onClick = onShowPlaylist
                ) {
                    Icon(
                        painter = painterResource(R.drawable.outline_playlist_play_24),
                        contentDescription = stringResource(R.string.play_list),
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun AlbumArt(
    pic: String?,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 140.dp
) {
    AsyncImage(
        model = pic,
        placeholder = painterResource(R.drawable.ic_thumb_placeholder),
        error = painterResource(R.drawable.ic_thumb_placeholder),
        contentDescription = stringResource(R.string.song_cover),
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(RoundedCornerShape(10.dp))
    )
}

@Composable
private fun CompactContent(
    modifier: Modifier,
    pic: String?,
    lyric: List<LyricItem>,
    position: Long,
    onSeekToTime: (Long) -> Unit
) {
    Column(modifier = modifier) {
        Spacer(modifier = Modifier.size(10.dp))
        Box(modifier = Modifier.padding(start = 24.dp)) {
            AlbumArt(pic = pic, size = 140.dp)
        }
        Spacer(modifier = Modifier.size(8.dp))
        LyricComponent(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            lyric = lyric,
            currentTime = position,
            onSeekToTime = onSeekToTime
        )
    }
}

@Composable
private fun ExpandedContent(
    modifier: Modifier,
    pic: String?,
    songName: String?,
    artist: String?,
    lyric: List<LyricItem>,
    position: Long,
    onSeekToTime: (Long) -> Unit
) {
    Row(modifier = modifier) {
        Column(
            modifier = Modifier.weight(0.4f).fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AlbumArt(pic = pic, size = 200.dp)
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = songName ?: stringResource(R.string.unknow_song_name),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                fontSize = 20.sp,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            Text(
                text = artist ?: stringResource(R.string.unknow_song_artists),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
        LyricComponent(
            modifier = Modifier.weight(0.6f).fillMaxHeight(),
            lyric = lyric,
            currentTime = position,
            onSeekToTime = onSeekToTime
        )
    }
}
