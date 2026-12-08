package top.cyixlq.cymusic.desktop.ui

import androidx.compose.runtime.Composable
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
import top.cyixlq.cymusic.resources.next
import top.cyixlq.cymusic.resources.pause
import top.cyixlq.cymusic.resources.play
import top.cyixlq.cymusic.resources.previous
import top.cyixlq.cymusic.resources.tray_exit
import top.cyixlq.cymusic.resources.tray_show_window

/**
 * 系统托盘：播放控制 + 显示/退出窗口。
 *
 * 不是所有桌面环境都支持托盘（部分 Linux 发行版没有 StatusNotifier 宿主），
 * 所以入口先问一句 [isTraySupported]——不支持时静默跳过，不能因此启动失败。
 *
 * 图标与主界面同源：都取共享模块的 Compose Resources（`Res.drawable.ic_app_logo`）。
 *
 * ## 为什么用回 Compose 的 `Tray`
 *
 * 曾经为了修「菜单文字是方框」把它换成了 Swing `JPopupMenu`。文字确实正常了，
 * 但菜单的**位置**与**点空白处关闭**两个行为始终调不回原生质量：
 * 手动 `setInvoker`/`show()` 都试过，在真实托盘场景下总有一项不对。
 *
 * 后来定位到方框的**真正原因**：JBR 25 在 `file.encoding=UTF-8` 下把菜单字符串
 * 转成 Windows 原生 ANSI（GBK）时出错。同一份中文：
 *
 * | `file.encoding` | AWT 原生菜单「文件」 |
 * |---|---|
 * | UTF-8 | 方框 ❌ |
 * | **GBK** | 正常 ✅ |
 *
 * 也就是说字体、编码映射都没问题，只是传给原生层时的编码选错了。
 * 既然根因在 JVM 的默认编码，就该在**那里**修（`-Dfile.encoding=GBK`，
 * 见 `desktop/build.gradle.kts` 的 `jvmArgs`），而不是换掉整个菜单实现——
 * 后者会连带丢掉原生菜单久经检验的位置修正与外部点击关闭行为。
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
    // 播放/暂停文案要跟着状态走：`Tray {}` 的 lambda 在每次重组时重新执行，
    // 这里直接读 `playback.isPlaying` 即可，不需要额外缓存菜单项。
    val toggleLabel = stringResource(if (playback.isPlaying) Res.string.pause else Res.string.play)

    Tray(
        icon = painterResource(Res.drawable.ic_app_logo),
        state = trayState,
        tooltip = tooltip,
        onAction = onShowWindow,
    ) {
        // 菜单文案统一走共享资源，与界面内同名条目同源（改一处两端同时变）。
        Item(toggleLabel, onClick = onTogglePlay)
        Item(stringResource(Res.string.previous), onClick = onPrev)
        Item(stringResource(Res.string.next), onClick = onNext)
        Separator()
        // **「显示主界面」不能删。**
        //
        // 上面 `onAction` 走的是 AWT `TrayIcon.addActionListener`：
        // - Windows：双击图标触发，用户有一个不经过菜单的快捷入口；
        // - **macOS：不触发**。macOS 的托盘（菜单栏状态项）点击固定展开菜单，
        //   系统不会把单击/双击交给 `ActionListener`。
        //
        // 也就是说 macOS 用户**唯一**能召回主窗口的路径就是这一项。
        // 删掉它，关窗后只能去活动监视器杀进程。
        Item(stringResource(Res.string.tray_show_window), onClick = onShowWindow)
        Item(stringResource(Res.string.tray_exit), onClick = onExit)
    }
}
