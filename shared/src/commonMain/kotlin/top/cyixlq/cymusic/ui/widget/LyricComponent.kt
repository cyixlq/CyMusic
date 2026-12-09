package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.model.bean.LyricItem
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.ic_play_circle_fill
import top.cyixlq.cymusic.resources.no_lyric
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun LyricComponent(
    lyric: List<LyricItem>,
    currentTime: Long,
    modifier: Modifier = Modifier,
    onSeekToTime: (Long) -> Unit = {},
    selectedTextColor: Color = Color.Black,
    unselectedTextColor: Color = Color.Gray,
    selectedTranslationColor: Color = Color.Black.copy(alpha = 0.6f),
    unselectedTranslationColor: Color = Color.LightGray,
    emptyTextColor: Color = Color.Gray,
    indicatorColor: Color = Color.Black
) {
    if (lyric.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(text = stringResource(Res.string.no_lyric), color = emptyTextColor)
        }
        return
    }

    val listState = rememberLazyListState()
    val density = LocalDensity.current
    var containerHeightPx by remember { mutableIntStateOf(0) }

    // 1. 定位当前正在播放的行
    val currentIndex = remember(lyric, currentTime) {
        val index = lyric.binarySearch { it.time.compareTo(currentTime) }
        if (index >= 0) index else (-(index + 1) - 1).coerceAtLeast(0)
    }

    // 2. 监测用户交互：使用 interactionSource 捕捉按下、拖动状态
    val isPressed by listState.interactionSource.collectIsPressedAsState()
    val isDragged by listState.interactionSource.collectIsDraggedAsState()

    // 只要用户在拖拽，就显示基准线
    var showIndicator by remember { mutableStateOf(false) }
    LaunchedEffect(isPressed, isDragged) {
        if (isPressed || isDragged) {
            showIndicator = true
        } else {
            // 用户松手后，延时 3 秒消失并恢复居中滚动
            delay(3000.milliseconds)
            showIndicator = false
        }
    }

    // 3. 自动同步逻辑：将当前行精确滚动到组件正中间
    LaunchedEffect(currentIndex, showIndicator) {
        // 只有在标识线不显示（用户没在操作）时，才执行自动同步
        if (!showIndicator && containerHeightPx > 0) {
            // 假设单行歌词平均高度，或者动态获取。
            // 居中偏移量 = -(一半容器高度 - 估算的一半行高)
            listState.animateScrollToItem(currentIndex, 80)
        }
    }

    // 上下留白 = 半个容器高度。`containerHeightPx` 为 0（首次测量前）时留白为 0，
    // 首帧会短暂贴顶，紧接着 apply 一次就正常——比用估算值好，不会跳。
    val contentPadding = remember(containerHeightPx, density) {
        PaddingValues(vertical = with(density) { (containerHeightPx / 2).toDp() })
    }

    Box(
        modifier = modifier
            // 用 `onSizeChanged` 而不是 `onGloballyPositioned`：后者在节点**位置**变化时
            // 也会触发（滚动、祖先移动、每一帧动画都算），而这里只关心高度。
            // 高度只在尺寸真正变化时才有意义，`onSizeChanged` 恰好只订阅那一种事件。
            .onSizeChanged { containerHeightPx = it.height }
            .clipToBounds()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // 关键：上下留白一半容器高度，保证首尾歌词都能推到正中间。
            //
            // `remember(containerHeightPx)` 缓存：`containerHeightPx` 在一次会话里最多变几次
            // （窗口尺寸变化），但外层每次重组都会重新算一遍 `PaddingValues`，
            // 那是个会在 LazyColumn 里参与测量比较的对象，没必要每次新建。
            contentPadding = contentPadding,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            itemsIndexed(
                lyric,
                key = { _, item -> item.key },
                contentType = { _, _ -> "lyric_line" },
            ) { index, item ->
                val isSelected = index == currentIndex
                LyricRow(
                    item = item as LyricItem.NormalLyric,
                    isSelected = isSelected,
                    selectedTextColor = selectedTextColor,
                    unselectedTextColor = unselectedTextColor,
                    selectedTranslationColor = selectedTranslationColor,
                    unselectedTranslationColor = unselectedTranslationColor
                )
            }
        }

        // 4. 用户交互时的基准线视图
        if (showIndicator) {
            val centerIndex by remember {
                derivedStateOf {
                    val layoutInfo = listState.layoutInfo
                    val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                    layoutInfo.visibleItemsInfo.minByOrNull {
                        kotlin.math.abs((it.offset + it.size / 2) - viewportCenter)
                    }?.index ?: 0
                }
            }

            CenterIndicatorView(
                targetTime = lyric.getOrNull(centerIndex)?.time ?: 0L,
                indicatorColor = indicatorColor,
                onPlayClick = {
                    onSeekToTime(it)
                    showIndicator = false
                }
            )
        }
    }
}

@Composable
private fun LyricRow(
    item: LyricItem.NormalLyric,
    isSelected: Boolean,
    selectedTextColor: Color,
    unselectedTextColor: Color,
    selectedTranslationColor: Color,
    unselectedTranslationColor: Color
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 16.dp, start = 24.dp)
    ) {
        Text(
            text = item.content,
            style = TextStyle(
                fontSize = if (isSelected) 20.sp else 18.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                color = if (isSelected) selectedTextColor else unselectedTextColor
            )
        )
        val translation = item.translation
        if (!translation.isNullOrBlank()) {
            Text(
                text = translation,
                style = TextStyle(
                    fontSize = if (isSelected) 15.sp else 14.sp,
                    color = if (isSelected) selectedTranslationColor else unselectedTranslationColor
                ),
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun BoxScope.CenterIndicatorView(
    targetTime: Long,
    indicatorColor: Color,
    onPlayClick: (Long) -> Unit
) {
    Box(modifier = Modifier.fillMaxWidth().align(Alignment.Center).padding(horizontal = 16.dp)) {
        // 基准线
        Canvas(Modifier.fillMaxWidth().height(1.dp).align(Alignment.Center)) {
            drawLine(
                color = indicatorColor.copy(alpha = 0.4f),
                start = Offset.Zero,
                end = Offset(size.width * 0.8f, 0f),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
            )
        }
        // 播放按钮
        IconButton(
            onClick = { onPlayClick(targetTime) },
            modifier = Modifier.align(Alignment.CenterEnd).size(40.dp)
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_play_circle_fill),
                contentDescription = null,
                tint = indicatorColor,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

