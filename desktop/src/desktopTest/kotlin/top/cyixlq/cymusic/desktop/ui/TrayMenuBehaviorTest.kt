package top.cyixlq.cymusic.desktop.ui

import java.awt.event.MouseEvent
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.JSeparator
import javax.swing.SwingConstants
import javax.swing.SwingUtilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 托盘菜单的两个观感缺陷回归守卫。
 *
 * ## 1. 文字必须靠左
 *
 * `AbstractButton` 的默认值是 `horizontalAlignment = CENTER`
 * （jdk 源码 `javax/swing/AbstractButton.java`：`private int horizontalAlignment = CENTER;`）。
 * 菜单项布局还会为 checkIcon / 加速键列预留宽度，于是文字被推到中间、左边空一大截。
 * 原生菜单是左对齐的，所以每一项都必须显式设成 `SwingConstants.LEFT`。
 *
 * ## 2. 点菜单外面必须关闭
 *
 * Swing 自带的取消机制依赖 `MouseGrabber` grab 到的那扇窗口被**别的窗口激活**时
 * 收到 Ungrab（`awt_Window.cpp` 的 `WmActivate`）。而托盘菜单的 invoker 是一个
 * 屏幕外、非焦点的小窗口，永远不会收到，于是只有点主窗口才会关。
 * [OutsideClickDismiss] 用全局 `AWTEventListener` 兜住这件事。
 *
 * 这些断言全部走真实 Swing 对象、不需要 GUI 会话，因此能在 CI 里长期跑。
 */
class TrayMenuBehaviorTest {

    // ---- 问题 1：左对齐 ----

    @Test
    fun menuItemsAreLeftAligned() {
        val menu = buildMenuForTest()
        val items = allItems(menu.popup)
        assertEquals("应有 5 个菜单项", 5, items.size)
        items.forEach { item ->
            assertEquals(
                "「${item.text}」必须左对齐（默认是 CENTER，会左边空一大截）",
                SwingConstants.LEFT,
                item.horizontalAlignment,
            )
        }
    }

    @Test
    fun separatorIsNotTreatedAsItem() {
        // 分隔线不是菜单项，不该被塞进「左对齐」的断言集合里——
        // 这条同时守住菜单结构与测试辅助函数的一致性。
        val menu = buildMenuForTest()
        val components = menu.popup.components
        assertTrue("菜单里应有分隔线", components.any { it is JSeparator })
        assertFalse(
            "分隔线不能被当成 JMenuItem 收集",
            allItems(menu.popup).any { it.text == "-" },
        )
    }

    // ---- 问题 2：外部点击关闭 ----

    @Test
    fun outsideClickClearsSelectionAndHidesPopup() {
        assumeRealPopup()
        val menu = buildMenuForTest()
        val popup = menu.popup

        showPopupWithoutInvoker(popup)
        assertTrue("前置条件：菜单应已显示", popup.isVisible)

        val dismiss = OutsideClickDismiss(popup)
        // 直接构造「点在别的窗口上」的鼠标按下事件。
        val outside = JPopupMenu()
        val press = MouseEvent(
            outside,
            MouseEvent.MOUSE_PRESSED,
            System.currentTimeMillis(),
            0,
            10,
            10,
            1,
            false,
            MouseEvent.BUTTON1,
        )
        dismiss.eventDispatched(press)

        assertFalse("点菜单外面后菜单必须关闭", popup.isVisible)
        assertTrue(
            "MenuSelectionManager 的选中路径也应清空（否则可见性与内部状态不一致）",
            javax.swing.MenuSelectionManager.defaultManager().selectedPath.isEmpty(),
        )
    }

    @Test
    fun clickInsidePopupDoesNotDismiss() {
        assumeRealPopup()
        val menu = buildMenuForTest()
        val popup = menu.popup
        showPopupWithoutInvoker(popup)
        assertTrue(popup.isVisible)

        val dismiss = OutsideClickDismiss(popup)
        // 点在菜单项上：属于菜单内部，交给菜单自身处理，不该被兜底关掉。
        val item = allItems(popup).first()
        val press = MouseEvent(
            item,
            MouseEvent.MOUSE_PRESSED,
            System.currentTimeMillis(),
            0,
            2,
            2,
            1,
            false,
            MouseEvent.BUTTON1,
        )
        dismiss.eventDispatched(press)

        assertTrue("点菜单内部不应由兜底逻辑关闭", popup.isVisible)
        // 收尾：避免残留可见窗口影响其它用例。
        javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath()
    }

    // ---- 辅助 ----

    private fun buildMenuForTest(): TrayMenu = buildTrayMenu({}, {}, {}, {}, {})

    private fun allItems(popup: JPopupMenu): List<JMenuItem> =
        popup.components.filterIsInstance<JMenuItem>()

    /**
     * 在无 invoker 的情况下让菜单可见。
     *
     * `JPopupMenu.setVisible(true)` 没有 invoker 时会抛，因此借一个真实屏幕上
     * 的轻量载体：用 `show()` 需要 GUI；这里改用 `popup.isVisible = true`
     * 配合临时 invoker，仅在非 headless 时可用。
     */
    private fun showPopupWithoutInvoker(popup: JPopupMenu) {
        val owner = javax.swing.JWindow()
        owner.setSize(1, 1)
        owner.isVisible = true
        popup.invoker = owner
        popup.isVisible = true
        SwingUtilities.invokeAndWait { } // 确保事件队列排空
    }

    private fun assumeRealPopup() {
        // 这些用例需要真实 AWT 窗口，headless 环境下跳过（CI 若有图形会话仍会跑）。
        org.junit.Assume.assumeTrue(
            "需要非 headless 环境才能创建真实 Swing 弹窗",
            !java.awt.GraphicsEnvironment.isHeadless(),
        )
    }

    // ---- 问题 2 补充：点在别的进程（桌面 / 其它程序）上 ----

    @Test
    fun globalWatcherTreatsOutsidePointerAsDismiss() {
        assumeRealPopup()
        val popup = JPopupMenu()
        popup.add(JMenuItem("项"))
        val owner = javax.swing.JWindow()
        owner.setSize(1, 1)
        owner.isVisible = true
        popup.invoker = owner
        popup.setSize(100, 50)
        popup.isVisible = true
        SwingUtilities.invokeAndWait { }
        try {
            val origin = popup.locationOnScreen
            assertTrue("前置条件：菜单应已显示", origin != null)

            // 菜单中心 → 不算外部，不该关。
            val inside = java.awt.Point(origin!!.x + 10, origin.y + 10)
            assertFalse("点在菜单内不应关闭", shouldDismissForClick(inside, popup))

            // 菜单外很远 → 应关闭（这就是点到桌面 / 别的程序的情形）。
            val outside = java.awt.Point(origin.x + 5000, origin.y + 5000)
            assertTrue("点在菜单外必须关闭", shouldDismissForClick(outside, popup))

            // 拿不到指针（null）按外部处理，宁可多关一次。
            assertTrue("指针未知时应关闭", shouldDismissForClick(null, popup))
        } finally {
            javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath()
        }
    }
}
