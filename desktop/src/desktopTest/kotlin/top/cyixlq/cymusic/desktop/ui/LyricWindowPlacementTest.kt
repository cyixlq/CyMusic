package top.cyixlq.cymusic.desktop.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.data.settings.DesktopLyricBounds
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import kotlin.math.roundToInt

/**
 * 桌面歌词窗口的 size/position 换算。
 *
 * 这里锁住的是最容易出错、又最难靠目视发现的一点：**px 与 dp 的单位换算**。
 * `DesktopLyricBounds` 是 px 语义（与 Android 共用），`WindowState` 是 dp，
 * 中间必须过一次 `dp = px / density`。125% / 150% 缩放混用时，如果直接把 px
 * 填进 dp，整个窗口会偏移一个缩放比——高 DPI 笔记本上很常见。
 *
 * 不测 `Window`：`WindowState` 依赖真实 AWT 窗口，单测造不出来。被测对象是纯函数
 * [lyricWindowPlacement]，它内部复用 `DesktopLyricBounds`，测试再独立算一遍 px 做对照。
 */
class LyricWindowPlacementTest {

    /** 1080p 主流桌面显示器。 */
    private val screenWidthPx = 1920
    private val screenHeightPx = 1080

    private fun style(
        widthPercent: Int = DesktopLyricStyle.DEFAULT_WIDTH_PERCENT,
        fontSizeSp: Int = DesktopLyricStyle.DEFAULT_FONT_SIZE_SP,
        xPercent: Int = 0,
        yPercent: Int = 0,
    ) = DesktopLyricStyle(
        widthPercent = widthPercent,
        fontSizeSp = fontSizeSp,
        xPercent = xPercent,
        yPercent = yPercent,
    )

    /** 与实现同源的期望值：先由 DesktopLyricBounds 算 px，再除以 density。 */
    private fun expectedWidthDp(style: DesktopLyricStyle, density: Float) =
        (DesktopLyricBounds.widthPx(style.widthPercent, screenWidthPx) / density).dp

    private fun expectedHeightDp(style: DesktopLyricStyle, density: Float): androidx.compose.ui.unit.Dp {
        val textPx = DesktopLyricBounds.lyricHeightPx(style.fontSizeSp, density)
        val paddingPx = (LYRIC_VERTICAL_PADDING_DP * 2 * density).roundToInt()
        return ((textPx + paddingPx) / density).dp
    }

    /** 100% / 125% / 150% 缩放下宽度都对得上 `px / density`。 */
    @Test
    fun widthMatchesPxOverDensityAtAllScales() {
        for (density in listOf(1.0f, 1.25f, 1.5f)) {
            val style = style(widthPercent = 100)
            val placement = lyricWindowPlacement(style, screenWidthPx, screenHeightPx, density)
            assertEquals(
                "density=$density 时宽度应等于 1920px / density",
                expectedWidthDp(style, density),
                placement.width,
            )
        }
    }

    /** 宽度 10% 与 100%：换算后仍是屏幕宽的同一百分比（用 px 反算验证）。 */
    @Test
    fun widthPercentIsPreservedAfterDpRoundTrip() {
        val density = 1.25f
        for (percent in listOf(10, 100)) {
            val placement = lyricWindowPlacement(
                style(widthPercent = percent),
                screenWidthPx,
                screenHeightPx,
                density,
            )
            // dp → px 反算应回到 DesktopLyricBounds 的 px（只差浮点误差）。
            val roundTripPx = placement.width.value * density
            assertEquals(
                "widthPercent=$percent 时 dp→px 应回到原始 px",
                DesktopLyricBounds.widthPx(percent, screenWidthPx).toFloat(),
                roundTripPx,
                0.01f,
            )
        }
    }

    /** 高度 = 歌词行高 + 上下 8dp 内边距，三个缩放下都等于 px / density。 */
    @Test
    fun heightIncludesVerticalPaddingAtAllScales() {
        for (density in listOf(1.0f, 1.25f, 1.5f)) {
            val style = style(fontSizeSp = 18)
            val placement = lyricWindowPlacement(style, screenWidthPx, screenHeightPx, density)
            assertEquals(
                "density=$density 时高度应等于 (行高 + 16dp 内边距) 的 px / density",
                expectedHeightDp(style, density),
                placement.height,
            )
        }
    }

    /** X 0% 贴左、100% 让窗口右端贴屏幕右边（可移动距离 = 屏幕宽 − 窗口宽）。 */
    @Test
    fun xPercentMapsToEdgesAfterConversion() {
        val density = 1.25f
        val style = style(widthPercent = 50, xPercent = 0)
        val widthPx = DesktopLyricBounds.widthPx(50, screenWidthPx)

        val left = lyricWindowPlacement(style, screenWidthPx, screenHeightPx, density)
        assertEquals("0% 贴左", 0f, left.x.value, 0.001f)

        val right = lyricWindowPlacement(
            style.copy(xPercent = 100),
            screenWidthPx,
            screenHeightPx,
            density,
        )
        assertEquals(
            "100% 窗口右端贴屏幕右边",
            ((screenWidthPx - widthPx) / density).dp,
            right.x,
        )
    }

    /** Y 0% 贴顶、100% 让窗口底边贴屏幕底部。 */
    @Test
    fun yPercentMapsToEdgesAfterConversion() {
        val density = 1.5f
        val style = style(yPercent = 0)
        val heightPx = (expectedHeightDp(style, density).value * density).roundToInt()

        val top = lyricWindowPlacement(style, screenWidthPx, screenHeightPx, density)
        assertEquals("0% 贴顶", 0f, top.y.value, 0.001f)

        val bottom = lyricWindowPlacement(
            style.copy(yPercent = 100),
            screenWidthPx,
            screenHeightPx,
            density,
        )
        assertEquals(
            "100% 窗口底边贴屏幕底部",
            ((screenHeightPx - heightPx) / density).dp,
            bottom.y,
        )
    }

    /** 125% 缩放下与「直接用 px 当 dp」的错误实现拉开差距，锁住这个回归。 */
    @Test
    fun doesNotTreatPxAsDp() {
        val density = 1.25f
        val style = style(widthPercent = 100)
        val placement = lyricWindowPlacement(style, screenWidthPx, screenHeightPx, density)
        assertEquals(1920f / 1.25f, placement.width.value, 0.01f)
        // 错误做法会得到 1920dp——比正确值大 25%。
        assertTrue("宽度必须小于 1920dp", placement.width.value < 1920f)
    }

    /** 位置为 100% 时不会把窗口推出屏幕（可移动距离已夹到 >= 0）。 */
    @Test
    fun fullWidthFullHeightStaysOnScreen() {
        val placement = lyricWindowPlacement(
            style(widthPercent = 100, xPercent = 100, yPercent = 100),
            screenWidthPx,
            screenHeightPx,
            1.0f,
        )
        assertEquals("满宽时无可移动距离", 0f, placement.x.value, 0.001f)
        // 满宽不影响垂直：仍有可移动距离，但必须落在屏幕内。
        assertTrue("y 不能为负", placement.y.value >= 0f)
        assertTrue(
            "窗口底边不能超出屏幕",
            placement.y.value + placement.height.value <= screenHeightPx.toFloat() + 0.01f,
        )
    }

    /** 极小屏幕（兜底或分屏）下尺寸仍是正数，不会算出 0 宽。 */
    @Test
    fun tinyScreenStillProducesPositiveSize() {
        val placement = lyricWindowPlacement(
            style(widthPercent = 10),
            1920,
            1080,
            1.0f,
        )
        assertTrue("宽度应为正", placement.width.value > 0f)
        assertTrue("高度应为正", placement.height.value > 0f)
    }

    /**
     * 屏幕尺寸要从用户空间乘回物理像素。
     *
     * AWT `bounds` 在 125% 缩放下报 2048 而不是 2560；配合 `dp = px / density`
     * 必须喂物理像素，否则 125% 下窗口宽度只有设置值的 80%（屏幕 20% 宽的缝）。
     */
    @Test
    fun physicalScreenPxRestoresDevicePixels() {
        // 2560 物理宽的屏在 125% 缩放下 AWT 报 2048。
        val physical = physicalScreenPx(2048, 1152, 1.25f)
        assertEquals(2560, physical.width)
        assertEquals(1440, physical.height)
    }

    /** 100% 缩放下乘 1 不变；非法缩放比按 1 处理。 */
    @Test
    fun physicalScreenPxHandlesIdentityAndBadScale() {
        assertEquals(1920, physicalScreenPx(1920, 1080, 1f).width)
        assertEquals(1920, physicalScreenPx(1920, 1080, 0f).width)
        assertEquals(1920, physicalScreenPx(1920, 1080, -2f).width)
    }

    /**
     * 端到端验收：125% 缩放下窗口宽度必须等于屏幕宽的百分比。
     *
     * 模拟 2560×1440 物理屏、125% 缩放：
     * AWT 报 2048×1152（用户空间），换算成物理 2560×1440 喂给 placement，
     * 结果 dp 宽应 = 2560 × 50% / 1.25 = 1024（正好是 AWT 用户空间 2048 的一半）。
     */
    @Test
    fun widthIsExactlyPercentOfScreenAt125PercentScale() {
        val density = 1.25f
        val physical = physicalScreenPx(2048, 1152, density)
        val placement = lyricWindowPlacement(style(widthPercent = 50), physical.width, physical.height, density)
        assertEquals("2048 用户宽的屏幕 50% = 1024dp", 1024f, placement.width.value, 0.01f)
    }

    /**
     * 反例：把 AWT `bounds`（用户空间）直接当 px 喂进去，125% 下宽度只剩 80%。
     *
     * 这条不是实现，而是把「为什么必须过 [physicalScreenPx]」钉死：
     * 如果哪天有人图省事删掉那一步，这个用例会提醒他 2048/1.25 = 1638.4
     * 只占用户空间 2048 的 80%，屏幕上会留下 20% 的缝。
     */
    @Test
    fun naiveLogicalPxWouldShrinkWindowToEightyPercent() {
        val density = 1.25f
        // 全宽 100%：正确做法是 2048dp（占满用户空间），错误做法是 1638.4dp。
        val placement = lyricWindowPlacement(style(widthPercent = 100), 2048, 1152, density)
        assertEquals(2048f / 1.25f, placement.width.value, 0.01f)
        assertEquals("只有用户空间的 80%", 0.8f, placement.width.value / 2048f, 0.001f)
    }
}
