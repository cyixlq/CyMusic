package top.cyixlq.cymusic.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.window.isTraySupported
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.Point
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.Icon
import javax.swing.JSeparator
import javax.swing.SwingConstants
import javax.swing.JWindow
import javax.swing.SwingUtilities
import javax.swing.UIManager
import kotlin.math.roundToInt
import top.cyixlq.cymusic.playback.PlaybackState
import top.cyixlq.cymusic.utils.CLog

/**
 * 托盘 / 菜单栏图标的目标尺寸（像素），按平台的显示槽位取。
 *
 * ## 为什么不能按槽位取「正好」的值
 *
 * 槽位是**逻辑点**，屏幕是**物理像素**：菜单栏状态项约 24pt，Retina（@2x）下要
 * 44~48px 才是 1:1；Windows 任务栏 16pt，200% 缩放要 32px。早先一律压成 16×16，
 * 于是两端都变成「先缩小、系统再放大」——放大必然糊，这就是菜单栏图标发虚的根因。
 *
 * 所以这里给的值一律**不小于最高 DPI 下的槽位**，让整条链路只剩缩小：
 *
 * | 平台 | 槽位 | 取值 |
 * |---|---|---|
 * | macOS | 菜单栏状态项 ≈24pt，@2x = 48px | **64**（留余量，保证是缩小） |
 * | Windows | 任务栏 16pt，@200% = 32px | **32** |
 * | Linux | 托盘槽 22~24px | **32** |
 *
 * `TrayIcon.isImageAutoSize = true` 仍在，平台若再按自己槽位缩一次也只会往下缩。
 */
private fun trayIconSize(): Int = if (isMacPlatform) 64 else 32

/**
 * 把源图缩到托盘槽位尺寸，**只缩小、不放大**（放大就是糊的来源）。
 *
 * 两处与 `Image.getScaledInstance` 的差别：
 *
 * 1. 落到 `TYPE_INT_ARGB_PRE`（预乘 alpha）。平台合成托盘图标时按预乘算，
 *    非预乘的图会在透明边缘留一圈黑边。
 * 2. 插值取 BICUBIC + RENDER_QUALITY。144px 缩到 32/64 属于明显下采样，
 *    `SCALE_SMOOTH`（区域平均）够用但偏软，双三次的边缘更实。
 *
 * 等比缩放后居中：源图一旦不是正方形（换图标源就会遇到），不拉伸变形。
 */
private fun fitForTray(source: Image, size: Int): Image {
    val sourceWidth = source.getWidth(null)
    val sourceHeight = source.getHeight(null)
    if (sourceWidth <= 0 || sourceHeight <= 0) return source
    val scale = minOf(size.toDouble() / sourceWidth, size.toDouble() / sourceHeight)
    val width = maxOf(1, (sourceWidth * scale).roundToInt())
    val height = maxOf(1, (sourceHeight * scale).roundToInt())
    val out = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB_PRE)
    val graphics = out.createGraphics()
    try {
        graphics.setRenderingHint(
            RenderingHints.KEY_INTERPOLATION,
            RenderingHints.VALUE_INTERPOLATION_BICUBIC,
        )
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        graphics.setRenderingHint(
            RenderingHints.KEY_ANTIALIASING,
            RenderingHints.VALUE_ANTIALIAS_ON,
        )
        graphics.drawImage(source, (size - width) / 2, (size - height) / 2, width, height, null)
    } finally {
        graphics.dispose()
    }
    return out
}

private const val TAG = "DesktopTray"

/**
 * 系统托盘：播放控制 + 显示/退出窗口。
 *
 * ## 为什么不用 Compose 的 `Tray`（这可是一条硬约束）
 *
 * Compose Desktop 的 `Tray` 内部用 **AWT `PopupMenu`**。它在 Windows 上的弹出路径是
 * `AwtPopupMenu::Show()` → `::TrackPopupMenu(...)`：
 *
 * ```cpp
 * // jdk/src/java.desktop/windows/native/libawt/windows/awt_PopupMenu.cpp
 * ::TrackPopupMenu(GetHMenu(), flags, pt.x, pt.y, 0, awtOrigin->GetHWnd(), NULL);
 * ```
 *
 * `TrackPopupMenu` 是**同步阻塞**的 Win32 调用，会跑一个嵌套消息循环直到菜单关闭才返回，
 * 而它经由 `AwtToolkit::InvokeFunction` 执行在 **EDT** 上。Compose 的
 * `Recomposer.runRecomposeAndApplyChanges()` 同样跑在 EDT（`MainUIDispatcher` =
 * `SwingUtilities.invokeLater`）。
 *
 * 两者叠在一起就是：**菜单一打开，EDT 被吞掉，整个应用的重组与重绘全部停止**，
 * 表现为「右键托盘弹出菜单后主窗口 UI 不再更新」。
 *
 * 这是 AWT 原生菜单的固有行为，不是本项目能绕开的配置问题；上游工单
 * `CMP-1679 Tray icon (and menu) not updating while tray menu is open` 至今仍是
 * `Open / Backlog`（Target version = Backlog），等不到官方修复。
 *
 * 因此只能用 Swing 的 `JPopupMenu`：它是**轻量**弹窗，由 `JWindow` 承载、走 java2d 绘制，
 * `show()` 立刻返回，不会在 EDT 上开嵌套循环。
 *
 * ## 那为什么不干脆一路 Swing 到底、还用 AWT `TrayIcon`
 *
 * 因为「把图标放进系统托盘」这件事只有 `java.awt.SystemTray` 提供了 API，
 * Compose 也是包它。差异只在**菜单**用哪套实现：AWT 重型 `PopupMenu`（会卡死 EDT）
 * 还是 Swing 轻量 `JPopupMenu`（不会）。这里换的只是菜单。
 *
 * ## 中文方框与本实现的关系
 *
 * 早先曾因「菜单文字是方框」改过 Swing，后来又改回原生——因为真正的根因是
 * JBR 在 `file.encoding=UTF-8` 下把菜单字符串转 Windows ANSI 时出错，
 * 用 `-Dfile.encoding=GBK` 在 JVM 层解决（见 `desktop/build.gradle.kts`）。
 * 那次回归**不是**因为原生菜单更好，只是当时还不知道编码才是根因。
 * 现在这条编码修复仍在，Swing 菜单同样受益。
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
    labels: TrayLabels,
) {
    if (!isTraySupported) return

    val current = playback.currentPlayInfo?.song
    // 托盘提示文字：有歌就显示「歌名 - 歌手」，没歌就是应用名。
    val tooltip = current?.let { "${it.name} - ${it.artist}" } ?: appName

    // 回调都过 rememberUpdatedState：菜单与托盘图标是长期存活的对象，而 lambda 每次组合都会变。
    // 直接捕获会在第一次组合后永远指向旧的那一份（读到过期的播放状态）。
    val currentOnToggle by rememberUpdatedState(onTogglePlay)
    val currentOnPrev by rememberUpdatedState(onPrev)
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnShow by rememberUpdatedState(onShowWindow)
    val currentOnExit by rememberUpdatedState(onExit)

    // Compose 里拿不到全局 Density/LayoutDirection（内部是 internal），只能取当前组合的。
    // 托盘图标本来就是固定像素位图，密度只影响矢量资源的栅格化分辨率。
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val awtIcon: Image? = remember(icon, density, layoutDirection) {
        runCatching {
            fitForTray(icon.toAwtImage(density, layoutDirection), trayIconSize())
        }.onFailure { CLog.w(TAG, "托盘图标转换失败", it) }.getOrNull()
    }

    // 菜单 invoker（owner）。
    //
    // 必须是 `JWindow` 且**真的显示过**：
    //
    // | owner 形态 | 第 1 次 | 第 2 次 | 第 3 次 |
    // |---|---|---|---|
    // | `Frame`，从未 show | ✅ | ❌ | ❌ |
    // | `Frame`，屏幕外 show | ✅ | ❌ | ❌ |
    // | **`JWindow`，屏幕外 show** | ✅ | ✅ | ✅ |
    //
    // `JPopupMenu.setVisible` 依赖 invoker 处于可显示状态，从未显示过的 owner
    // 会在第一次关闭后永久失效，表现为「弹一次后再也弹不出来」。
    // `JWindow` 无装饰、不进任务栏，正是「只要一个可显示句柄」的场景。
    val owner = remember {
        JWindow().apply {
            background = java.awt.Color(0, 0, 0, 0)
            setSize(1, 1)
        }
    }

    DisposableEffect(Unit) {
        runCatching { owner.isVisible = true }
            .onFailure { CLog.w(TAG, "菜单 invoker 显示失败", it) }
        onDispose {
            try {
                owner.dispose()
            } catch (error: Throwable) {
                CLog.w(TAG, "释放菜单 invoker 失败", error)
            }
        }
    }

    // 菜单只建一次，文字随后单独更新。
    //
    // 不能写成 `remember(labels) { ... }`：`DisposableEffect(Unit)` 只跑一次，里面捕获的是
    // 首次组合那一份菜单；状态变化后 remember 换了新对象，但托盘监听器仍指着旧的，
    // 表现为「播放/暂停文字永远不变」。保持对象稳定、只改文字才对。
    val menu = remember {
        // 必须在建菜单项之前压掉 LAF 预留的勾选/图标列宽，否则文字会被推右 40+ px。
        installTrayMenuUiDefaults()
        buildTrayMenu(currentOnToggle, currentOnPrev, currentOnNext, currentOnShow, currentOnExit)
    }

    // 点菜单外面关闭的兜底，两层配合：
    //
    // 1. `OutsideClickDismiss`：AWTEventListener，覆盖「点击落在本进程其它窗口」。
    // 2. `GlobalMouseClickWatcher`：轮询系统级按键状态，覆盖「点击落在别的进程
    //    （桌面 / 其它程序）」——那种点击根本不进本 JVM。
    //
    // 两者都要，缺任一种场景仍会留着菜单不关。
    DisposableEffect(menu) {
        val dismiss = OutsideClickDismiss(menu.popup)
        dismiss.install()
        val watcher = GlobalMouseClickWatcher(menu.popup)
        watcher.start()
        onDispose {
            watcher.stop()
            dismiss.uninstall()
        }
    }

    // 文字每轮组合同步一次。文案来自共享资源（`Res.string.*`），不在这里写字面量；
    // 用 `SideEffect` 而不是 `LaunchedEffect`：后者首次组合跑在 `DisposableEffect` 之前。
    SideEffect {
        menu.toggle.text = labels.toggle
        menu.prev.text = labels.prev
        menu.next.text = labels.next
        menu.showWindow.text = labels.showWindow
        menu.exit.text = labels.exit
    }

    val trayHolder = remember { arrayOfNulls<TrayIcon>(1) }

    DisposableEffect(Unit) {
        val trayIcon = TrayIcon(awtIcon, tooltip).apply {
            isImageAutoSize = true
            // macOS 的菜单栏状态项点击固定展开菜单，`ActionListener` 不会被系统调用；
            // 而 Windows 上单击/双击才触发它。因此：
            // - macOS：动作键直接当作「打开菜单」（与 Compose `Tray` 的行为一致）；
            // - 其它平台：动作键是「显示主界面」，菜单走右键。
            val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
            addActionListener {
                if (isMac) showTrayMenu(owner, menu.popup) else currentOnShow()
            }
            addMouseListener(object : MouseAdapter() {
                override fun mouseReleased(event: MouseEvent) {
                    // 右键弹菜单。`isPopupTrigger` 在 Windows 上于 mouseReleased 判定，
                    // 只看 button 会在某些主题下漏掉，两种判据都认。
                    val wantsPopup = SwingUtilities.isRightMouseButton(event) || event.isPopupTrigger
                    // macOS 左键已由 ActionListener 处理，这里只补右键。
                    if (wantsPopup) showTrayMenu(owner, menu.popup)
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
            try {
                tray.remove(trayIcon)
            } catch (error: Throwable) {
                CLog.w(TAG, "移除托盘图标失败", error)
            }
        }
    }

    // 提示文字跟随当前曲目。用 `SideEffect`：`LaunchedEffect` 首次组合跑在
    // `DisposableEffect` 之前，那时 `trayHolder[0]` 还是 null，第一句提示会丢。
    // 只改自己这个图标，不遍历 `SystemTray.trayIcons`——那会误伤同进程里别人的图标。
    SideEffect {
        trayHolder[0]?.toolTip = tooltip
    }
}

/** 托盘菜单的文案。由调用方从共享资源取，避免在桌面壳层里写字面量。 */
data class TrayLabels(
    val toggle: String,
    val prev: String,
    val next: String,
    val showWindow: String,
    val exit: String,
)

/** 菜单对象与它的各项，便于逐项更新文字。 */
internal class TrayMenu(
    val popup: JPopupMenu,
    val toggle: JMenuItem,
    val prev: JMenuItem,
    val next: JMenuItem,
    val showWindow: JMenuItem,
    val exit: JMenuItem,
)

internal fun buildTrayMenu(
    onToggle: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onShowWindow: () -> Unit,
    onExit: () -> Unit,
): TrayMenu {
    val font = UIManager.getFont("MenuItem.font")
    fun item(onClick: () -> Unit) = JMenuItem().apply {
        if (font != null) this.font = font
        // **必须显式左对齐**。`AbstractButton` 的默认值是 `horizontalAlignment = CENTER`
        // （jdk 源码 AbstractButton.java: `private int horizontalAlignment = CENTER;`）。
        horizontalAlignment = SwingConstants.LEFT
        // 没有图标，且**不能留出图标间隙**：`BasicMenuItemUI.installDefaults()` 里
        // `defaultTextIconGap = menuItem.getIconTextGap()`，这个值会作为列布局的
        // `leadingGap`（`MenuItemLayoutHelper.getLeadingGap()`），即便没有图标也照样
        // 占位。实测它能贡献 13~18px 的左边距。设为 0。
        icon = null
        iconTextGap = 0
        addActionListener { onClick() }
    }
    val toggle = item(onToggle)
    val prev = item(onPrev)
    val next = item(onNext)
    val showWindow = item(onShowWindow)
    val exit = item(onExit)
    val popup = JPopupMenu().apply {
        add(toggle)
        add(prev)
        add(next)
        add(JSeparator())
        add(showWindow)
        add(exit)
    }
    return TrayMenu(popup, toggle, prev, next, showWindow, exit)
}

/**
 * 让菜单项文字真正贴左所需的 UIManager 覆盖。**必须在创建菜单项之前调用**。
 *
 * ## 为什么单独设 `horizontalAlignment = LEFT` 不够
 *
 * 在 Windows L&F 下，`MenuItemLayoutHelper` 走的是「五列布局」：勾选图标列 +
 * 图标列 + 文字列 + 加速键列 + 箭头列。即使菜单项没有图标、没有勾选态，
 * 这几列的**列宽仍会被预留**，文字被推到右边。实测（菜单宽 117）文字起始 x：
 *
 * | 配置 | 文字起始 x |
 * |---|---|
 * | 只设 `horizontalAlignment = LEFT` | **49** |
 * | `minimumTextOffset = 0` | 49（无变化） |
 * | `afterCheckIconGap = 0` | 31 |
 * | checkIcon/arrowIcon 换成 0 宽图标 | 18 |
 * | 再加 `iconTextGap = 0` | **5**（正常内边距） |
 *
 * 也就是说三处都要压掉：
 *
 * 1. `MenuItem.checkIcon` / `MenuItem.arrowIcon` → 0 宽图标。
 *    Windows L&F 的勾选图标本身约 24px 宽，这一列是最大的空白来源。
 *    **不能设成 null**：`MenuItemLayoutHelper` 拿不到图标时会退回
 *    L&F 默认值继续预留列宽，实测无效。
 * 2. `MenuItem.minimumTextOffset` → 0。它是「文字至少从这么远开始」的硬下限
 *    （`MenuItemLayoutHelper`：`if (textOffset < minTextOffset) textRect.x += ...`）。
 * 3. 菜单项的 `iconTextGap` → 0（在上面的 `item()` 里设），它决定 `leadingGap`。
 *
 * 这三项都从 `UIManager` 读、且是在菜单项构造时读到实例状态里的，所以必须
 * **先改 UIManager、后建菜单项**，顺序反了不生效（实测过）。
 *
 * 只影响本应用的 Swing 菜单，不影响 Compose 界面。
 */
internal fun installTrayMenuUiDefaults() {
    val zeroIcon = object : Icon {
        override fun paintIcon(c: java.awt.Component?, g: java.awt.Graphics?, x: Int, y: Int) = Unit
        override fun getIconWidth() = 0
        override fun getIconHeight() = 0
    }
    UIManager.put("MenuItem.checkIcon", zeroIcon)
    UIManager.put("MenuItem.arrowIcon", zeroIcon)
    UIManager.put("MenuItem.minimumTextOffset", 0)
    UIManager.put("MenuItem.afterCheckIconGap", 0)
}

/**
 * 弹出托盘菜单。
 *
 * 三件事缺一不可：
 *
 * 1. **在 EDT 上做**。托盘回调跑在 AWT 的系统托盘线程上，跨线程建/显示 Swing 弹窗
 *    会让 `MenuSelectionManager` 的内部状态错乱（表现为点了菜单项没反应）。
 * 2. **把 owner 挪到算好的位置再 `show(owner, 0, 0)`**。`show(invoker, x, y)` 以 invoker
 *    的屏幕坐标换算，用 `setLocation` + `setVisible` 手动弹出则会绕开 `show()` 的
 *    「点外面关闭」监听注册。
 * 3. **位置按原生的右下角对齐**，见 [trayMenuOwnerLocation]。
 */
private fun showTrayMenu(owner: JWindow, popup: JPopupMenu) {
    // 不能用 `MouseEvent.x/y`：TrayIcon 的坐标在 Windows 上不是屏幕绝对坐标
    // （Java 文档明确说明不可靠），直接用会把菜单弹到左上角。
    val anchor = java.awt.MouseInfo.getPointerInfo()?.location ?: return
    SwingUtilities.invokeLater {
        runCatching {
            // 先确保有量过的尺寸：新菜单首次弹出前 `preferredSize` 会触发一次布局。
            val size = popup.preferredSize
            owner.setLocation(trayMenuOwnerLocation(anchor, size))
            popup.show(owner, 0, 0)
        }.onFailure { CLog.w(TAG, "弹出托盘菜单失败", it) }
    }
}

/**
 * 「点菜单外面任何地方都关闭」的兜底。**整个应用只装一次**。
 *
 * ## 为什么 Swing 自带的机制在这里失效
 *
 * Swing 靠 `BasicPopupMenuUI.MouseGrabber` 取消菜单：菜单显示时它 `grab()` 一个窗口，
 * 并在 Windows 上由 JDK 原生侧的**其它窗口获得激活**来放掉 grab：
 *
 * ```cpp
 * // jdk/src/java.desktop/windows/native/libawt/windows/awt_Window.cpp: WmActivate
 * if (m_grabbedWindow != NULL && !m_grabbedWindow->IsOneOfOwnersOf(this)) {
 *     m_grabbedWindow->Ungrab();
 * }
 * ```
 *
 * 而我们抓的正是那个屏幕外的 1×1 `JWindow` invoker。它**不是焦点窗口**
 * （`AwtWindow::Grab()` 里专门有一条 `IsFocusableWindow()` 检查），系统不会把
 * 「点空白」当成激活目标交给它，于是这次 Ungrab 永远不会发生 ——
 * 菜单只有点到主窗口（另一个窗口被激活）才会关闭。
 *
 * 因此自己挂一个 `AWTEventListener` 兜底：任何发生在**菜单与其子组件之外**的鼠标按下
 * 都收起菜单。清理必须走 `MenuSelectionManager.clearSelectedPath()`，因为它会触发
 * `JPopupMenu.menuSelectionChanged(false)` → `setVisible(false)`；直接 `setVisible(false)`
 * 会让 `MenuSelectionManager` 的内部选中路径与实际可见性不一致。
 *
 * 监听器常驻（不随每次弹出装卸），靠 `popup.isVisible` 判断当前是否有菜单打开，
 * 这样既不会漏掉第一次点击，也不会在反复弹出时累积多个监听器。
 */
internal class OutsideClickDismiss(private val popup: JPopupMenu) : java.awt.event.AWTEventListener {
    fun install() {
        java.awt.Toolkit.getDefaultToolkit()
            .addAWTEventListener(this, java.awt.AWTEvent.MOUSE_EVENT_MASK)
    }

    fun uninstall() {
        try {
            java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(this)
        } catch (error: Throwable) {
            CLog.w(TAG, "移除托盘菜单外部点击监听失败", error)
        }
    }

    override fun eventDispatched(event: java.awt.AWTEvent) {
        val mouse = event as? MouseEvent ?: return
        if (mouse.id != MouseEvent.MOUSE_PRESSED) return
        if (!popup.isVisible) return
        // 点在菜单里（含分隔线与子组件）不处理，交给菜单自身。
        if (isInsidePopup(mouse.component, popup)) return
        // 托盘图标的点击走 AWT 托盘事件、`component` 为 null，本来就不会进这里，
        // 因此不需要额外排除「点到托盘图标」的情况。
        javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath()
    }
}

/**
 * 全局鼠标按键轮询，兜住「点在别的进程窗口上」的情况。
 *
 * ## 为什么 `AWTEventListener` 不够
 *
 * 菜单打开时，用户很可能点到**桌面**或**别的程序**的窗口上。那些点击完全不进本 JVM：
 * AWT 事件只在事件派发给本进程的组件时才产生。于是 [OutsideClickDismiss] 收不到，
 * 菜单就留在屏幕上——这正是「点空白处不消失」的残留形态。
 *
 * ## 为什么不用全局鼠标钩子
 *
 * Windows 上是 `SetWindowsHookEx(WH_MOUSE_LL)`：需要额外线程与消息循环，还要处理
 * 钩子超时（系统会静默摘掉响应慢的钩子）。只为关一个菜单引入这套机制不划算。
 * macOS 上等价物是 `CGEventTapCreate`，同样要额外线程，而且**要辅助功能权限**。
 *
 * ## 采用的办法
 *
 * 菜单显示期间以固定间隔读**系统级按键状态**，与哪个进程在前台无关，正好覆盖
 * 「点到别处」（[NativeMouseState] 里按平台分派）：
 *
 * - Windows：`GetAsyncKeyState(VK_LBUTTON/VK_RBUTTON/VK_MBUTTON)`
 * - macOS：`CGEventSourceButtonState(kCGEventSourceStateCombinedSessionState, ...)`
 *
 * 只检测「从放开到按下」的跳变，并在菜单刚弹出后的极短时间窗内忽略，
 * 避免拿来弹出菜单的那次右键被立刻当成「外部点击」。
 */
internal class GlobalMouseClickWatcher(
    private val popup: JPopupMenu,
    /** 轮询间隔。16ms 约等于一帧，既能及时关闭又几乎不耗 CPU。 */
    private val intervalMs: Long = 16,
    /** 弹出后的忽略窗口：挡住「弹出菜单那一次点击本身」。 */
    private val graceMs: Long = 120,
) {
    private var thread: Thread? = null

    @Volatile private var running = false

    fun start() {
        if (running) return
        if (!isSupportedPlatform()) return
        running = true
        val t = Thread({ loop() }, "tray-menu-outside-click").apply { isDaemon = true }
        thread = t
        t.start()
    }

    fun stop() {
        running = false
        thread = null
    }

    private fun loop() {
        var shownAt = 0L
        var wasVisible = false
        var prevDown = false
        while (running) {
            val visible = popup.isVisible
            if (visible && !wasVisible) {
                // 菜单刚出现：记录时间，并假设当前按键状态是「刚点完」。
                shownAt = System.nanoTime()
                prevDown = anyButtonDown()
            }
            wasVisible = visible
            if (!visible) {
                prevDown = anyButtonDown()
                sleepQuietly()
                continue
            }
            val down = anyButtonDown()
            val pressed = down && !prevDown
            prevDown = down
            val elapsedMs = (System.nanoTime() - shownAt) / 1_000_000
            if (pressed && elapsedMs > graceMs) {
                // 落到这里说明：菜单可见、且有一次「新的按下」。若这次按下属于菜单内部，
                // `MouseInfo` 的鼠标位置会落在菜单矩形内——那种情况交给 Swing 自己处理。
                val pointer = java.awt.MouseInfo.getPointerInfo()?.location
                if (shouldDismissForClick(pointer, popup)) {
                    val consumed = System.nanoTime()
                    SwingUtilities.invokeLater {
                        if (popup.isVisible) {
                            javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath()
                        }
                    }
                    // 简单节流：等这次点击被处理完再看下一轮，避免连点重复触发。
                    sleepUntil(consumed)
                }
            }
            sleepQuietly()
        }
    }

    private fun sleepQuietly() = sleepUntil(System.nanoTime())

    private fun sleepUntil(startNs: Long) {
        val remaining = intervalMs * 1_000_000 - (System.nanoTime() - startNs)
        if (remaining <= 0) return
        try {
            Thread.sleep(remaining / 1_000_000, (remaining % 1_000_000).toInt())
        } catch (_: InterruptedException) {
            running = false
        }
    }

    private fun anyButtonDown(): Boolean = NativeMouseState.anyButtonDown()

    /**
     * 轮询依赖平台原生的按键状态接口；Linux 没有等价的免权限接口，
     * 返回 false 退化为仅依赖 [OutsideClickDismiss]。
     */
    private fun isSupportedPlatform(): Boolean = NativeMouseState.supported
}

/** 当前平台是不是 macOS。 */
private val isMacPlatform: Boolean =
    System.getProperty("os.name").orEmpty().lowercase().contains("mac")

/** 当前平台是不是 Windows。 */
private val isWindowsPlatform: Boolean =
    System.getProperty("os.name").orEmpty().lowercase().contains("win")

/**
 * 通过 JNA 读取系统级鼠标按键状态。
 *
 * 分平台实现，两边都是「当前有没有键被按住」的全局查询，与前台是哪个进程无关：
 *
 * - **Windows**：`GetAsyncKeyState(VK_LBUTTON/VK_RBUTTON/VK_MBUTTON)`，返回值 bit15 表示按下。
 * - **macOS**：`CGEventSourceButtonState(kCGEventSourceStateCombinedSessionState, ...)`。
 *   它的返回类型是 C `bool`，**只有 1 字节**。JNA 必须按 `Byte` 接：按 `boolean`/`int`
 *   读走的是整个返回寄存器，而 SysV ABI 规定小于 32 位返回值的**高位未定义**，
 *   运气不好会把「没按下」读成「按下」，菜单会自己关掉。
 *   只读状态不需要辅助功能权限（发事件、装事件 tap 才要）。
 *
 * 类初始化失败（缺库、平台不支持）时整个门面退化为恒 false，不影响菜单可用性——
 * 那时只剩 [OutsideClickDismiss] 一层兜底。
 */
internal object NativeMouseState {
    private val windows = WindowsMouseState()

    private val mac: MacMouseState? = if (isMacPlatform) MacMouseState.create() else null

    /** 是否有可用的原生实现。**必须是计算属性**：写成 val 会读到尚未初始化的 `mac`。 */
    val supported: Boolean get() = isWindowsPlatform || (isMacPlatform && mac != null)

    fun anyButtonDown(): Boolean = when {
        isMacPlatform -> mac?.anyButtonDown() ?: false
        isWindowsPlatform -> windows.anyButtonDown()
        else -> false
    }
}

private class WindowsMouseState {
    private val user32: com.sun.jna.platform.win32.User32? = try {
        com.sun.jna.platform.win32.User32.INSTANCE
    } catch (_: Throwable) {
        null
    }

    fun anyButtonDown(): Boolean {
        val u = user32 ?: return false
        return try {
            listOf(VK_LBUTTON, VK_RBUTTON, VK_MBUTTON).any { vk ->
                (u.GetAsyncKeyState(vk).toInt() and 0x8000) != 0
            }
        } catch (_: Throwable) {
            false
        }
    }

    private companion object {
        const val VK_LBUTTON = 0x01
        const val VK_RBUTTON = 0x02
        const val VK_MBUTTON = 0x04
    }
}

/** macOS 的 CoreGraphics 按键状态查询；加载失败时 [create] 返回 null。 */
private class MacMouseState private constructor(private val coreGraphics: CoreGraphics) {
    fun anyButtonDown(): Boolean = try {
        LEFT_BUTTONS.any { button ->
            // `Byte` 见 [NativeMouseState] 的说明：C bool 只有 1 字节。
            coreGraphics.CGEventSourceButtonState(COMBINED_SESSION_STATE, button) != 0.toByte()
        }
    } catch (_: Throwable) {
        false
    }

    /** CoreGraphics 的 C 接口。函数名必须与符号完全一致（JNA 默认走符号名）。 */
    interface CoreGraphics : com.sun.jna.Library {
        fun CGEventSourceButtonState(stateId: Int, button: Int): Byte
    }

    companion object {
        /** `kCGEventSourceStateCombinedSessionState`：所有事件源的合并状态。 */
        private const val COMBINED_SESSION_STATE = 0

        /** `kCGMouseButtonLeft` / `Right` / `Center`。 */
        private const val BUTTON_LEFT = 0
        private const val BUTTON_RIGHT = 1
        private const val BUTTON_CENTER = 2

        private val LEFT_BUTTONS = intArrayOf(BUTTON_LEFT, BUTTON_RIGHT, BUTTON_CENTER)

        fun create(): MacMouseState? = try {
            MacMouseState(com.sun.jna.Native.load("CoreGraphics", CoreGraphics::class.java))
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * 一次按键跳变是否应视为「点击了菜单外部」。
 *
 * 指针落在菜单矩形内 → 不关闭（交给菜单自己处理）；否则关闭。
 * 提取成纯函数便于单测：`null`（拿不到指针位置）按外部处理，宁可多关一次。
 */
internal fun shouldDismissForClick(pointer: java.awt.Point?, popup: JPopupMenu): Boolean {
    if (pointer == null) return true
    val loc = popup.locationOnScreen ?: return true
    return !java.awt.Rectangle(loc, popup.size).contains(pointer)
}

/** [component] 是否落在 [popup] 内部（popup 自身或它的子组件）。 */
private fun isInsidePopup(component: java.awt.Component?, popup: JPopupMenu): Boolean {
    var current = component
    while (current != null) {
        if (current === popup) return true
        current = current.parent
    }
    return false
}

/**
 * 计算菜单 owner 的左上角屏幕坐标，使菜单**右下角**对齐鼠标锚点。
 *
 * 这是 Win32 托盘菜单的原生对齐方式。JDK 的 `AwtPopupMenu::Show()` 对托盘场景用的是：
 *
 * ```cpp
 * flags = TPM_NONOTIFY | TPM_RIGHTALIGN | TPM_RIGHTBUTTON | TPM_BOTTOMALIGN;
 * ```
 *
 * 即菜单的右边、下边贴着弹出点。任务栏在屏幕底部时，这就表现为菜单**向上**展开。
 * 之前用 `show(owner, 0, 0)` 把 owner 直接放在锚点，菜单从光标右下方展开，
 * 压到任务栏以外再被 Swing 边界修正弹回去，看起来「位置不自然」。
 *
 * 边界修正与原生一致：贴到屏幕外时夹回屏内，保证菜单整体可见。
 *
 * @param anchor 鼠标的屏幕坐标（弹出点）
 * @param menuSize 菜单首选尺寸
 * @param bounds 锚点所在显示器的可视区域。默认取包含锚点的那块屏幕。
 */
internal fun trayMenuOwnerLocation(
    anchor: Point,
    menuSize: java.awt.Dimension,
    bounds: Rectangle = screenBoundsContaining(anchor),
): Point {
    // 右下角对齐锚点。
    var x = anchor.x - menuSize.width
    var y = anchor.y - menuSize.height
    // 夹回可见区域：与原生一样，宁可偏离锚点也不让菜单跑出屏幕。
    val maxX = bounds.x + bounds.width - menuSize.width
    val maxY = bounds.y + bounds.height - menuSize.height
    if (x > maxX) x = maxX
    if (y > maxY) y = maxY
    if (x < bounds.x) x = bounds.x
    if (y < bounds.y) y = bounds.y
    return Point(x, y)
}

/** 找出包含 [point] 的显示器可视区域；找不到时退回到默认屏幕。 */
internal fun screenBoundsContaining(point: Point): Rectangle {
    val env = GraphicsEnvironment.getLocalGraphicsEnvironment()
    env.screenDevices.firstOrNull { it.defaultConfiguration.bounds.contains(point) }
        ?.let { return it.defaultConfiguration.bounds }
    return env.defaultScreenDevice.defaultConfiguration.bounds
}
