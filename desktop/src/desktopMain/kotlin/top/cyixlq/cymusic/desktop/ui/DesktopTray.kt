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
    // `JPopupMenu` 需要它来定位、并注册「点外面就关掉」的事件监听。两条硬要求：
    //
    // 1. **必须真的显示过**（`isVisible = true`）。从未显示过的 invoker 会让
    //    `JPopupMenu` 在第一次关闭后失去可显示状态，表现为「弹一次后再也弹不出来」。
    // 2. **弹出时位置必须跟着锚点走**。用 `show(owner, x, y)` 时会以 invoker 的
    //    屏幕坐标为基准换算，invoker 若停在屏幕外（如 -3000），算出的位置被系统
    //    夹回屏幕边缘，菜单就出现在左上角——这就是「位置不自然」的原因。
    //
    // 因此每次弹出前把 owner 挪到鼠标锚点，再 `show(owner, 0, 0)`：
    // 位置精确等于锚点，且 `show()` 会走完整的屏幕边界修正与事件注册路径
    // （手动 `setInvoker` + `setVisible(true)` 绕过了这些，正是「点空白不消失」的来源）。
    //
    // 用 `JWindow` 而不是 `Frame`：无装饰、不进任务栏。透明背景 + 1×1，
    // 它只会在鼠标处闪一个不可见的点，用户看不到。
    val owner = remember {
        JWindow().apply {
            background = java.awt.Color(0, 0, 0, 0)
            setSize(1, 1)
        }
    }

    // owner 进入可显示状态。位置先随便给，每次弹出前会挪到锚点。
    DisposableEffect(Unit) {
        runCatching { owner.isVisible = true }
            .onFailure { CLog.w(TAG, "菜单 invoker 显示失败", it) }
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
                        // 在 Windows 上不是屏幕绝对坐标（Java 文档明确说不可靠）。
                        // 取真实的鼠标屏幕位置作为锚点。
                        val anchor = java.awt.MouseInfo.getPointerInfo()?.location
                            ?: event.locationOnScreen

                        // 所有 Swing 操作都回到 EDT：托盘回调跑在 AWT 的系统托盘线程上，
                        // 在那个线程直接建/显示 Swing 弹窗属于跨线程操作 UI。
                        // 这也是「菜单项点了没反应」的成因之一——`MenuSelectionManager`
                        // 的状态更新与事件派发都在 EDT 上，跨线程调用会让它的内部状态错乱。
                        SwingUtilities.invokeLater {
                            runCatching {
                                // owner 挪到锚点，再 show(owner, 0, 0)：
                                // 位置精确等于锚点，且走 show() 的完整路径
                                // （屏幕边界修正 + 注册「点外面关闭」的监听）。
                                owner.setLocation(anchor)
                                popupMenu.show(owner, 0, 0)
                            }.onFailure { CLog.w(TAG, "弹出托盘菜单失败", it) }
                        }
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
