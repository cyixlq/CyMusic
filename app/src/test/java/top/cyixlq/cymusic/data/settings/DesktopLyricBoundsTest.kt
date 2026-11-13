package top.cyixlq.cymusic.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 状态栏歌词的百分比几何换算（需求变更 2026-11-14）。
 *
 * 核心约定：
 * 1. 宽度 = 屏幕宽 × 百分比，竖屏横屏都以**当前屏幕宽度**为 100%。
 * 2. 水平 0% 让左边贴屏幕最左端，100% 让右边贴屏幕最右端。
 * 3. 垂直 0% 让顶边贴屏幕顶部，100% 让底边贴屏幕底部。
 * 4. 转屏后同一份配置映射到新屏幕，不需要把百分比改掉。
 */
class DesktopLyricBoundsTest {

    /** 常见竖屏：1080x2400 px。 */
    private val portraitWidth = 1080
    private val portraitHeight = 2400

    /** 横屏：2400x1080 px。 */
    private val landscapeWidth = 2400
    private val landscapeHeight = 1080

    /** 宽度百分比直接乘屏幕宽。 */
    @Test
    fun widthIsPercentageOfScreenWidth() {
        assertEquals(1080, DesktopLyricBounds.widthPx(100, portraitWidth))
        assertEquals(540, DesktopLyricBounds.widthPx(50, portraitWidth))
        assertEquals(108, DesktopLyricBounds.widthPx(10, portraitWidth))
    }

    /** 横屏时 100% 是横屏宽度，而不是竖屏宽度。 */
    @Test
    fun widthUsesCurrentScreenWidthInLandscape() {
        assertEquals(2400, DesktopLyricBounds.widthPx(100, landscapeWidth))
        assertEquals(1200, DesktopLyricBounds.widthPx(50, landscapeWidth))
    }

    /** 宽度越界百分比被夹到 10%–100%：既不会超出屏幕，也不会小到看不见。 */
    @Test
    fun widthNeverExceedsScreen() {
        assertEquals("超过 100% 按满屏算", 1080, DesktopLyricBounds.widthPx(150, portraitWidth))
        assertEquals("负数按 10% 下限算", 108, DesktopLyricBounds.widthPx(-20, portraitWidth))
    }

    /** 水平 0% 贴左、100% 让右端贴屏幕右边。 */
    @Test
    fun xPercentMapsToLeftAndRightEdges() {
        val width = DesktopLyricBounds.widthPx(50, portraitWidth) // 540

        assertEquals("0% 左边对齐屏幕最左端", 0, DesktopLyricBounds.xPx(0, portraitWidth, width))
        assertEquals("100% 右端对齐屏幕最右端", 540, DesktopLyricBounds.xPx(100, portraitWidth, width))
        assertEquals("50% 居中", 270, DesktopLyricBounds.xPx(50, portraitWidth, width))
    }

    /** 宽度占满屏幕时没有可移动距离，任何百分比都只落在 0。 */
    @Test
    fun fullWidthLeavesNoHorizontalTravel() {
        val width = DesktopLyricBounds.widthPx(100, portraitWidth)

        assertEquals(0, DesktopLyricBounds.travelXPx(portraitWidth, width))
        assertEquals(0, DesktopLyricBounds.xPx(100, portraitWidth, width))
    }

    /** 垂直 0% 贴顶、100% 让底边贴屏幕底部。 */
    @Test
    fun yPercentMapsToTopAndBottomEdges() {
        val lyricHeight = 100

        assertEquals(0, DesktopLyricBounds.yPx(0, portraitHeight, lyricHeight))
        assertEquals(
            "100% 底边对齐屏幕底边",
            portraitHeight - lyricHeight,
            DesktopLyricBounds.yPx(100, portraitHeight, lyricHeight),
        )
    }

    /** 同一个百分比在竖屏 / 横屏下都落在相对位置。 */
    @Test
    fun samePercentLandsRelativelyOnBothOrientations() {
        val width = DesktopLyricBounds.widthPx(50, portraitWidth)

        val portraitX = DesktopLyricBounds.xPx(50, portraitWidth, width)
        val landscapeX = DesktopLyricBounds.xPx(50, landscapeWidth, DesktopLyricBounds.widthPx(50, landscapeWidth))

        // 都是「可移动距离的一半」
        assertEquals((portraitWidth - width) / 2, portraitX)
        assertEquals((landscapeWidth - 1200) / 2, landscapeX)
    }

    /** 转屏不需要改配置：百分比原样保留。 */
    @Test
    fun rotationKeepsPercentagesUntouched() {
        val style = DesktopLyricStyle(widthPercent = 70, xPercent = 30, yPercent = 20)

        assertEquals(style, DesktopLyricBounds.constrain(style))
    }

    /** 只有越界的百分比被夹回区间。 */
    @Test
    fun constrainClampsPercentagesOnly() {
        val style = DesktopLyricStyle(widthPercent = 5, xPercent = 150, yPercent = -30)

        val constrained = DesktopLyricBounds.constrain(style)

        assertEquals("宽度下限 10%", 10, constrained.widthPercent)
        assertEquals("位置上限 100%", 100, constrained.xPercent)
        assertEquals("位置下限 0%", 0, constrained.yPercent)
    }

    /** 极小屏幕/异常尺寸下不能出现负数偏移。 */
    @Test
    fun degenerateScreenDoesNotProduceNegativeOffsets() {
        assertEquals(0, DesktopLyricBounds.travelXPx(screenWidthPx = 100, widthPx = 400))
        assertEquals(0, DesktopLyricBounds.travelYPx(screenHeightPx = 10, lyricHeightPx = 200))
    }

    /** 歌词高度按字号 × scaledDensity 估算。 */
    @Test
    fun lyricHeightScalesWithFontSize() {
        assertEquals(27, DesktopLyricBounds.lyricHeightPx(fontSizeSp = 18, scaledDensity = 1f))
        assertEquals(54, DesktopLyricBounds.lyricHeightPx(fontSizeSp = 18, scaledDensity = 2f))
    }
}
