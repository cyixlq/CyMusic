package top.cyixlq.cymusic.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 状态栏歌词的屏幕边界约束。
 *
 * 需求：歌词永远完整落在屏幕内；水平/垂直位置滑块的可达范围随屏幕与歌词尺寸变化，
 * 横竖屏切换后不会跑到屏幕外。
 */
class DesktopLyricBoundsTest {

    /** 常见竖屏：1080x2400 px @ 3x → 360x800 dp。 */
    private val portraitWidth = 360
    private val portraitHeight = 800

    /** 横屏：800x360 dp。 */
    private val landscapeWidth = 800
    private val landscapeHeight = 360

    /** 宽度上限取屏幕窄边：竖屏时不超 360，横屏时不超 360（高度更小）。 */
    @Test
    fun maxWidthUsesScreenShortEdge() {
        assertEquals(360, DesktopLyricBounds.maxWidthDp(portraitWidth, portraitHeight))
        assertEquals(360, DesktopLyricBounds.maxWidthDp(landscapeWidth, landscapeHeight))
    }

    /** 水平位置拉到最右时，歌词右端正好贴屏幕右边。 */
    @Test
    fun maxXLeavesLyricFullyInside() {
        assertEquals(160, DesktopLyricBounds.maxXDp(screenWidthDp = 360, widthDp = 200))
        // 宽度占满屏幕时不能再横向移动。
        assertEquals(0, DesktopLyricBounds.maxXDp(screenWidthDp = 360, widthDp = 360))
    }

    /** 垂直位置上限扣掉了歌词自身高度。 */
    @Test
    fun maxYSubtractsLyricHeight() {
        val height = DesktopLyricBounds.lyricHeightDp(fontSizeSp = 20)

        assertEquals(800 - height, DesktopLyricBounds.maxYDp(800, fontSizeSp = 20))
    }

    /** 宽度越界时收敛到窄边，x 也跟着收敛。 */
    @Test
    fun constrainClampsWidthThenX() {
        val style = DesktopLyricStyle(widthDp = 9999, xDp = 9999, yDp = 0)

        val constrained = DesktopLyricBounds.constrain(style, portraitWidth, portraitHeight)

        assertEquals("宽度收敛到窄边", 360, constrained.widthDp)
        assertEquals("宽度占满后 x 只能为 0", 0, constrained.xDp)
    }

    /**
     * 转屏：横屏下合法的位置，转到竖屏后必须被拉回屏幕内。
     *
     * 横屏 800 宽时 x=500 合法（右端正好贴边），转成 360 宽后歌词只有 60 的余量，
     * 不收敛就会有一大半跑到屏幕外。
     */
    @Test
    fun rotationPullsPositionBackIntoBounds() {
        val landscapeStyle = DesktopLyricStyle(widthDp = 300, xDp = 500, yDp = 300)
        // 先在横屏下确认这份配置本身是合法的。
        assertEquals(landscapeStyle, DesktopLyricBounds.constrain(landscapeStyle, landscapeWidth, landscapeHeight))

        val rotated = DesktopLyricBounds.constrain(landscapeStyle, portraitWidth, portraitHeight)

        assertEquals("宽度仍合法", 300, rotated.widthDp)
        assertEquals("x 被拉回到 360 - 300", 60, rotated.xDp)
        assertEquals("原本合法的 y 不应被改动", 300, rotated.yDp)
    }

    /** 横屏时高度变矮，垂直位置必须跟着收敛。 */
    @Test
    fun rotationToLandscapeClampsY() {
        val portraitStyle = DesktopLyricStyle(widthDp = 200, xDp = 100, yDp = 700)

        val rotated = DesktopLyricBounds.constrain(portraitStyle, landscapeWidth, landscapeHeight)

        assertEquals(
            "横屏高度只有 360，y 必须收敛",
            DesktopLyricBounds.maxYDp(landscapeHeight, portraitStyle.fontSizeSp),
            rotated.yDp,
        )
    }

    /** 已经合法的样式不应被改动（避免每次应用都微调位置）。 */
    @Test
    fun legalStyleIsUnchanged() {
        val style = DesktopLyricStyle(widthDp = 200, xDp = 50, yDp = 40)

        assertEquals(style, DesktopLyricBounds.constrain(style, portraitWidth, portraitHeight))
    }

    /** 滑块区间与约束用的是同一份计算，不会出现「滑块允许拖到屏幕外」。 */
    @Test
    fun sliderRangesMatchConstraints() {
        assertEquals(DesktopLyricStyle.MIN_WIDTH_DP..360, DesktopLyricBounds.widthRange(portraitWidth, portraitHeight))
        assertEquals(0..160, DesktopLyricBounds.xRange(360, 200))
        assertEquals(
            0..DesktopLyricBounds.maxYDp(800, 18),
            DesktopLyricBounds.yRange(800, 18),
        )
    }

    /** 极小屏幕/异常值下不能出现负区间。 */
    @Test
    fun degenerateScreenDoesNotProduceNegativeRanges() {
        assertEquals(0, DesktopLyricBounds.maxXDp(screenWidthDp = 100, widthDp = 360))
        assertEquals(0, DesktopLyricBounds.maxYDp(screenHeightDp = 10, fontSizeSp = 30))
    }
}
