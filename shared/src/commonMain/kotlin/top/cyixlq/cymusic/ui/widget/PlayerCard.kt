package top.cyixlq.cymusic.ui.widget

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.baseline_pause_circle_outline_24
import top.cyixlq.cymusic.resources.baseline_play_circle_outline_24
import top.cyixlq.cymusic.resources.ic_thumb_placeholder
import top.cyixlq.cymusic.resources.outline_queue_music_24
import top.cyixlq.cymusic.resources.pause
import top.cyixlq.cymusic.resources.play
import top.cyixlq.cymusic.resources.play_list
import top.cyixlq.cymusic.resources.song_cover
import top.cyixlq.cymusic.ui.LocalPlaybackUi

@Composable
fun PlayerCard(backdrop: Backdrop, modifier: Modifier = Modifier) {
    val playbackUi = LocalPlaybackUi.current
    val playbackState by playbackUi.state.collectAsStateWithLifecycle()
    val currentPlayInfo = playbackState.currentPlayInfo
    val isPlaying = playbackState.isPlaying
    val position = playbackState.position
    val duration = playbackState.duration
    var isShowBottomSheet by rememberSaveable { mutableStateOf(false) }
    currentPlayInfo?.let {
        PlayerCardContent(
            modifier = modifier,
            backdrop = backdrop,
            song = it.song,
            isPlaying = isPlaying,
            progress = if (duration <= 0) 0f else position / duration.toFloat(),
            isShowBottomSheet = isShowBottomSheet,
            onPlayListClick = { isShowBottomSheet = true },
            onDismissRequest = { isShowBottomSheet = false }
        )
    }
}

@Composable
private fun PlayerArtworkWithProgress(
    song: Song,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 450),
        label = "playerCardArtworkProgress"
    )
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)
    val progressColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier.size(64.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 2f.dp.toPx()
            val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)

            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )
            drawArc(
                color = progressColor,
                startAngle = -90f,
                sweepAngle = 360f * animatedProgress,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )
        }
        AsyncImage(
            model = song.cover,
            placeholder = painterResource(Res.drawable.ic_thumb_placeholder),
            error = painterResource(Res.drawable.ic_thumb_placeholder),
            contentDescription = stringResource(Res.string.song_cover),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(50.dp)
                .clip(CircleShape)
        )
    }
}

@Composable
private fun PlayerCardContent(
    modifier: Modifier,
    backdrop: Backdrop,
    song: Song,
    isPlaying: Boolean,
    progress: Float,
    isShowBottomSheet: Boolean,
    onPlayListClick: () -> Unit,
    onDismissRequest: () -> Unit
) {
    val playbackUi = LocalPlaybackUi.current
    val shape = remember { RoundedCornerShape(22.dp) }
    // 2.x 起 blur/lens 内部会按平台能力自行降级（见库里的 isRenderEffectSupported），
    // 这里不再判 SDK 版本——那是 Android 专有写法，也进不了 commonMain。
    val supportsBackdropBlur = true
    val supportsLensRefraction = true
    val surfaceColor = MaterialTheme.colorScheme.surface
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val isDarkTheme = isSystemInDarkTheme()
    val surfaceAlpha = when {
        supportsLensRefraction -> if (isDarkTheme) 0.30f else 0.22f
        supportsBackdropBlur -> if (isDarkTheme) 0.38f else 0.28f
        else -> if (isDarkTheme) 0.82f else 0.72f
    }
    val glassSheen = remember(isDarkTheme) {
        if (isDarkTheme) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = 0.12f),
                    0.14f to Color.White.copy(alpha = 0.04f),
                    0.46f to Color.Black.copy(alpha = 0.08f),
                    0.86f to Color.Black.copy(alpha = 0.18f),
                    1f to Color.Black.copy(alpha = 0.28f)
                )
            )
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = 0.48f),
                    0.14f to Color.White.copy(alpha = 0.20f),
                    0.46f to Color.Transparent,
                    0.86f to Color.Transparent,
                    1f to Color.White.copy(alpha = 0.12f)
                )
            )
        }
    }
    val glassBorder = remember(surfaceColor, surfaceVariantColor, isDarkTheme) {
        val topBottomHighlight = if (isDarkTheme) 0.62f else 0.96f
        val middleHighlight = if (isDarkTheme) 0.22f else 0.38f
        val sideTint = if (isDarkTheme) 0.30f else 0.16f
        Brush.verticalGradient(
            colorStops = arrayOf(
                0f to Color.White.copy(alpha = topBottomHighlight),
                0.18f to Color.White.copy(alpha = middleHighlight),
                0.50f to surfaceVariantColor.copy(alpha = sideTint),
                0.82f to Color.White.copy(alpha = middleHighlight),
                1f to Color.White.copy(alpha = topBottomHighlight)
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    if (supportsBackdropBlur) {
                        vibrancy()
                        blur(4f.dp.toPx())
                    }
                    if (supportsLensRefraction) {
                        lens(
                            14f.dp.toPx(),
                            30f.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = false
                        )
                    }
                },
                highlight = {
                    Highlight.Default.copy(alpha = if (isDarkTheme) 0.58f else 0.92f)
                },
                shadow = { Shadow(alpha = 0.24f) },
                innerShadow = { InnerShadow(radius = 7f.dp, alpha = 0.18f) },
                onDrawSurface = {
                    drawRect(surfaceColor.copy(alpha = surfaceAlpha))
                    drawRect(glassSheen)
                }
            )
            .clip(shape)
            .clickable(onClick = {
                LocalNavController.get()?.add(Route.Player)
            })
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(1.dp, glassBorder, shape)
        )

        PlayListSheet(isShowBottomSheet, onDismissRequest)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerArtworkWithProgress(
                song = song,
                progress = progress,
                modifier = Modifier.padding(start = 4.dp, end = 8.dp)
            )
            Column(modifier = Modifier
                .padding(vertical = 4.dp, horizontal = 6.dp)
                .weight(1f)) {
                Text(
                    text = song.name,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.artist,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = {
                    playbackUi.togglePlayState()
                },
                modifier = Modifier.align(Alignment.CenterVertically)
            ) {
                Icon(
                    painter = painterResource(
                        if (isPlaying) {
                            Res.drawable.baseline_pause_circle_outline_24
                        } else {
                            Res.drawable.baseline_play_circle_outline_24
                        }
                    ),
                    contentDescription = stringResource(if (isPlaying) Res.string.pause else Res.string.play),
                    modifier = Modifier.size(30.dp)
                )
            }
            IconButton(
                onClick = onPlayListClick,
                modifier = Modifier.align(Alignment.CenterVertically)
            ) {
                Icon(
                    painter = painterResource(Res.drawable.outline_queue_music_24),
                    contentDescription = stringResource(Res.string.play_list),
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}