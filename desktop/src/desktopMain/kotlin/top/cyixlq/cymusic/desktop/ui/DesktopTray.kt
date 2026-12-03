package top.cyixlq.cymusic.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberTrayState
import top.cyixlq.cymusic.playback.PlaybackState
import top.cyixlq.cymusic.ui.res.ComposeResourcesIconTable
import top.cyixlq.cymusic.ui.res.uiString

/**
 * 系统托盘：播放控制 + 显示/退出窗口。
 *
 * 不是所有桌面环境都支持托盘（部分 Linux 发行版没有 StatusNotifier 宿主），
 * 所以入口先问一句 [isTraySupported]——不支持时静默跳过，不能因此启动失败。
 *
 * 托盘菜单的文案走共享的 `uiString`：它与主界面用的是同一套资源，
 * 不必在桌面端再维护一份中文常量。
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
    val tooltip = current?.let { "${it.name} - ${it.artist}" } ?: "Cy 音乐助手"

    Tray(
        icon = ComposeResourcesIconTable.icon("ic_app_logo"),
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
