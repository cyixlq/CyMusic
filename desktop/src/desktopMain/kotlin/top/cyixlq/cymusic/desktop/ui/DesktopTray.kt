package top.cyixlq.cymusic.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberTrayState
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.playback.PlaybackState
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.app_name
import top.cyixlq.cymusic.resources.ic_app_logo

/**
 * 系统托盘：播放控制 + 显示/退出窗口。
 *
 * 不是所有桌面环境都支持托盘（部分 Linux 发行版没有 StatusNotifier 宿主），
 * 所以入口先问一句 [isTraySupported]——不支持时静默跳过，不能因此启动失败。
 *
 * 图标与主界面同源：都取共享模块的 Compose Resources（`Res.drawable.ic_app_logo`），
 * 不再经过任何一层运行期按名查表。
 */
@Composable
fun ApplicationScope.DesktopTray(
    playback: PlaybackState,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onShowWindow: () -> Unit,
    onExit: () -> Unit,
) {
    if (!isTraySupported) return

    val trayState = rememberTrayState()
    val current = playback.currentPlayInfo?.song
    // 托盘提示文字：有歌就显示「歌名 - 歌手」，没歌就是应用名。
    // 应用名与窗口标题、界面内的显示名同源（`Res.string.app_name`）。
    val appName = stringResource(Res.string.app_name)
    val tooltip = current?.let { "${it.name} - ${it.artist}" } ?: appName

    Tray(
        icon = painterResource(Res.drawable.ic_app_logo),
        state = trayState,
        tooltip = tooltip,
        onAction = onShowWindow,
    ) {
        Item(if (playback.isPlaying) "暂停" else "播放", onClick = onTogglePlay)
        Item("上一首", onClick = onPrev)
        Item("下一首", onClick = onNext)
        Separator()
        Item("显示主界面", onClick = onShowWindow)
        Item("退出", onClick = onExit)
    }
}
