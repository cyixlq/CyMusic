package top.cyixlq.cymusic.desktop.ui

import java.awt.image.BufferedImage
import javax.swing.JMenuItem
import javax.swing.UIManager
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 一次性取证：把真实菜单渲染成图片，测出文字实际出现的最左列。
 *
 * 上一轮的断言只校验了 `horizontalAlignment` 属性值，没有验证真实排版结果，
 * 这会掩盖「属性改了但观感没变」的情况。这里改用像素证据：渲染整张菜单，
 * 统计每行里最左侧出现墨迹的 x 坐标。
 */
class TrayMenuAlignmentTest {

    /**
     * 断言：真实菜单（Windows L&F）里文字必须贴近左边。
     *
     * 这是像素级断言——上一轮只断言 `horizontalAlignment` 属性值，结果属性改了、
     * 观感没改（Windows L&F 的勾选/图标列宽把文字推到了 x=49）。
     * 现在直接渲染成图、量第一列墨迹。
     */
    @Test
    fun realMenuTextStartsNearLeftEdgeUnderWindowsLaf() {
        try {
            UIManager.setLookAndFeel("com.sun.java.swing.plaf.windows.WindowsLookAndFeel")
        } catch (e: Throwable) {
            org.junit.Assume.assumeTrue("Windows L&F 不可用", false)
        }
        installTrayMenuUiDefaults()
        val m = buildTrayMenu({}, {}, {}, {}, {})
        m.toggle.text = "暂停"
        m.prev.text = "上一首"
        m.next.text = "下一首"
        m.showWindow.text = "显示主界面"
        m.exit.text = "退出"

        val popup = m.popup
        popup.setSize(popup.preferredSize)
        popup.doLayout()
        for (c in popup.components) c.setSize(c.width.coerceAtLeast(1), c.height.coerceAtLeast(1))

        val img = BufferedImage(popup.width.coerceAtLeast(1), popup.height.coerceAtLeast(1), BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        try {
            popup.paint(g)
        } finally {
            g.dispose()
        }

        val items = popup.components.filterIsInstance<JMenuItem>()
        assertTrue("应有 5 个菜单项", items.size == 5)

        // 量出「文字第一个墨迹列」与「菜单左边缘」的距离。
        items.forEach { item ->
            var minX = img.width
            for (y in item.y until (item.y + item.height).coerceAtMost(img.height)) {
                for (x in 0 until img.width) {
                    val argb = img.getRGB(x, y)
                    val r = (argb shr 16) and 0xFF
                    val gg = (argb shr 8) and 0xFF
                    val b = argb and 0xFF
                    val a = (argb ushr 24) and 0xFF
                    if (a > 128 && r < 100 && gg < 100 && b < 100 && x < minX) minX = x
                }
            }
            assertTrue("「${item.text}」应有文字墨迹", minX < img.width)
            // 修复前是 49（菜单宽 117）。正常内边距是 5~10。
            assertTrue(
                "「${item.text}」文字起始 x=$minX，应贴近左边（<=12）。" +
                    "偏大说明 LAF 的勾选/图标列宽又被预留了。",
                minX <= 12,
            )
        }
    }
}
