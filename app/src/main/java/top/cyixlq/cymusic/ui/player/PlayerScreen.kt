package top.cyixlq.cymusic.ui.player

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.bitmapConfig
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.palette.graphics.Palette
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.LyricItem
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.widget.LyricComponent
import top.cyixlq.cymusic.ui.widget.PlayListSheet
import top.cyixlq.cymusic.ui.widget.PlayModeToggleButton
import top.cyixlq.cymusic.utils.LrcParser
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.utils.Utils

private val COMPACT_BREAKPOINT = 600.dp

private data class ArtworkPalette(
    val backgroundColors: List<Color>,
    val lyricColor: Color
)

private fun extractArtworkPalette(bitmap: Bitmap): ArtworkPalette {
    val palette = Palette.from(bitmap).maximumColorCount(16).generate()
    val dominantColor = palette.dominantSwatch?.rgb
        ?: palette.mutedSwatch?.rgb
        ?: bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
    val secondaryColor = listOf(
        palette.vibrantSwatch,
        palette.lightVibrantSwatch,
        palette.darkVibrantSwatch,
        palette.mutedSwatch,
        palette.lightMutedSwatch,
        palette.darkMutedSwatch
    ).filterNotNull().firstOrNull { it.rgb != dominantColor }?.rgb ?: dominantColor
    val representativeColors = listOf(Color(dominantColor), Color(secondaryColor))

    return ArtworkPalette(
        backgroundColors = representativeColors.map(::darkenForWhiteContent),
        lyricColor = representativeColors.last()
    )
}

private fun darkenForWhiteContent(color: Color): Color {
    val white = Color.White.toArgb()
    val black = Color.Black.toArgb()
    var candidate = color.toArgb()
    var attempts = 0
    while (ColorUtils.calculateContrast(white, candidate) < 4.5 && attempts < 20) {
        candidate = ColorUtils.blendARGB(candidate, black, 0.12f)
        attempts++
    }
    return Color(candidate)
}

private fun contrastingColor(color: Color, backgrounds: List<Color>): Color {
    val colorArgb = color.toArgb()
    fun minimumContrast(foreground: Int) = backgrounds.minOf {
        ColorUtils.calculateContrast(foreground, it.toArgb())
    }
    if (minimumContrast(colorArgb) >= 4.5) return color

    val white = Color.White.toArgb()
    val black = Color.Black.toArgb()
    val target = if (minimumContrast(white) >= minimumContrast(black)) white else black
    for (step in 1..10) {
        val adjustedColor = ColorUtils.blendARGB(colorArgb, target, step / 10f)
        if (minimumContrast(adjustedColor) >= 4.5) return Color(adjustedColor)
    }
    return Color(target)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen() {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val view = LocalView.current
    val window = (view.context as? Activity)?.window
    DisposableEffect(window, isLandscape) {
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousSystemBarsBehavior = insetsController?.systemBarsBehavior
        val previousLightStatusBars = insetsController?.isAppearanceLightStatusBars
        val previousLightNavigationBars = insetsController?.isAppearanceLightNavigationBars
        if (insetsController != null) {
            insetsController.isAppearanceLightStatusBars = false
            insetsController.isAppearanceLightNavigationBars = false
            if (isLandscape) {
                insetsController.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                insetsController.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (isLandscape && insetsController != null) {
                insetsController.show(WindowInsetsCompat.Type.systemBars())
                if (previousSystemBarsBehavior != null) {
                    insetsController.systemBarsBehavior = previousSystemBarsBehavior
                }
            }
            if (insetsController != null) {
                if (previousLightStatusBars != null) {
                    insetsController.isAppearanceLightStatusBars = previousLightStatusBars
                }
                if (previousLightNavigationBars != null) {
                    insetsController.isAppearanceLightNavigationBars = previousLightNavigationBars
                }
            }
        }
    }

    var isDraggingSlider by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var isShowBottomSheet by rememberSaveable { mutableStateOf(false) }
    var showFavoriteSheet by rememberSaveable { mutableStateOf(false) }
    var showCommentSheet by rememberSaveable { mutableStateOf(false) }
    var showDownloadSheet by rememberSaveable { mutableStateOf(false) }
    var areTopControlsVisible by rememberSaveable { mutableStateOf(false) }
    val playbackState by PlaybackRepository.state.collectAsStateWithLifecycle()
    val currentPlayInfo = playbackState.currentPlayInfo
    val currentLrc = playbackState.currentLrc
    val duration = playbackState.duration
    val isPlaying = playbackState.isPlaying
    val playMode = playbackState.playMode
    val currentSong = currentPlayInfo?.song
    val isFavorite by remember(currentSong) {
        if (currentSong == null) {
            kotlinx.coroutines.flow.flowOf(emptySet())
        } else {
            top.cyixlq.cymusic.data.AppContainer.library().observeMembership(currentSong)
        }
    }.collectAsStateWithLifecycle(initialValue = emptySet<Long>())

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
    val onArtworkBitmap: (Bitmap) -> Unit = { bitmap ->
        artworkColorScope.launch {
            artworkPalette = withContext(Dispatchers.Default) {
                extractArtworkPalette(bitmap)
            }
        }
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
                        onSeekToTime = { PlaybackRepository.seekTo(it) },
                        onArtworkBitmap = onArtworkBitmap,
                        lyricHighlightColor = lyricHighlightColor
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
                            PlaybackRepository.seekTo(position)
                        },
                        onTogglePlay = { PlaybackRepository.togglePlayState() },
                        onPrev = { PlaybackRepository.skipToPrevious() },
                        onNext = { PlaybackRepository.skipToNext() },
                        onShowPlaylist = { isShowBottomSheet = true },
                        onTogglePlayMode = { PlaybackRepository.togglePlaybackMode() },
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
                    )
                }

                PlayListSheet(isShowBottomSheet) {
                    isShowBottomSheet = false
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
                            IconButton(onClick = { if (currentSong != null) showDownloadSheet = true }) {
                                Icon(
                                    painter = painterResource(R.drawable.baseline_download_24),
                                    contentDescription = stringResource(R.string.download)
                                )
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
                                    onClick = { if (currentSong != null) showFavoriteSheet = true }
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            if (isFavorite.isNotEmpty()) R.drawable.ic_favorite_24
                                            else R.drawable.ic_favorite_border_24,
                                        ),
                                        contentDescription = stringResource(R.string.favorite_to_playlist),
                                        tint = if (isFavorite.isNotEmpty()) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                IconButton(
                                    modifier = Modifier.size(28.dp),
                                    onClick = { if (currentSong != null) showCommentSheet = true }
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_comment_24),
                                        contentDescription = stringResource(R.string.comments),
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
                                valueRange = 0f..duration.toFloat(),
                                onValueChangeFinished = {
                                    isDraggingSlider = false
                                    PlaybackRepository.seekTo(position)
                                },
                                enabled = true,
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color.White,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                                )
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
                                    onClick = { PlaybackRepository.togglePlaybackMode() }
                                )
                                IconButton(
                                    modifier = Modifier.size(35.dp),
                                    onClick = { PlaybackRepository.skipToPrevious() }
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.previous),
                                        contentDescription = stringResource(R.string.previous),
                                        modifier = Modifier.size(35.dp)
                                    )
                                }
                                IconButton(
                                    modifier = Modifier.size(50.dp),
                                    onClick = { PlaybackRepository.togglePlayState() }
                                ) {
                                    Icon(
                                        painter = painterResource(if (isPlaying) R.drawable.ic_pause_circle_fill else R.drawable.ic_play_circle_fill),
                                        contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                                        modifier = Modifier.size(50.dp)
                                    )
                                }
                                IconButton(
                                    modifier = Modifier.size(35.dp),
                                    onClick = { PlaybackRepository.skipToNext() }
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
                                        painter = painterResource(R.drawable.outline_queue_music_24),
                                        contentDescription = stringResource(R.string.play_list),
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
                    onSeekToTime = { PlaybackRepository.seekTo(it) },
                    onArtworkBitmap = onArtworkBitmap,
                    lyricHighlightColor = lyricHighlightColor
                )
                PlayListSheet(isShowBottomSheet) {
                    isShowBottomSheet = false
                }
                if (showFavoriteSheet && currentSong != null) {
                    top.cyixlq.cymusic.ui.mylist.PlaylistPickerSheet(
                        songs = listOf(currentSong),
                        onDismiss = { showFavoriteSheet = false },
                    )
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
            top.cyixlq.cymusic.ui.download.DownloadQualitySheet(
                song = currentSong,
                onDismiss = { showDownloadSheet = false },
            )
        }
    }
}

@Composable
internal fun ExpandedPlaybackControls(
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
    Row(
        modifier = modifier,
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
            text = "${Utils.formatMusicTime(position)}/${Utils.formatMusicTime(duration)}",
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
                painter = painterResource(R.drawable.previous),
                contentDescription = stringResource(R.string.previous),
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
        }
        IconButton(modifier = Modifier.size(54.dp), onClick = onTogglePlay) {
            Icon(
                painter = painterResource(if (isPlaying) R.drawable.ic_pause_circle_fill else R.drawable.ic_play_circle_fill),
                contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                tint = Color.White,
                modifier = Modifier.size(48.dp)
            )
        }
        IconButton(modifier = Modifier.size(42.dp), onClick = onNext) {
            Icon(
                painter = painterResource(R.drawable.next),
                contentDescription = stringResource(R.string.next),
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
        }
        IconButton(modifier = Modifier.size(42.dp), onClick = onShowPlaylist) {
            Icon(
                painter = painterResource(R.drawable.outline_queue_music_24),
                contentDescription = stringResource(R.string.play_list),
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@Composable
private fun TransparentTopBar(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onDownload: () -> Unit,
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
            CircleIconButton(
                iconRes = R.drawable.baseline_download_24,
                contentDesc = stringResource(R.string.download),
                onClick = onDownload
            )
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
                        painter = painterResource(R.drawable.outline_queue_music_24),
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
    size: androidx.compose.ui.unit.Dp = 140.dp,
    onImageLoaded: (Bitmap) -> Unit = {}
) {
    val context = LocalContext.current
    val imageRequest = remember(pic, context) {
        ImageRequest.Builder(context)
            .data(pic)
            .bitmapConfig(Bitmap.Config.ARGB_8888)
            .memoryCacheKeyExtra("player_artwork_bitmap_config", Bitmap.Config.ARGB_8888.name)
            .build()
    }
    AsyncImage(
        model = imageRequest,
        onSuccess = { state ->
            onImageLoaded(
                state.result.image.toBitmap(64, 64, Bitmap.Config.ARGB_8888)
            )
        },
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
    onSeekToTime: (Long) -> Unit,
    onArtworkBitmap: (Bitmap) -> Unit,
    lyricHighlightColor: Color
) {
    Column(modifier = modifier) {
        Spacer(modifier = Modifier.size(10.dp))
        Box(modifier = Modifier.padding(start = 24.dp)) {
            AlbumArt(pic = pic, size = 140.dp, onImageLoaded = onArtworkBitmap)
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
    onArtworkBitmap: (Bitmap) -> Unit,
    lyricHighlightColor: Color
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        BoxWithConstraints(
            modifier = Modifier.weight(0.43f).fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            val coverSize = minOf(maxHeight * 0.82f, maxWidth * 0.82f, 340.dp)
                .coerceAtLeast(120.dp)
            AlbumArt(pic = pic, size = coverSize, onImageLoaded = onArtworkBitmap)
        }
        Column(
            modifier = Modifier
                .weight(0.57f)
                .fillMaxHeight()
                .padding(start = 24.dp, top = 28.dp),
            verticalArrangement = Arrangement.Top
        ) {
            Text(
                text = "${songName ?: stringResource(R.string.unknow_song_name)} — ${artist ?: stringResource(R.string.unknow_song_artists)}",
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
