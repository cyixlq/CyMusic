package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.ic_thumb_placeholder
import top.cyixlq.cymusic.resources.playlist_song_count

/**
 * 歌单 / 榜单详情的折叠封面头部（Material 3 折叠标题栏的封面形式）。
 *
 * 满宽 CenterCrop 封面作背景，名称与副标题叠在封面底部渐变遮罩上；
 * 高度随 [collapsedFraction] 从展开高度收缩到工具栏高度，收起后由工具栏显示标题。
 */
@Composable
fun CollapsingCoverHeader(
    cover: String?,
    title: String,
    collapsedFraction: Float,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    songCount: Int? = null,
    description: String? = null,
) {
    val collapsedHeight: Dp = 112.dp
    val fraction = collapsedFraction.coerceIn(0f, 1f)
    val infoAlpha = (1f - fraction * 2f).coerceIn(0f, 1f)

    // 展开高度按可用宽度算。原实现读 LocalConfiguration.screenWidthDp，那是 Android 专有 API；
    // 头部在所有调用点都是满宽列表项，maxWidth 与屏幕宽度一致。
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)),
    ) {
        val headerHeight = lerp(maxWidth * 0.78f, collapsedHeight, fraction)
        Box(modifier = Modifier.fillMaxWidth().height(headerHeight)) {
            AsyncImage(
                model = cover,
                placeholder = painterResource(Res.drawable.ic_thumb_placeholder),
                error = painterResource(Res.drawable.ic_thumb_placeholder),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .graphicsLayer { alpha = infoAlpha },
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    subtitle?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    songCount?.let {
                        Text(
                            text = stringResource(Res.string.playlist_song_count, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
                description?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
