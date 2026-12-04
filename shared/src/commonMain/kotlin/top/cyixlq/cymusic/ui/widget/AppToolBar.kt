package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.back
import top.cyixlq.cymusic.resources.outline_arrow_back_24

/**
 * 二级页面的统一工具栏（歌单详情、自建歌单、设置、关于）。
 *
 * 标题区已经 `windowInsetsPadding(statusBars)`，因此内容不会顶到状态栏下方；
 * 调用方不要再额外加 top padding，也不要嵌在会重复消费 insets 的 Scaffold 里。
 *
 * [collapsedFraction]：0 完全展开、1 完全收起。歌单详情把它与列表滚动距离关联，
 * 实现 Material 3 折叠标题栏（封面信息上滑收起、标题淡出）的效果。
 */
@Composable
fun AppToolBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    collapsedFraction: Float = 0f,
    /** 为 true 时标题只在收起后出现（折叠标题栏：展开态由封面大图承担标题作用）。 */
    titleOnCollapseOnly: Boolean = false,
    /**
     * 是否显示返回箭头。双窗格（宽屏）下详情页的左侧列表一直可见，
     * 返回箭头既多余又误导，此时传 false。
     */
    showBackButton: Boolean = true,
    actions: @Composable () -> Unit = {},
) {
    // 折叠标题栏：展开时标题透明（让位给封面），滚动后淡入。
    val alpha = if (titleOnCollapseOnly) {
        collapsedFraction.coerceIn(0f, 1f)
    } else {
        (1f - collapsedFraction).coerceIn(0f, 1f)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showBackButton) {
            ToolbarCircleButton(onClick = onBack) {
                Icon(
                    painter = painterResource(Res.drawable.outline_arrow_back_24),
                    contentDescription = stringResource(Res.string.back),
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
                .graphicsLayer { this.alpha = alpha },
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
    }
}

/** 工具栏圆形按钮：半透明深色底，保证封面上也能看清图标。 */
@Composable
fun ToolbarCircleButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .padding(4.dp)
            .size(40.dp)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8F), CircleShape),
        content = content,
    )
}
