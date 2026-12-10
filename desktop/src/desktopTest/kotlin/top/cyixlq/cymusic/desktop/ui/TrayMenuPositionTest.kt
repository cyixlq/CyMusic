package top.cyixlq.cymusic.desktop.ui

import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 托盘菜单定位：必须与 Win32 原生托盘菜单对齐（右下角贴锚点）。
 *
 * 回归背景：上一版用 `popupMenu.show(owner, 0, 0)` 把 owner 直接放在光标处，
 * 菜单从光标**右下方**展开，任务栏在屏幕底部时会压到任务栏外、再被 Swing
 * 边界修正弹回来，用户反馈「位置不自然」。JDK 的托盘路径用的是：
 *
 * ```
 * flags = TPM_NONOTIFY | TPM_RIGHTALIGN | TPM_RIGHTBUTTON | TPM_BOTTOMALIGN;
 * ```
 *
 * 也就是菜单的右边缘、下边缘贴着弹出点 —— 任务栏在底部时表现为**向上**展开。
 */
class TrayMenuPositionTest {

    private val screen = Rectangle(0, 0, 1920, 1080)
    private val menuSize = Dimension(180, 160)

    @Test
    fun menuOpensUpAndLeftFromAnchor() {
        // 鼠标在托盘图标上（靠近屏幕右下角）。
        val pos = trayMenuOwnerLocation(Point(1800, 1050), menuSize, screen)

        // 右下角对齐：x + width == anchor.x，y + height == anchor.y
        assertEquals("菜单右边缘应贴锚点", 1800, pos.x + menuSize.width)
        assertEquals("菜单下边缘应贴锚点", 1050, pos.y + menuSize.height)
        // 也就是向左、向上展开。
        assertEquals(1620, pos.x)
        assertEquals(890, pos.y)
    }

    @Test
    fun positionIsClampedInsideScreen() {
        // 锚点贴着屏幕左上角时，右下角对齐会算出负坐标，必须夹回屏内。
        val pos = trayMenuOwnerLocation(Point(50, 40), menuSize, screen)

        assert(pos.x >= screen.x) { "不应超出屏幕左边：${pos.x}" }
        assert(pos.y >= screen.y) { "不应超出屏幕上边：${pos.y}" }
        assertEquals(0, pos.x)
        assertEquals(0, pos.y)
    }

    @Test
    fun menuStaysFullyVisibleAtFarEdge() {
        // 锚点在最右下角：右/下对齐后整体仍应在屏内，不能有任何一部分被切掉。
        val pos = trayMenuOwnerLocation(Point(1920, 1080), menuSize, screen)

        assert(pos.x + menuSize.width <= screen.x + screen.width) { "菜单不能超出右边界" }
        assert(pos.y + menuSize.height <= screen.y + screen.height) { "菜单不能超出下边界" }
        assertEquals(1740, pos.x)
        assertEquals(920, pos.y)
    }

    @Test
    fun worksOnSecondaryMonitorWithNegativeOrigin() {
        // 副屏可能在主屏左侧（负坐标），夹取必须按该屏边界而不是以 0 为原点。
        val leftScreen = Rectangle(-1280, 0, 1280, 720)

        // 1) 正常位置：右/下角对齐后仍在副屏内，不该被夹。
        val inside = trayMenuOwnerLocation(Point(-40, 700), menuSize, leftScreen)
        assertEquals(-220, inside.x) // -40 - 180
        assertEquals(540, inside.y) // 700 - 160

        // 2) 贴着副屏左边缘：右下角对齐会算出 -1280 以外，必须夹到副屏左边界。
        //    这是「不能用 0 当原点」的关键情形——若按 0 夹取会落到正坐标、跑到主屏上。
        val clamped = trayMenuOwnerLocation(Point(-1270, 700), menuSize, leftScreen)
        assertEquals(-1280, clamped.x)
    }
}
