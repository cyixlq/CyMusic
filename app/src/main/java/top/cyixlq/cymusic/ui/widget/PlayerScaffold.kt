package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import top.cyixlq.cymusic.ui.LocalPlaybackUi

/**
 * Android 的页面骨架：液态玻璃版。
 *
 * `io.github.kyant0:backdrop` 只发布 AAR（Android-only），所以实现在 app，
 * 共享层的 [PlayerScaffoldHost] 接口负责让 Screen 的调用点保持平台无关。
 */
object AndroidPlayerScaffoldHost : PlayerScaffoldHost {

    /**
     * 带底部迷你播放器的二级页面骨架（需求：每个页面都要有迷你播放器）。
     *
     * 关键点是**列表要延伸到迷你播放器下方**，否则液态玻璃拿不到可折射的内容、
     * 看不到效果。做法与首页一致：内容区铺满整个 Scaffold，迷你播放器叠在底部，
     * 列表用 [contentBottomPadding] 预留出播放器高度，保证最后一项能滚到播放器上方。
     */
    @Composable
    override fun PlayerScaffold(
        toolbar: @Composable () -> Unit,
        modifier: Modifier,
        contentBottomPadding: Dp,
        showPlayer: Boolean,
        content: @Composable (contentPadding: PaddingValues) -> Unit,
    ) {
        val playbackState by LocalPlaybackUi.current.state.collectAsStateWithLifecycle()
        val hasPlayer = showPlayer && playbackState.currentPlayInfo != null
        // 迷你播放器会额外占用导航栏高度，列表底部要一并让出。
        val navigationBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val backgroundColor = MaterialTheme.colorScheme.background
        val backdrop = rememberLayerBackdrop {
            drawRect(backgroundColor)
            drawContent()
        }

        Scaffold(
            modifier = modifier.fillMaxSize(),
            topBar = toolbar,
            bottomBar = {
                if (showPlayer) {
                    Column(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                        PlayerCard(backdrop = backdrop)
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(backdrop)
                    .padding(
                        top = innerPadding.calculateTopPadding(),
                        start = innerPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                        end = innerPadding.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                        // 导航栏不透明，画到它下面只是重复绘制。内容区收在导航栏顶部：
                        // 仍盖到迷你播放器下方供玻璃折射，但不再多叠一层看不见的绘制。
                        bottom = navigationBarPadding,
                    ),
            ) {
                content(
                    PaddingValues(
                        // 播放器高度只在下半部分预留：内容仍绘制到播放器下方，可被玻璃折射。
                        bottom = if (hasPlayer) contentBottomPadding else 0.dp,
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
    override fun FloatingToolbarPlayerScaffold(
        toolbar: @Composable (collapsedFraction: Float) -> Unit,
        collapsedFraction: Float,
        modifier: Modifier,
        contentBottomPadding: Dp,
        showPlayer: Boolean,
        content: @Composable (contentPadding: PaddingValues) -> Unit,
    ) {
        val playbackState by LocalPlaybackUi.current.state.collectAsStateWithLifecycle()
        val hasPlayer = showPlayer && playbackState.currentPlayInfo != null
        // 迷你播放器自带导航栏内边距，列表底部也必须让出同样的高度，
        // 否则最后一项会被播放器压住一截。
        val navigationBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val backgroundColor = MaterialTheme.colorScheme.background
        val backdrop = rememberLayerBackdrop {
            drawRect(backgroundColor)
            drawContent()
        }

        Scaffold(
            modifier = modifier.fillMaxSize(),
            bottomBar = {
                if (showPlayer) {
                    Column(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                        PlayerCard(backdrop = backdrop)
                    }
                }
            },
        ) { _ ->
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(backdrop)
                        // 同上：内容止于导航栏顶部，避免在不可见区域重复绘制。
                        .padding(bottom = navigationBarPadding),
                ) {
                    content(
                        PaddingValues(
                            bottom = if (hasPlayer) contentBottomPadding else 0.dp,
                        ),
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
}
