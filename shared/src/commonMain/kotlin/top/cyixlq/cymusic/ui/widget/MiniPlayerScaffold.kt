package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.ui.LocalPlaybackUi

/**
 * 自建 Scaffold 的页面（首页、搜索页）用的迷你播放器外壳。
 *
 * 与 [PlayerScaffold] 分开是因为这两页的底部是自绘的（首页是播放器 + 导航条，
 * 搜索页只有播放器），且它们要求内容铺到播放器下方供液态玻璃折射——
 * backdrop 必须由外壳持有，页面拿不到具体类型。
 *
 * @param playerNavigationBarInsets 播放器下方没有导航条时置 true，由外壳补系统手势条内边距。
 */
@Composable
fun MiniPlayerScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    playerNavigationBarInsets: Boolean = false,
    content: @Composable (PaddingValues) -> Unit,
) {
    val backgroundColor = MaterialTheme.colorScheme.background
    val backdrop = rememberLayerBackdrop {
        drawRect(backgroundColor)
        drawContent()
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = topBar,
        bottomBar = {
            Column {
                // 宿主自带全局播放条时（桌面端）不渲染，避免与全局播放条重复。
                if (!LocalCapabilities.current.hostProvidesPlayerBar) {
                    PlayerCard(
                        backdrop = backdrop,
                        modifier = if (playerNavigationBarInsets) {
                            Modifier.windowInsetsPadding(NavigationBarDefaults.windowInsets)
                        } else {
                            Modifier
                        },
                    )
                }
                bottomBar()
            }
        },
    ) { innerPadding ->
        // 内容铺到播放器下方，玻璃才能折射列表内容。
        Box(modifier = Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            content(innerPadding)
        }
    }
}
