package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.LayoutDirection

/**
 * 只有顶栏的页面外壳（当前仅搜索页使用）。
 *
 * 迷你播放卡片已上移到 `AppNav` 壳层，这里**不再渲染卡片**，也不再需要自持 backdrop：
 * 壳层的 backdrop 包住了整个内容区，卡片能折射页面内容。
 *
 * 卡片高度通过 `content` 的 `PaddingValues.bottom` 传下去——调用方（搜索结果列表）
 * 据此给最后一行留出可滚动空间，否则会被卡片盖住。
 *
 * @param topBar 顶栏。搜索页自绘了一个 40dp 的搜索框，所以这里只要槽位。
 */
@Composable
fun MiniPlayerScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = topBar,
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            content(
                PaddingValues(
                    start = innerPadding.calculateLeftPadding(LayoutDirection.Ltr),
                    end = innerPadding.calculateRightPadding(LayoutDirection.Ltr),
                    top = innerPadding.calculateTopPadding(),
                    // 卡片现在由壳层渲染，页面看不到它，只能通过这个局部读到它的高度。
                    bottom = innerPadding.calculateBottomPadding() + LocalGlobalPlayerBar.current,
                ),
            )
        }
    }
}
