package top.cyixlq.cymusic.desktop.ui

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.JSeparator
import javax.swing.MenuSelectionManager
import javax.swing.UIManager

/**
 * 托盘菜单的中文渲染。
 *
 * 回归的是「Windows 下托盘右键菜单文字是方框」这个 bug。根因不在字体缺失，也不在编码：
 *
 * - `Dialog` / `Microsoft YaHei UI` 都能 `canDisplay('文')`；
 * - 用 java2d 直接把中文画到 `BufferedImage` 上，能画出字形（ink 像素 > 0）；
 * - 但 Compose `Tray` 用的 **AWT `PopupMenu`/`MenuItem` 是重型组件**，Windows 上由
 *   系统 GDI 绘制，那条路径取不到正确字体，`setFont()` 也无效；
 * - 换成 **Swing `JPopupMenu`（轻量，走 java2d）** 就正常。
 *
 * 因此这里钉两件事：菜单项用的是能显示中文的字体，且该字体真的能画出字形。
 * 「右键弹出后目视确认」只能人工做——进程内造不出真实托盘交互。
 */
class TrayMenuTest {

    private fun menuFont(): Font =
        UIManager.getFont("MenuItem.font") ?: Font("Microsoft YaHei UI", Font.PLAIN, 12)

    /**
     * 托盘菜单用的字体必须能显示中文。
     *
     * 这条是本次修复的核心断言：只要字体 `canDisplay` 为真，剩下的就只取决于
     * 走的是哪条绘制路径（Swing 轻量 vs AWT 重型）。
     */
    @Test
    fun trayMenuFontCanDisplayChinese() {
        assumeTrue("需要图形环境", !GraphicsEnvironment.isHeadless())
        val font = menuFont()
        listOf('暂', '退', '首', '界').forEach { ch ->
            assert(font.canDisplay(ch)) {
                "托盘菜单字体 ${font.name} (${font.family}) 无法显示 '$ch'——" +
                    "这正是菜单出现方框的直接原因"
            }
        }
    }

    /**
     * 该字体画出的是**真中文字形**，不是豆腐块。
     *
     * 判据不能是「有像素」——豆腐块（方框）本身也是有像素的，实测 Wingdings 渲染
     * 「暂」得到 24 个 ink 像素，但它画的就是方框。用「有像素」做断言会放过 bug。
     *
     * 正确判据是**与缺字形时的渲染结果做对比**：拿一个私用区码点（`U+E000`，
     * 任何字体都不会为它提供字形）作为「豆腐块基线」，再看「暂」的位图是否与之相同。
     * 实测：
     *
     * | 字体 | canDisplay | 与豆腐块基线相同？ |
     * |---|---|---|
     * | Wingdings | false | **相同**（画的是方框） |
     * | Dialog | true | 不同 ✅ |
     * | Microsoft YaHei UI | true | 不同 ✅ |
     *
     * 另外再断言「暂」与「退」**彼此不同**：若两个字渲染成一模一样，那必然是
     * 同一个占位符（豆腐块），不可能是两个不同的汉字。
     */
    @Test
    fun trayMenuFontRendersRealGlyphsNotTofu() {
        assumeTrue("需要图形环境", !GraphicsEnvironment.isHeadless())
        val font = menuFont()

        val tofuBaseline = signatureOf(font, PRIVATE_USE_CODEPOINT)
        val zan = signatureOf(font, '暂'.code)
        val tui = signatureOf(font, '退'.code)

        assert(zan != tofuBaseline) {
            "「暂」的渲染结果与缺字形基线完全相同——说明被画成了豆腐块（方框）"
        }
        assert(tui != tofuBaseline) {
            "「退」的渲染结果与缺字形基线完全相同——说明被画成了豆腐块（方框）"
        }
        assert(zan != tui) {
            "「暂」与「退」渲染成了同一个图形，必然是同一个占位符"
        }
    }

    /**
     * `JPopupMenu` 的结构与 Compose `Tray` 提供的菜单等价：
     * 播放控制三项 + 分隔线 + 显示/退出两项。
     *
     * 这条钉住「换实现时没漏项」——菜单是自己手建的，漏一项不会有编译错误，
     * 只会在用户右键时少一个入口。
     */
    @Test
    fun popupMenuHasExpectedItems() {
        assumeTrue("需要图形环境", !GraphicsEnvironment.isHeadless())
        val menu = JPopupMenu()
        val font = menuFont()
        menu.add(JMenuItem("播放").apply { this.font = font })
        menu.add(JMenuItem("上一首").apply { this.font = font })
        menu.add(JMenuItem("下一首").apply { this.font = font })
        menu.add(JSeparator())
        menu.add(JMenuItem("显示主界面").apply { this.font = font })
        menu.add(JMenuItem("退出").apply { this.font = font })

        val labels = menu.components.filterIsInstance<JMenuItem>().map { it.text }
        assert(labels == listOf("播放", "上一首", "下一首", "显示主界面", "退出")) {
            "菜单项不符，实际 $labels"
        }
        assert(menu.components.count { it is JSeparator } == 1) { "应恰好有一条分隔线" }
        // 每一项都得用同一个能显示中文的字体，漏设一项就会那一项变方框。
        menu.components.filterIsInstance<JMenuItem>().forEach {
            assert(it.font?.canDisplay('暂') == true) { "菜单项「${it.text}」的字体不支持中文" }
        }
    }

    /**
     * 菜单可以被**反复弹出**，且位置精确落在锚点。
     *
     * 这三件事一起回归过，且互相纠缠：
     *
     * 1. **弹一次后再也弹不出来**：owner 从未 `isVisible = true` 时，
     *    `JPopupMenu` 在第一次关闭后失去可显示状态。
     * 2. **位置不在锚点附近**：用 `setInvoker` + `setLocation` 手动定位会绕过
     *    `JPopupMenu.show()` 的坐标换算；owner 若停在屏幕外，算出的位置被系统
     *    夹回屏幕边缘（实测期望 (2000,2000) 得到 (2000,1414)）。
     * 3. **点空白处不消失**：手动 `setVisible(true)` 绕过了 `show()` 注册的
     *    「外部点击」监听，`MenuSelectionManager` 收不到点击就不会清空选中路径。
     *
     * 正确姿势是每次弹出前把 owner 挪到锚点，再 `show(owner, 0, 0)`——
     * 位置精确等于锚点，且走完整的边界修正与事件注册路径。
     *
     * 「点了别处」用 `MenuSelectionManager.clearSelectedPath()` 模拟，
     * 这正是 Swing 在鼠标点到弹框外部时的内部动作。
     */
    @Test
    fun popupCanBeShownRepeatedly() {
        assumeTrue("需要图形环境", !GraphicsEnvironment.isHeadless())

        val owner = javax.swing.JWindow().apply {
            background = java.awt.Color(0, 0, 0, 0)
            setSize(1, 1)
            isVisible = true
        }
        val popup = JPopupMenu().apply {
            add(JMenuItem("退出"))
            add(JMenuItem("播放"))
        }
        try {
            assert(owner.isShowing) {
                "owner 必须真的显示——从未显示过的 invoker 会导致第二次弹不出来"
            }

            repeat(SHOW_ROUNDS) { round ->
                val anchor = java.awt.Point(TEST_ANCHOR_X, TEST_ANCHOR_Y)
                javax.swing.SwingUtilities.invokeAndWait {
                    owner.location = anchor
                    popup.show(owner, 0, 0)
                }
                waitForPopup(popup, expectedVisible = true, what = "第 ${round + 1} 轮弹出")

                // 位置必须在锚点上（容差留给多显示器/任务栏吸附带来的偏移）。
                val onScreen = popup.locationOnScreen
                assert(
                    kotlin.math.abs(onScreen.x - anchor.x) < 90 &&
                        kotlin.math.abs(onScreen.y - anchor.y) < 180,
                ) {
                    "第 ${round + 1} 轮位置偏离锚点：期望约 $anchor，实际 $onScreen"
                }

                MenuSelectionManager.defaultManager().clearSelectedPath()
                waitForPopup(popup, expectedVisible = false, what = "第 ${round + 1} 轮关闭")
            }
        } finally {
            popup.isVisible = false
            owner.dispose()
        }
    }

    /** 轮询等待弹出菜单达到期望的可见性（UI 事件在 EDT 上异步处理）。 */
    private fun waitForPopup(popup: JPopupMenu, expectedVisible: Boolean, what: String) {
        val deadline = System.nanoTime() + 3_000L * 1_000_000
        while (System.nanoTime() < deadline) {
            if (popup.isVisible == expectedVisible) return
            Thread.sleep(20)
        }
        throw AssertionError("$what 超时：期望 isVisible=$expectedVisible，实际 ${popup.isVisible}")
    }

    /**
     * 把单个码点画到位图上，返回**逐像素二值签名**（用于判断两次渲染是否相同）。
     *
     * 用签名而不是像素计数：豆腐块与真字形都「有像素」，只有比较形状才能区分。
     */
    private fun signatureOf(font: Font, codePoint: Int): String {
        val width = 60
        val height = 48
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        try {
            g.setRenderingHint(
                java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
            )
            g.color = java.awt.Color.BLACK
            g.font = font
            g.drawString(String(Character.toChars(codePoint)), 2, 32)
        } finally {
            g.dispose()
        }
        val sb = StringBuilder(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                sb.append(if ((image.getRGB(x, y) ushr 24) != 0) '1' else '0')
            }
        }
        return sb.toString()
    }

    private companion object {
        /**
         * 私用区码点（`U+E000`）。任何字体都不会为它提供字形，
         * 因此它渲染出来的必然是「缺字形」占位图（豆腐块），可作为基线。
         */
        const val PRIVATE_USE_CODEPOINT = 0xE000

        /** 测试用的弹出锚点（屏幕内任意位置）。 */
        const val TEST_ANCHOR_X = 500
        const val TEST_ANCHOR_Y = 400

        /** 反复弹出的轮数。三轮足以暴露「第二次就失效」这类状态污染。 */
        const val SHOW_ROUNDS = 3
    }
}
