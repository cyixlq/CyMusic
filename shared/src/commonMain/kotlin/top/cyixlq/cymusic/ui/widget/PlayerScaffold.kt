package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.res.uiIcon

/** 迷你播放器占位高度：卡片自身高 64dp + 上下 6dp 外边距。 */
val PLAYER_CARD_RESERVED_HEIGHT: Dp = 84.dp

/**
 * 页面骨架的平台实现。
 *
 * 为什么要有这一层：Android 的实现用了 `io.github.kyant0:backdrop`（液态玻璃），
 * 那个库只发布 AAR，没有 KMP 变体，进不了 commonMain。于是把「骨架」抽象成接口，
 * 各端给实现，Screen 仍然直接调 [PlayerScaffold] / [FloatingToolbarPlayerScaffold]，
 * 调用点一行不改。
 */
interface PlayerScaffoldHost {
    @Composable
    fun PlayerScaffold(
        toolbar: @Composable () -> Unit,
        modifier: Modifier = Modifier,
        contentBottomPadding: Dp = PLAYER_CARD_RESERVED_HEIGHT,
        showPlayer: Boolean = true,
        content: @Composable (contentPadding: PaddingValues) -> Unit,
    )

    @Composable
    fun FloatingToolbarPlayerScaffold(
        toolbar: @Composable (collapsedFraction: Float) -> Unit,
        collapsedFraction: Float,
        modifier: Modifier = Modifier,
        contentBottomPadding: Dp = PLAYER_CARD_RESERVED_HEIGHT,
        showPlayer: Boolean = true,
        content: @Composable (contentPadding: PaddingValues) -> Unit,
    )
}

val LocalPlayerScaffoldHost = staticCompositionLocalOf<PlayerScaffoldHost> {
    DefaultPlayerScaffoldHost
}

/**
 * 带底部迷你播放器的二级页面骨架（需求：每个页面都要有迷你播放器）。
 *
 * 具体外观由 [LocalPlayerScaffoldHost] 决定：Android 是液态玻璃版，
 * 其余平台是普通 Scaffold + 简易迷你播放器。
 */
@Composable
fun PlayerScaffold(
    toolbar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    contentBottomPadding: Dp = PLAYER_CARD_RESERVED_HEIGHT,
    showPlayer: Boolean = true,
    content: @Composable (contentPadding: PaddingValues) -> Unit,
) = LocalPlayerScaffoldHost.current.PlayerScaffold(
    toolbar = toolbar,
    modifier = modifier,
    contentBottomPadding = contentBottomPadding,
    showPlayer = showPlayer,
    content = content,
)

/**
 * 浮动工具栏版本：工具栏叠在内容之上，内容从屏幕顶部开始绘制。
 *
 * 用于歌单详情这类「封面信息随列表一起收起」的页面。
 */
@Composable
fun FloatingToolbarPlayerScaffold(
    toolbar: @Composable (collapsedFraction: Float) -> Unit,
    collapsedFraction: Float,
    modifier: Modifier = Modifier,
    contentBottomPadding: Dp = PLAYER_CARD_RESERVED_HEIGHT,
    showPlayer: Boolean = true,
    content: @Composable (contentPadding: PaddingValues) -> Unit,
) = LocalPlayerScaffoldHost.current.FloatingToolbarPlayerScaffold(
    toolbar = toolbar,
    collapsedFraction = collapsedFraction,
    modifier = modifier,
    contentBottomPadding = contentBottomPadding,
    showPlayer = showPlayer,
    content = content,
)

/** 无玻璃效果的默认骨架：普通 Scaffold + 简易迷你播放器。 */
private object DefaultPlayerScaffoldHost : PlayerScaffoldHost {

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
        Scaffold(
            modifier = modifier.fillMaxSize(),
            topBar = toolbar,
            bottomBar = { if (showPlayer) MiniPlayerBar() },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding()),
            ) {
                content(PaddingValues(bottom = if (hasPlayer) contentBottomPadding else 0.dp))
            }
        }
    }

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
        Scaffold(
            modifier = modifier.fillMaxSize(),
            bottomBar = { if (showPlayer) MiniPlayerBar() },
        ) { _ ->
            Box(modifier = Modifier.fillMaxSize()) {
                content(PaddingValues(bottom = if (hasPlayer) contentBottomPadding else 0.dp))
                Box(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                    toolbar(collapsedFraction)
                }
            }
        }
    }
}

/** 简易迷你播放器：封面 + 歌名/歌手 + 播放暂停，点击进入播放页。 */
@Composable
fun MiniPlayerBar(modifier: Modifier = Modifier) {
    val playbackUi = LocalPlaybackUi.current
    val state by playbackUi.state.collectAsStateWithLifecycle()
    val info = state.currentPlayInfo ?: return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AsyncImage(
            model = info.song.cover,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = info.song.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = info.song.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = { playbackUi.togglePlayState() }) {
            Icon(
                painter = uiIcon(
                    if (state.isPlaying) "baseline_pause_circle_outline_24"
                    else "baseline_play_circle_outline_24"
                ),
                contentDescription = null,
            )
        }
    }
}
