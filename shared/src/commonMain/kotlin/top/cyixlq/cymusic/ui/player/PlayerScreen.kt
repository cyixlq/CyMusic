package top.cyixlq.cymusic.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.model.bean.LyricItem
import top.cyixlq.cymusic.model.bean.isLocalFile
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.back
import top.cyixlq.cymusic.resources.baseline_add_circle_outline_24
import top.cyixlq.cymusic.resources.baseline_download_24
import top.cyixlq.cymusic.resources.batch_add_to_playlist
import top.cyixlq.cymusic.resources.comments
import top.cyixlq.cymusic.resources.download
import top.cyixlq.cymusic.resources.ic_comment_24
import top.cyixlq.cymusic.resources.ic_pause_circle_fill
import top.cyixlq.cymusic.resources.ic_play_circle_fill
import top.cyixlq.cymusic.resources.next
import top.cyixlq.cymusic.resources.outline_arrow_back_24
import top.cyixlq.cymusic.resources.outline_queue_music_24
import top.cyixlq.cymusic.resources.pause
import top.cyixlq.cymusic.resources.play
import top.cyixlq.cymusic.resources.play_list
import top.cyixlq.cymusic.resources.previous
import top.cyixlq.cymusic.resources.unknow_song_artists
import top.cyixlq.cymusic.resources.unknow_song_name
import top.cyixlq.cymusic.ui.AlbumArt
import top.cyixlq.cymusic.ui.ArtworkPalette
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.LocalPlayerPlatform
import top.cyixlq.cymusic.ui.LocalSongActionHost
import top.cyixlq.cymusic.ui.contrastingColor
import top.cyixlq.cymusic.ui.darkenForWhiteContent
import top.cyixlq.cymusic.ui.util.formatDurationTime
import top.cyixlq.cymusic.ui.util.formatMusicTime
import top.cyixlq.cymusic.ui.widget.LyricComponent
import top.cyixlq.cymusic.ui.widget.PlayListSheet
import top.cyixlq.cymusic.ui.widget.PlayModeToggleButton
import top.cyixlq.cymusic.utils.LrcParser
import kotlin.time.Duration.Companion.milliseconds

private val COMPACT_BREAKPOINT = 600.dp

@Composable
fun PlayerScreen() {
    val playerPlatform = LocalPlayerPlatform.current
    val songActionHost = LocalSongActionHost.current
    val isLandscape = playerPlatform.isLandscape()
    playerPlatform.ImmersiveEffect(isLandscape)

    var isDraggingSlider by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var isShowBottomSheet by rememberSaveable { mutableStateOf(false) }
    var showCommentSheet by rememberSaveable { mutableStateOf(false) }
    var showDownloadSheet by rememberSaveable { mutableStateOf(false) }
    // 横屏顶部控件：进入时默认展示，3 秒后自动隐藏；点一下画面可再唤出。
    var areTopControlsVisible by rememberSaveable { mutableStateOf(true) }
    val playbackUi = LocalPlaybackUi.current
    val playbackState by playbackUi.state.collectAsStateWithLifecycle()
    val currentPlayInfo = playbackState.currentPlayInfo
    val currentLrc = playbackState.currentLrc
    val duration = playbackState.duration
    val isPlaying = playbackState.isPlaying
    val playMode = playbackState.playMode
    val currentSong = currentPlayInfo?.song
    // 下载入口的两个条件：渠道允许下载，且当前这首不是设备上的本地文件。
    // 本地歌（扫描出来的，或已下载带 localUri 的）已经在设备上，再给下载按钮没有意义（§5.8）。
    val canDownload = LocalCapabilities.current.downloadsEnabled && currentSong?.isLocalFile != true

    LaunchedEffect(playbackState.position, isDraggingSlider) {
        if (!isDraggingSlider) position = playbackState.position
    }

    LaunchedEffect(currentPlayInfo) {
        if (currentPlayInfo == null) {
            LocalNavController.get()?.remove(Route.Player)
        }
    }

    val songName = currentPlayInfo?.song?.name
    val artist = currentPlayInfo?.song?.artist
    val pic = currentPlayInfo?.song?.cover
    val lyric = remember(currentLrc) { LrcParser.parse(currentLrc) }
    var artworkPalette by remember { mutableStateOf<ArtworkPalette?>(null) }
    val artworkColorScope = rememberCoroutineScope()
    val onArtworkPalette: (ArtworkPalette) -> Unit = { palette ->
        artworkColorScope.launch { artworkPalette = palette }
    }
    val fallbackBackground = MaterialTheme.colorScheme.background
    val fallbackSurfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val fallbackBackgroundColors = remember(fallbackBackground, fallbackSurfaceVariant) {
        listOf(
            darkenForWhiteContent(fallbackBackground),
            darkenForWhiteContent(fallbackSurfaceVariant)
        )
    }
    val targetBackgroundColors = artworkPalette?.backgroundColors ?: fallbackBackgroundColors
    val backgroundStartColor by animateColorAsState(
        targetValue = targetBackgroundColors[0],
        animationSpec = tween(durationMillis = 900),
        label = "playerBackgroundStart"
    )
    val backgroundEndColor by animateColorAsState(
        targetValue = targetBackgroundColors[1],
        animationSpec = tween(durationMillis = 900),
        label = "playerBackgroundEnd"
    )
    val backgroundColors = listOf(backgroundStartColor, backgroundEndColor)
    val targetLyricColor = contrastingColor(
        artworkPalette?.lyricColor ?: MaterialTheme.colorScheme.primary,
        targetBackgroundColors
    )
    val lyricHighlightColor by animateColorAsState(
        targetValue = targetLyricColor,
        animationSpec = tween(durationMillis = 900),
        label = "playerLyricHighlight"
    )
    val toggleTopControls = {
        areTopControlsVisible = !areTopControlsVisible
    }
    // 顶部控件展示 3 秒后自动隐藏。`areTopControlsVisible` 变化就重新计时，
    // 用户点出控件时能重新看到完整的 3 秒。
    LaunchedEffect(areTopControlsVisible) {
        if (areTopControlsVisible) {
            delay(3_000.milliseconds)
            areTopControlsVisible = false
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= COMPACT_BREAKPOINT

        if (isExpanded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(colors = backgroundColors)
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = toggleTopControls
                    )
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    ExpandedContent(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp, vertical = 16.dp),
                        pic = pic,
                        songName = songName,
                        artist = artist,
                        lyric = lyric,
                        position = position,
                        onSeekToTime = { playbackUi.seekTo(it) },
                        onArtworkPalette = onArtworkPalette,
                        lyricHighlightColor = lyricHighlightColor,
                        onAddToPlaylist = {
                            currentSong?.let { top.cyixlq.cymusic.ui.mylist.openAddToPlaylist(listOf(it)) }
                        },
                        onComment = { if (currentSong != null) showCommentSheet = true },
                    )
                    ExpandedPlaybackControls(
                        isPlaying = isPlaying,
                        position = position,
                        duration = duration,
                        playMode = playMode,
                        onSeek = {
                            isDraggingSlider = true
                            position = it.toLong()
                        },
                        onSeekFinished = {
                            isDraggingSlider = false
                            playbackUi.seekTo(position)
                        },
                        onTogglePlay = { playbackUi.togglePlayState() },
                        onPrev = { playbackUi.skipToPrevious() },
                        onNext = { playbackUi.skipToNext() },
                        onShowPlaylist = { isShowBottomSheet = true },
                        onTogglePlayMode = { playbackUi.togglePlaybackMode() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, bottom = 12.dp)
                    )
                }

                AnimatedVisibility(
                    visible = areTopControlsVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    TransparentTopBar(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        onBack = { LocalNavController.get()?.removeLastOrNull() },
                        onDownload = { if (currentSong != null) showDownloadSheet = true },
                        showDownload = canDownload,
                    )
                }

                PlayListSheet(isShowBottomSheet) {
                    isShowBottomSheet = false
                }
                // 评论弹层在两种布局下都要能弹出：横排原先没有这一处，横排「评论」按钮
                // 点了只改状态、不展示任何东西。按钮挪到进度条上方后这个漏洞会直接暴露，一并补上。
                if (showCommentSheet && currentSong != null) {
                    top.cyixlq.cymusic.ui.comment.CommentSheet(
                        song = currentSong,
                        onDismiss = { showCommentSheet = false },
                    )
                }
            }
        } else {
            // ===== 竖排：原始布局，TopAppBar + Scaffold + 直接底部控件 =====
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(colors = backgroundColors)),
                containerColor = Color.Transparent,
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            navigationIconContentColor = Color.White,
                            titleContentColor = Color.White,
                            actionIconContentColor = Color.White
                        ),
                        title = {
                            Column {
                                Text(
                                    text = songName ?: stringResource(Res.string.unknow_song_name),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = artist ?: stringResource(Res.string.unknow_song_artists),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 14.sp
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { LocalNavController.get()?.removeLastOrNull() }) {
                                Icon(
                                    painter = painterResource(Res.drawable.outline_arrow_back_24),
                                    contentDescription = stringResource(Res.string.back)
                                )
                            }
                        },
                        actions = {
                            if (canDownload) {
                                IconButton(onClick = { if (currentSong != null) showDownloadSheet = true }) {
                                    Icon(
                                        painter = painterResource(Res.drawable.baseline_download_24),
                                        contentDescription = stringResource(Res.string.download)
                                    )
                                }
                            }
                        }
                    )
                },
                bottomBar = {
                    CompositionLocalProvider(LocalContentColor provides Color.White) {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .windowInsetsPadding(NavigationBarDefaults.windowInsets)
                        ) {
                            // 收藏与评论放在进度条上方，分别对齐进度条左右端（需求 4）。
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    modifier = Modifier.size(28.dp),
                                    onClick = {
                                        currentSong?.let { top.cyixlq.cymusic.ui.mylist.openAddToPlaylist(listOf(it)) }
                                    }
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.baseline_add_circle_outline_24),
                                        contentDescription = stringResource(Res.string.batch_add_to_playlist),
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                IconButton(
                                    modifier = Modifier.size(28.dp),
                                    onClick = { if (currentSong != null) showCommentSheet = true }
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_comment_24),
                                        contentDescription = stringResource(Res.string.comments),
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Slider(
                                value = position.toFloat(),
                                onValueChange = {
                                    isDraggingSlider = true
                                    position = it.toLong()
                                },
                                // 时长未知时（流媒体还没解析出来）用 1f 兜底：
                                // `0f..0f` 是非法区间，进度条会画满或抛异常。
                                valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                                onValueChangeFinished = {
                                    isDraggingSlider = false
                                    playbackUi.seekTo(position)
                                },
                                enabled = duration > 0L,
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color.White,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                                )
                            )
                            Row {
                                Text(text = formatMusicTime(position), fontSize = 12.sp)
                                Spacer(modifier = Modifier.weight(1f))
                                Text(text = formatDurationTime(duration), fontSize = 12.sp)
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.SpaceAround,
                                itemVerticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                PlayModeToggleButton(
                                    modifier = Modifier.size(35.dp),
                                    mode = playMode,
                                    onClick = { playbackUi.togglePlaybackMode() }
                                )
                                IconButton(
                                    modifier = Modifier.size(35.dp),
                                    onClick = { playbackUi.skipToPrevious() }
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.previous),
                                        contentDescription = stringResource(Res.string.previous),
                                        modifier = Modifier.size(35.dp)
                                    )
                                }
                                IconButton(
                                    modifier = Modifier.size(50.dp),
                                    onClick = { playbackUi.togglePlayState() }
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            if (isPlaying) Res.drawable.ic_pause_circle_fill
                                            else Res.drawable.ic_play_circle_fill
                                        ),
                                        contentDescription = stringResource(
                                            if (isPlaying) Res.string.pause else Res.string.play
                                        ),
                                        modifier = Modifier.size(50.dp)
                                    )
                                }
                                IconButton(
                                    modifier = Modifier.size(35.dp),
                                    onClick = { playbackUi.skipToNext() }
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.next),
                                        contentDescription = stringResource(Res.string.next),
                                        modifier = Modifier.size(35.dp)
                                    )
                                }
                                IconButton(
                                    modifier = Modifier.size(35.dp),
                                    onClick = { isShowBottomSheet = true }
                                ) {
                                    Icon(
                                        painter = painterResource(Res.drawable.outline_queue_music_24),
                                        contentDescription = stringResource(Res.string.play_list),
                                        modifier = Modifier.size(35.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }
                }
            ) { innerPadding ->
                CompactContent(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    pic = pic,
                    lyric = lyric,
                    position = position,
                    onSeekToTime = { playbackUi.seekTo(it) },
                    onArtworkPalette = onArtworkPalette,
                    lyricHighlightColor = lyricHighlightColor
                )
                PlayListSheet(isShowBottomSheet) {
                    isShowBottomSheet = false
                }
                if (showCommentSheet && currentSong != null) {
                    top.cyixlq.cymusic.ui.comment.CommentSheet(
                        song = currentSong,
                        onDismiss = { showCommentSheet = false },
                    )
                }
            }
        }
        if (showDownloadSheet && currentSong != null) {
            songActionHost.DownloadSheet(
                song = currentSong,
                onDismiss = { showDownloadSheet = false },
            )
        }
    }
}

@Composable
fun ExpandedPlaybackControls(
    isPlaying: Boolean,
    position: Long,
    duration: Long,
    playMode: Int,
    onSeek: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onShowPlaylist: () -> Unit,
    onTogglePlayMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Slider(
                value = position.toFloat().coerceIn(0f, duration.coerceAtLeast(1L).toFloat()),
                onValueChange = onSeek,
                valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                onValueChangeFinished = onSeekFinished,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                ),
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${formatMusicTime(position)}/${formatDurationTime(duration)}",
                modifier = Modifier.width(120.dp),
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 16.sp,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                PlayModeToggleButton(
                    modifier = Modifier.size(38.dp),
                    mode = playMode,
                    onClick = onTogglePlayMode
                )
            }
            IconButton(modifier = Modifier.size(42.dp), onClick = onPrev) {
                Icon(
                    painter = painterResource(Res.drawable.previous),
                    contentDescription = stringResource(Res.string.previous),
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
            IconButton(modifier = Modifier.size(54.dp), onClick = onTogglePlay) {
                Icon(
                    painter = painterResource(
                        if (isPlaying) Res.drawable.ic_pause_circle_fill
                        else Res.drawable.ic_play_circle_fill
                    ),
                    contentDescription = stringResource(
                        if (isPlaying) Res.string.pause else Res.string.play
                    ),
                    tint = Color.White,
                    modifier = Modifier.size(48.dp)
                )
            }
            IconButton(modifier = Modifier.size(42.dp), onClick = onNext) {
                Icon(
                    painter = painterResource(Res.drawable.next),
                    contentDescription = stringResource(Res.string.next),
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
            IconButton(modifier = Modifier.size(42.dp), onClick = onShowPlaylist) {
                Icon(
                    painter = painterResource(Res.drawable.outline_queue_music_24),
                    contentDescription = stringResource(Res.string.play_list),
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

/**
 * 横屏悬浮顶栏：只放「返回」和「下载」。
 *
 * 「加入歌单」「评论」已移到 [ExpandedPlaybackControls] 的进度条上方（§5.9），
 * 与竖排布局保持一致——这两个动作和播放进度是同一组操作，分居进度条两端更顺手。
 */
@Composable
private fun TransparentTopBar(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onDownload: () -> Unit,
    showDownload: Boolean = LocalCapabilities.current.downloadsEnabled,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleIconButton(
                icon = Res.drawable.outline_arrow_back_24,
                contentDesc = stringResource(Res.string.back),
                onClick = onBack
            )
            // 下载入口：渠道关闭或当前是本地歌时都不展示（§5.8）。
            if (showDownload) {
                CircleIconButton(
                    icon = Res.drawable.baseline_download_24,
                    contentDesc = stringResource(Res.string.download),
                    onClick = onDownload
                )
            }
        }
    }
}

@Composable
private fun CircleIconButton(
    icon: DrawableResource,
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
            painter = painterResource(icon),
            contentDescription = contentDesc,
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
fun FloatingControlCard(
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
                Text(text = formatMusicTime(position), fontSize = 12.sp)
                Slider(
                    value = position.toFloat(),
                    onValueChange = onSeek,
                    // 同上方：`0f..0f` 非法，时长未知时用 1f 兜底并禁用拖动。
                    valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                    onValueChangeFinished = onSeekFinished,
                    enabled = duration > 0L,
                    modifier = Modifier.weight(1f)
                )
                Text(text = formatDurationTime(duration), fontSize = 12.sp)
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
                        painter = painterResource(Res.drawable.previous),
                        contentDescription = stringResource(Res.string.previous),
                        modifier = Modifier.size(30.dp)
                    )
                }
                IconButton(
                    modifier = Modifier.size(50.dp),
                    onClick = onTogglePlay
                ) {
                    Icon(
                        painter = painterResource(
                            if (isPlaying) Res.drawable.ic_pause_circle_fill
                            else Res.drawable.ic_play_circle_fill
                        ),
                        contentDescription = stringResource(
                            if (isPlaying) Res.string.pause else Res.string.play
                        ),
                        modifier = Modifier.size(50.dp)
                    )
                }
                IconButton(
                    modifier = Modifier.size(35.dp),
                    onClick = onNext
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.next),
                        contentDescription = stringResource(Res.string.next),
                        modifier = Modifier.size(30.dp)
                    )
                }
                IconButton(
                    modifier = Modifier.size(35.dp),
                    onClick = onShowPlaylist
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.outline_queue_music_24),
                        contentDescription = stringResource(Res.string.play_list),
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CompactContent(
    modifier: Modifier,
    pic: String?,
    lyric: List<LyricItem>,
    position: Long,
    onSeekToTime: (Long) -> Unit,
    onArtworkPalette: (ArtworkPalette) -> Unit,
    lyricHighlightColor: Color
) {
    Column(modifier = modifier) {
        Spacer(modifier = Modifier.size(10.dp))
        Box(modifier = Modifier.padding(start = 24.dp)) {
            AlbumArt(pic = pic, size = 140.dp, onPalette = onArtworkPalette)
        }
        Spacer(modifier = Modifier.size(8.dp))
        LyricComponent(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            lyric = lyric,
            currentTime = position,
            onSeekToTime = onSeekToTime,
            selectedTextColor = lyricHighlightColor,
            unselectedTextColor = Color.White.copy(alpha = 0.62f),
            selectedTranslationColor = lyricHighlightColor.copy(alpha = 0.78f),
            unselectedTranslationColor = Color.White.copy(alpha = 0.42f),
            emptyTextColor = Color.White.copy(alpha = 0.7f),
            indicatorColor = Color.White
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
    onSeekToTime: (Long) -> Unit,
    onArtworkPalette: (ArtworkPalette) -> Unit,
    lyricHighlightColor: Color,
    onAddToPlaylist: () -> Unit,
    onComment: () -> Unit,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        BoxWithConstraints(
            modifier = Modifier.weight(0.43f).fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            val coverSize = minOf(maxHeight * 0.82f, maxWidth * 0.82f, 340.dp)
                .coerceAtLeast(120.dp)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                AlbumArt(pic = pic, size = coverSize, onPalette = onArtworkPalette)
                Spacer(modifier = Modifier.height(EXPANDED_COVER_ACTION_GAP))
                // 「加入歌单 / 评论」放在封面**正下方**，分别与封面左右边缘对齐。
                //
                // 用 `width(coverSize)` 而不是 `fillMaxWidth()`：封面在这个区域里是
                // 居中的、宽度由 `coverSize` 决定；撑满整列会让按钮跑到这一列的两端，
                // 与封面的左右边缘错开（需求 11）。
                Row(
                    modifier = Modifier.background(
                        color = Color.Black.copy(alpha = 0.3F),
                        shape = RoundedCornerShape(12.dp)
                    ).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        modifier = Modifier.size(28.dp),
                        onClick = onAddToPlaylist,
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.baseline_add_circle_outline_24),
                            contentDescription = stringResource(Res.string.batch_add_to_playlist),
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    IconButton(
                        modifier = Modifier.size(28.dp),
                        onClick = onComment,
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_comment_24),
                            contentDescription = stringResource(Res.string.comments),
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
        Column(
            modifier = Modifier
                .weight(0.57f)
                .fillMaxHeight()
                .padding(start = 24.dp, top = 28.dp),
            verticalArrangement = Arrangement.Top
        ) {
            Text(
                text = "${songName ?: stringResource(Res.string.unknow_song_name)} — ${artist ?: stringResource(Res.string.unknow_song_artists)}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = Color.White,
                fontSize = 26.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            LyricComponent(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                lyric = lyric,
                currentTime = position,
                onSeekToTime = onSeekToTime,
                selectedTextColor = lyricHighlightColor,
                unselectedTextColor = Color.White.copy(alpha = 0.52f),
                selectedTranslationColor = lyricHighlightColor.copy(alpha = 0.78f),
                unselectedTranslationColor = Color.White.copy(alpha = 0.34f),
                emptyTextColor = Color.White.copy(alpha = 0.6f),
                indicatorColor = Color.White
            )
        }
    }
}

/**
 * 大屏播放页里封面与「加入歌单 / 评论」那一行之间的间距。
 *
 * 两个按钮与封面同宽（`width(coverSize)`），因此这个间距就是封面底边到按钮的
 * 视觉呼吸空间；太小会显得挤在封面上，太大又会让按钮脱离封面。
 */
private val EXPANDED_COVER_ACTION_GAP = 12.dp
