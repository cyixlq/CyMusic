package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * 迷你播放器占位高度：卡片内容 64dp + 行内上下内边距 8dp×2 + 卡片外边距 6dp×2 = 92dp。
 *
 * 紧凑与展开两种形态都只有一行控件，高度相同。
 */
val PLAYER_CARD_RESERVED_HEIGHT: Dp = 92.dp

/**
 * 全局播放卡片当前占用的高度；没有歌在播、或在播放页时为 0dp。
 *
 * 页面用它给自己列表的底部预留空间，避免最后一项被卡片盖住。
 * 由 `AppNav` 壳层提供——页面不再自己知道卡片是否存在，也不再自己渲染它。
 */
val LocalGlobalPlayerBar = staticCompositionLocalOf { 0.dp }

/**
 * 二级页面的骨架：工具栏 + 内容。
 *
 * 迷你播放卡片已上移到 `AppNav` 壳层，这里**不再渲染卡片**，只负责：
 * 1. 让内容铺到窗口底部（卡片叠在它上面，玻璃才有东西可折射）；
 * 2. 按 [LocalGlobalPlayerBar] 给列表底部预留可滚动空间。
 *
 * 卡片上移后 backdrop 也归壳层了：页面自己的 backdrop 只能折射自己那一屏，
 * 壳层的能折射整个内容区。
 */
@Composable
fun PlayerScaffold(
    toolbar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    /** 列表底部需要额外预留的高度；默认取全局卡片当前占高。 */
    contentBottomPadding: Dp = LocalGlobalPlayerBar.current,
    content: @Composable (contentPadding: PaddingValues) -> Unit,
) {
    // 导航栏不透明，画到它下面只是重复绘制。内容止于导航栏顶部，
    // 但仍盖到全局卡片下方，供玻璃折射。
    val navigationBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = toolbar,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = innerPadding.calculateTopPadding(),
                    start = innerPadding.calculateLeftPadding(LayoutDirection.Ltr),
                    end = innerPadding.calculateRightPadding(LayoutDirection.Ltr),
                    bottom = navigationBarPadding,
                ),
        ) {
            content(
                PaddingValues(
                    // 卡片高度只在下半部分预留：内容仍绘制到卡片下方，可被玻璃折射。
                    bottom = contentBottomPadding,
                ),
            )
        }
    }
}

/**
 * 浮动工具栏版本：工具栏**叠在内容之上**，内容从屏幕顶部开始绘制。
 *
 * 用于歌单详情这类「封面信息随列表一起收起」的页面：
 * 页面自己把封面信息放进列表首项，滚动时它自然滚出屏幕；
 * 工具栏按 [collapsedFraction] 淡出，避免遮挡。
 */
@Composable
fun FloatingToolbarPlayerScaffold(
    toolbar: @Composable (collapsedFraction: Float) -> Unit,
    collapsedFraction: Float,
    modifier: Modifier = Modifier,
    contentBottomPadding: Dp = LocalGlobalPlayerBar.current,
    content: @Composable (contentPadding: PaddingValues) -> Unit,
) {
    // 与 [PlayerScaffold] 同理：内容止于导航栏顶部，避免在不可见区域重复绘制。
    val navigationBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Scaffold(modifier = modifier.fillMaxSize()) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = navigationBarPadding),
            ) {
                content(
                    PaddingValues(bottom = contentBottomPadding),
                )
            }
            // 工具栏背景：随滚动逐渐显现，展开时透明（露出封面大图）。
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.background.copy(
                            alpha = collapsedFraction.coerceIn(0f, 1f),
                        ),
                    ),
            ) {
                toolbar(collapsedFraction)
            }
        }
    }
}
