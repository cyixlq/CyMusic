package top.cyixlq.cymusic.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.window.isTraySupported
import java.awt.Frame
import java.awt.Image
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.JSeparator
import javax.swing.JWindow
import javax.swing.SwingUtilities
import javax.swing.UIManager
import top.cyixlq.cymusic.playback.PlaybackState
import top.cyixlq.cymusic.utils.CLog

/** 托盘图标尺寸：Windows 任务栏按 16×16 请求，Linux 22×22（与 Compose 内部取值一致）。 */
private const val TRAY_ICON_SIZE = 16

/**
 * 菜单 invoker 的屏幕外坐标。
 *
 * 取一个远超常见分辨率的负值：Windows 上位于虚拟桌面之外，用户看不到。
 * 不用 `0,0`——那会在屏幕左上角闪一个 1×1 的点。
 */
private const val OWNER_OFFSCREEN = -3000

/**
 * 系统托盘：播放控制 + 显示/退出窗口。
 *
 * ## 为什么不用 Compose 的 `Tray`
 *
 * Compose Desktop 的 `Tray` 内部用 **AWT `PopupMenu`**（`java.awt.PopupMenu` / `MenuItem`）
 * 渲染右键菜单，而这些是**重型组件**：Windows 上由系统 GDI 直接绘制，不走 java2d。
 *
 * 实测（同一台机器、同一 JVM、同一份中文）：
 *
 * | 菜单类型 | 中文渲染 | 底层 |
 * |---|---|---|
 * | AWT `PopupMenu`（Compose `Tray` 用的） | **方框** ❌ | Win32 原生 GDI |
 * | Swing `JPopupMenu` | 正常 ✅ | java2d |
 *
 * 也就是说问题既不在字体缺失（`Dialog` / `Microsoft YaHei UI` 都能 `canDisplay`，
 * 也可以直接用 java2d 画出中文），也不在编码（`file.encoding=UTF-8`），
 * 而是**重型菜单的原生绘制路径**在中文 Windows 上取不到正确字体。
 * 给 `MenuItem.setFont()` 显式设置字体**同样无效**——它在这条路径上被忽略。
 *
 * 因此这里自己接线：`java.awt.TrayIcon` + Swing `JPopupMenu`。`TrayIcon` 没有
 * `setJPopupMenu`，标准做法是在图标上挂 `MouseListener`，右键时手动 `show`。
 *
 * 代价是失去了 Compose `Tray {}` DSL，菜单项得自己建；换来的是中文能正常显示。
 */
@Composable
fun DesktopTray(
    playback: PlaybackState,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onShowWindow: () -> Unit,
    onExit: () -> Unit,
    icon: Painter,
    appName: String,
) {
    if (!isTraySupported) return

    val current = playback.currentPlayInfo?.song
    // 托盘提示文字：有歌就显示「歌名 - 歌手」，没歌就是应用名。
    val tooltip = current?.let { "${it.name} - ${it.artist}" } ?: appName
    val isPlaying = playback.isPlaying

    // 回调都过 rememberUpdatedState：菜单是长期存活的对象，而 lambda 每次组合都会变。
    // 直接捕获会在第一次组合后永远指向旧的那一份（读到过期的 playback 状态）。
    val currentOnToggle by rememberUpdatedState(onTogglePlay)
    val currentOnPrev by rememberUpdatedState(onPrev)
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnShow by rememberUpdatedState(onShowWindow)
    val currentOnExit by rememberUpdatedState(onExit)

    // Compose 里没有全局 Density/LayoutDirection（那两个是 internal），
    // 只能从当前组合取。托盘图标是固定像素尺寸的位图，取到的密度只影响
    // 矢量资源的栅格化分辨率——这里本来就要缩放到 16×16，影响可以忽略。
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val awtIcon: Image? = remember(icon, density, layoutDirection) {
        runCatching {
            icon.toAwtImage(density, layoutDirection)
                .getScaledInstance(TRAY_ICON_SIZE, TRAY_ICON_SIZE, Image.SCALE_SMOOTH)
        }.onFailure { CLog.w(TAG, "托盘图标转换失败", it) }.getOrNull()
    }

    // 菜单的 invoker（owner）。
    //
    // **必须真的显示出来**，而且是 `JWindow` 而不是 `Frame`：
    //
    // | owner 形态 | r1 | r2 | r3 |
    // |---|---|---|---|
    // | `Frame`，从未 show | ✅ | ❌ | ❌ |
    // | `Frame`，屏幕外 show | ✅ | ❌ | ❌（r2 连显示本身都失败） |
    // | **`JWindow`，屏幕外 show** | ✅ | ✅ | ✅ |
    //
    // 早先的写法是一个从不 `setVisible(true)` 的 `Frame`，结果是「首次能弹、
    // 点别处关掉后再也弹不出来」——`JPopupMenu.setVisible(true)` 内部依赖 invoker
    // 处于可显示状态，owner 没真正显示过时这条依赖会在第一次关闭后失效。
    //
    // 用 `JWindow` 而不是 `Frame`：`JWindow` 是无装饰、不进任务栏的顶层窗口，
    // 正是「只需要一个可显示句柄」的场景。透明背景避免在屏幕边缘闪一个灰点。
    val owner = remember {
        JWindow().apply {
            background = java.awt.Color(0, 0, 0, 0)
            setSize(1, 1)
            // 挪到屏幕外：它只是给菜单当 invoker，不该被用户看到。
        }
    }

    // 让 owner 进入可显示状态。放在 DisposableEffect 里跟随托盘图标的生命周期，
    // 保证「先 show owner、后处理右键」，避免用户在 owner 就绪前就点了图标。
    DisposableEffect(Unit) {
        runCatching {
            owner.setLocation(OWNER_OFFSCREEN, OWNER_OFFSCREEN)
            owner.isVisible = true
        }.onFailure { CLog.w(TAG, "菜单 invoker 显示失败", it) }
        onDispose {
            runCatching { owner.dispose() }
        }
    }

    // 菜单**只建一次**，第一项的文字随后单独更新。
    //
    // 不能写成 `remember(isPlaying) { ... }`：`DisposableEffect(Unit)` 只跑一次，
    // 它里面捕获的是首次组合那一份 popupMenu。状态变化后 remember 换了新对象，
    // 但托盘图标的监听器还指着旧的——表现为「播放/暂停文字永远不变」。
    // 保持对象稳定、只改文字才是对的。
    val popupMenu = remember {
        JPopupMenu().apply {
            // 字体跟随系统 UI 设置（中文 Windows 上是「Microsoft YaHei UI」）。
            // 显式设置而不是依赖 UIManager：不同 JDK / 主题下 UI 默认字体会变，
            // 而这条链路的目的正是「不依赖原生菜单字体」。
            val menuFont = UIManager.getFont("MenuItem.font") ?: TRAY_FALLBACK_FONT
            add(item("播放", menuFont) { currentOnToggle() })
            add(item("上一首", menuFont) { currentOnPrev() })
            add(item("下一首", menuFont) { currentOnNext() })
            add(JSeparator())
            add(item("显示主界面", menuFont) { currentOnShow() })
            add(item("退出", menuFont) { currentOnExit() })
        }
    }

    // 第一项的文字跟播放状态走。
    LaunchedEffect(isPlaying) {
        (popupMenu.getComponent(0) as? JMenuItem)?.text = if (isPlaying) "暂停" else "播放"
    }

    // 托盘图标本体：`DisposableEffect(Unit)` 里创建、`onDispose` 里移除。
    // 持有引用而不是每次去 `SystemTray.trayIcons` 里找——那会改到别人的图标
    // （同一进程里可能有多个托盘图标，比如别的库也注册了）。
    val trayHolder = remember { arrayOfNulls<TrayIcon>(1) }

    DisposableEffect(Unit) {
        val trayIcon = TrayIcon(awtIcon, tooltip).apply {
            isImageAutoSize = true
            addActionListener { currentOnShow() }
            addMouseListener(object : MouseAdapter() {
                override fun mouseReleased(event: MouseEvent) {
                    // 右键弹菜单。`isPopupTrigger` 在 Windows 上是 mouseReleased 时判定的，
                    // 只判 button == 3 会在某些主题下漏掉。
                    if (SwingUtilities.isRightMouseButton(event) || event.isPopupTrigger) {
                        // **不能用 event.x / event.y**：TrayIcon 的 MouseEvent 坐标
                        // 在 Windows 上不是屏幕绝对坐标（Java 文档明确说不可靠），
                        // 直接拿来定位会把菜单弹到左上角。取真实的鼠标屏幕位置。
                        val pointer = java.awt.MouseInfo.getPointerInfo()?.location
                            ?: event.locationOnScreen
                        popupMenu.setLocation(pointer.x, pointer.y)
                        popupMenu.invoker = owner
                        popupMenu.isVisible = true
                    }
                }
            })
        }
        trayHolder[0] = trayIcon
        val tray = SystemTray.getSystemTray()
        val added = runCatching { tray.add(trayIcon) }
            .onFailure { CLog.w(TAG, "添加托盘图标失败", it) }
            .isSuccess
        if (added) CLog.i(TAG, "托盘图标已添加")

        onDispose {
            trayHolder[0] = null
            runCatching { tray.remove(trayIcon) }
        }
    }

    // 提示文字跟随当前曲目。
    //
    // 用 `SideEffect` 而不是 `LaunchedEffect`：后者在首次组合时跑在 `DisposableEffect`
    // **之前**，那时 `trayHolder[0]` 还是 null，第一句 tooltip 会丢；`SideEffect`
    // 在每次组合成功应用后执行，顺序上落在 `DisposableEffect` 之后。
    // 直接改这个图标自己的 toolTip，不遍历 `SystemTray.trayIcons`——那会误伤别人的图标。
    SideEffect {
        trayHolder[0]?.toolTip = tooltip
    }
}

/** 建一个菜单项，带统一字体与点击动作。 */
private fun item(label: String, font: java.awt.Font, onClick: () -> Unit): JMenuItem =
    JMenuItem(label).apply {
        this.font = font
        addActionListener { onClick() }
    }

/**
 * `UIManager` 里没有菜单字体时的兜底。
 *
 * 不写死成 `Dialog`：那是逻辑字体，在重型菜单路径上正是出问题的那个。
 * 明确指定系统的中文 UI 字体，拿不到时 Swing 会按 family 名回退。
 */
private val TRAY_FALLBACK_FONT = java.awt.Font("Microsoft YaHei UI", java.awt.Font.PLAIN, 12)

private const val TAG = "DesktopTray"
