package top.cyixlq.cymusic.ui.widget

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.ic_thumb_placeholder
import top.cyixlq.cymusic.resources.playlist_song_count

/**
 * 头部顶部为浮动工具栏预留的高度（**不含状态栏**）。
 *
 * 实测拆解（见 [AppToolBar]）：`statusBars` 内边距 + Row 上下各 4dp
 * + `ToolbarCircleButton` 的 4dp 外边距 ×2 + 40dp 按钮 = 56dp 的**内容**高度，
 * 状态栏高度是额外叠加的。
 *
 * 因为 `FloatingToolbarPlayerScaffold` 把工具栏与列表叠在同一层、列表从屏幕最顶端
 * 开始绘制，这里必须把状态栏也补进来，否则封面顶部会被工具栏（含状态栏）压住——
 * 就是「返回按键盖在图片上」的直接原因。
 */
private val TOOLBAR_CONTENT_HEIGHT = 56.dp

/** 工具栏与封面之间额外留出的呼吸空间，让封面不被工具栏边缘顶着。 */
private val COVER_TOP_GAP = 12.dp

/** 封面的测试标记：布局测试靠它取封面的屏幕位置。 */
internal const val COLLAPSING_COVER_TEST_TAG = "collapsing_cover"

/** 标题的测试标记：布局测试用它证明「收起过程中标题不做重排」。 */
internal const val COLLAPSING_TITLE_TEST_TAG = "collapsing_title"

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
    // 整个头部做**等比缩放**，锚点固定在左上角。
    //
    // 观感与之前一致（往下滑时头部收起来），但实现上**没有任何控件尺寸变化**：
    // 布局恒定在展开态，只有绘制阶段的 `scale` 在变。这样从根本上消除了重排——
    // 之前 `size(coverSize)` 会改测量宽度，把右侧文字一起推挤，文字位置每帧都在跳。
    val targetScale = lerpScale(EXPANDED_COVER_SIZE, COLLAPSED_COVER_SIZE, fraction)
    val scale by animateFloatAsState(targetValue = targetScale, label = "headerScale")
    val contentColor = MaterialTheme.colorScheme.onBackground
    val metaColor = MaterialTheme.colorScheme.onSurfaceVariant

    // 状态栏高度：工具栏在 `statusBars` 之内绘制，它那一截必须一起让出来。
    // 用 `asPaddingValues()` 现读，而不是写死一个 dp 值——刘海屏 / 挖孔屏 /
    // 平板的系统栏高度差别很大，硬编码在某一类设备上必然对不上。
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Column(
        modifier = modifier
            .fillMaxWidth()
            // 顶部让出「工具栏内容 + 状态栏 + 一点呼吸空间」：
            // 工具栏是**浮在内容之上**的（`FloatingToolbarPlayerScaffold` 把它和列表
            // 叠在同一层），不让出这一截，返回箭头会直接压在封面上。
            .padding(
                top = statusBarTop + TOOLBAR_CONTENT_HEIGHT + COVER_TOP_GAP,
                start = 16.dp,
                end = 16.dp,
            )
            .padding(bottom = 12.dp),
    ) {
        // 缩放层：布局尺寸恒为展开态，`transformOrigin` 钉在左上角，
        // 因此缩小后内容始终贴着左上顶点，不会像居中缩放那样向中间收拢。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(EXPANDED_COVER_SIZE)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(EXPANDED_COVER_SIZE),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = cover,
                    placeholder = painterResource(Res.drawable.ic_thumb_placeholder),
                    error = painterResource(Res.drawable.ic_thumb_placeholder),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(EXPANDED_COVER_SIZE)
                        .clip(RoundedCornerShape(10.dp))
                        // 供布局测试定位封面，验证顶部留白够不够（QA #22）。
                        .testTag(COLLAPSING_COVER_TEST_TAG),
                )
                Spacer(Modifier.size(14.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = contentColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(COLLAPSING_TITLE_TEST_TAG),
                    )
                    MetaRow(
                        subtitle = subtitle,
                        songCount = songCount,
                        alpha = 1f,
                        color = metaColor,
                    )
                    description?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = metaColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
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

/**
 * 由「展开 / 收起两档尺寸」算出当前应达到的缩放比例。
 *
 * 头部整体按这个比例做 `graphicsLayer.scale`，锚点在左上角：
 * 观感是「头部整体收小」，而布局尺寸始终是展开态，不产生任何重排。
 */
private fun lerpScale(expanded: Dp, collapsed: Dp, fraction: Float): Float {
    if (expanded.value <= 0f) return 1f
    val current = expanded.value + (collapsed.value - expanded.value) * fraction
    return (current / expanded.value).coerceIn(0f, 1f)
}
