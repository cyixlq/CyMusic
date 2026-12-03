package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.cyixlq.cymusic.ui.LocalPlaybackUi

/**
 * 自建 Scaffold 的页面（首页、搜索页）用的迷你播放器外壳。
 *
 * 与 [PlayerScaffoldHost] 分开是因为这两页的底部是自绘的（首页是
 * 播放器 + 导航条，搜索页只有播放器），而且它们要求内容铺到播放器下方
 * 供液态玻璃折射——backdrop 必须由外壳持有，页面拿不到具体类型。
 *
 * @param playerNavigationBarInsets 播放器下方没有导航条时置 true，由外壳补系统手势条内边距。
 */
interface MiniPlayerScaffoldHost {
    @Composable
    fun MiniPlayerScaffold(
        modifier: Modifier = Modifier,
        topBar: @Composable () -> Unit = {},
        bottomBar: @Composable () -> Unit = {},
        playerNavigationBarInsets: Boolean = false,
        content: @Composable (PaddingValues) -> Unit,
    )
}

val LocalMiniPlayerScaffoldHost = staticCompositionLocalOf<MiniPlayerScaffoldHost> {
    DefaultMiniPlayerScaffoldHost
}

@Composable
fun MiniPlayerScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    playerNavigationBarInsets: Boolean = false,
    content: @Composable (PaddingValues) -> Unit,
) = LocalMiniPlayerScaffoldHost.current.MiniPlayerScaffold(
    modifier = modifier,
    topBar = topBar,
    bottomBar = bottomBar,
    playerNavigationBarInsets = playerNavigationBarInsets,
    content = content,
)

private object DefaultMiniPlayerScaffoldHost : MiniPlayerScaffoldHost {
    @Composable
    override fun MiniPlayerScaffold(
        modifier: Modifier,
        topBar: @Composable () -> Unit,
        bottomBar: @Composable () -> Unit,
        playerNavigationBarInsets: Boolean,
        content: @Composable (PaddingValues) -> Unit,
    ) {
        val state by LocalPlaybackUi.current.state.collectAsStateWithLifecycle()
        Scaffold(
            modifier = modifier.fillMaxSize(),
            topBar = topBar,
            bottomBar = {
                Column {
                    if (state.currentPlayInfo != null) MiniPlayerBar()
                    bottomBar()
                }
            },
        ) { innerPadding ->
            content(innerPadding)
        }
    }
}
