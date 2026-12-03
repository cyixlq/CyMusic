package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

/**
 * Android 的迷你播放器外壳：播放器用液态玻璃卡片，内容铺到它下方供折射。
 */
object AndroidMiniPlayerScaffoldHost : MiniPlayerScaffoldHost {

    @Composable
    override fun MiniPlayerScaffold(
        modifier: Modifier,
        topBar: @Composable () -> Unit,
        bottomBar: @Composable () -> Unit,
        playerNavigationBarInsets: Boolean,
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
                    PlayerCard(
                        backdrop = backdrop,
                        modifier = if (playerNavigationBarInsets) {
                            Modifier.windowInsetsPadding(NavigationBarDefaults.windowInsets)
                        } else {
                            Modifier
                        },
                    )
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
}
