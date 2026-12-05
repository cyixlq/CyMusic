package top.cyixlq.cymusic.ui.widget

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.ic_thumb_placeholder
import top.cyixlq.cymusic.resources.playlist_song_count

/**
 * 头部顶部为浮动工具栏预留的高度。
 *
 * 工具栏本身还有 `statusBars` 内边距，这里只留它自己的内容高度（约 52dp）。
 */
private val TOOLBAR_RESERVED_HEIGHT = 56.dp

/** 展开态封面边长。 */
private val EXPANDED_COVER_SIZE = 120.dp

/** 收起态封面边长：还要认得出是一张图，但不再占据首屏。 */
private val COLLAPSED_COVER_SIZE = 48.dp

/**
 * 歌单 / 榜单详情的折叠头部：**左侧方形封面 + 右侧文字信息**。
 *
 * 参考主流音乐 app 的排布（与用户给的两张示意图一致）：封面是方块而不是通栏大图，
 * 标题 / 作者·歌曲数 / 简介竖排在右侧。我们**没有**分享、收藏、评论这类操作，
 * 所以不摆它们——只重排已有元素。
 *
 * 随 [collapsedFraction]（0=展开，1=收起）：
 * - 封面从 [EXPANDED_COVER_SIZE] 收到 [COLLAPSED_COVER_SIZE]（`animateDpAsState` 补间）；
 * - 文字在**前半程**线性淡出，收起后标题由工具栏接管。
 *
 * 旧实现把封面 `ContentScale.Crop` 铺满整栏（1440 宽时高度约 1123dp），
 * 一屏里只有封面、列表完全看不见，这是本次改造的直接原因。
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
    val fraction = collapsedFraction.coerceIn(0f, 1f)
    // 文字先收、封面后收：前半程淡出，后半程只剩封面在缩，视线不会被两处同时运动撕开。
    val infoAlpha = (1f - fraction * 2f).coerceIn(0f, 1f)
    val coverSize by animateDpAsState(
        targetValue = lerp(EXPANDED_COVER_SIZE, COLLAPSED_COVER_SIZE, fraction),
        label = "coverSize",
    )
    val contentColor = MaterialTheme.colorScheme.onBackground
    val metaColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier
            .fillMaxWidth()
            // 顶部让出工具栏高度：工具栏是**浮在内容之上**的（`FloatingToolbarPlayerScaffold`
            // 把它和列表叠在同一层），不给这一截，窄屏下返回箭头会直接压在封面上。
            // 示例图里工具栏在最上面、封面自成一行，就是这个关系。
            .padding(top = TOOLBAR_RESERVED_HEIGHT, start = 16.dp, end = 16.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = cover,
            placeholder = painterResource(Res.drawable.ic_thumb_placeholder),
            error = painterResource(Res.drawable.ic_thumb_placeholder),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(coverSize)
                .clip(RoundedCornerShape(10.dp)),
        )
        // 间距不随文字淡出而收缩：封面不能因为文字看不见就贴到左边缘。
        Spacer(Modifier.size(14.dp))
        // 文字列用 `animateFloatAsState` 平滑淡出，**并且**在完全收起时不参与布局：
        // 只淡透明度的话，标题两行 + 作者 + 简介仍占约 100dp，头部收成 48dp 时
        // 右侧会留一大块空白；一次性 `if` 硬切又会让文字在某一帧突然消失。
        // 两者结合：淡出期间正常占位，淡到 0 后从布局中移除。
        val animatedInfoAlpha by animateFloatAsState(
            targetValue = infoAlpha,
            label = "infoAlpha",
        )
        val showInfo = animatedInfoAlpha > 0.01f
        if (showInfo) Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // alpha 乘在**颜色**上而不是 Modifier.alpha：后者会把排版一起淡出，
            // 收起过程中标题占位突然消失会让右侧内容跟着跳。
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = contentColor.copy(alpha = animatedInfoAlpha),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            MetaRow(
                subtitle = subtitle,
                songCount = songCount,
                alpha = animatedInfoAlpha,
                color = metaColor,
            )
            description?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = metaColor.copy(alpha = animatedInfoAlpha),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 作者与歌曲数一行；两者都为空时整行不组合，标题下方不会留空白。 */
@Composable
private fun MetaRow(
    subtitle: String?,
    songCount: Int?,
    alpha: Float,
    color: Color,
) {
    val author = subtitle?.takeIf { it.isNotBlank() }
    if (author == null && songCount == null) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        author?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = color.copy(alpha = alpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        songCount?.let {
            Text(
                text = stringResource(Res.string.playlist_song_count, it),
                style = MaterialTheme.typography.bodySmall,
                color = color.copy(alpha = alpha),
            )
        }
    }
}

/** 两个 Dp 之间的线性插值；[fraction] 已在调用侧夹到 0..1。 */
private fun lerp(start: Dp, stop: Dp, fraction: Float): Dp =
    Dp(start.value + (stop.value - start.value) * fraction)
