package top.cyixlq.cymusic.data.settings

import kotlin.math.roundToInt

/**
 * 状态栏歌词的显示边界约束。
 *
 * 目标：**歌词永远完整落在当前屏幕内**，与宽度、横竖屏都不冲突。
 *
 * 规则（对齐主流音乐 App）：
 * - 宽度上限 = 屏幕「窄边」长度。竖屏时窄边是宽度、横屏时窄边是高度，
 *   因此同一份配置在两种方向下都不会超出短边。
 * - 水平位置范围 = `0 .. 屏幕宽 - 歌词宽`：拉到最左贴着屏幕左边，拉到最右让右端贴着屏幕右边。
 * - 垂直位置范围 = `0 .. 屏幕高 - 歌词高`，同理。
 *
 * 把范围计算集中在这里，设置页滑块与悬浮窗用的是同一套数字，
 * 不会出现「滑块允许拖到屏幕外」这种不一致。
 */
object DesktopLyricBounds {

    /** 歌词行高估算：字号 × 该系数。用于在尚未测量到实际高度时限制垂直位置。 */
    private const val LINE_HEIGHT_FACTOR = 1.5f

    /** 歌词高度估算（dp）。 */
    fun lyricHeightDp(fontSizeSp: Int): Int =
        (fontSizeSp * LINE_HEIGHT_FACTOR).roundToInt().coerceAtLeast(1)

    /** 宽度上限：屏幕窄边。 */
    fun maxWidthDp(screenWidthDp: Int, screenHeightDp: Int): Int =
        minOf(screenWidthDp, screenHeightDp).coerceAtLeast(DesktopLyricStyle.MIN_WIDTH_DP)

    /** 水平位置可达的最大值；宽度已占满屏幕时为 0。 */
    fun maxXDp(screenWidthDp: Int, widthDp: Int): Int =
        (screenWidthDp - widthDp).coerceAtLeast(0)

    /** 垂直位置可达的最大值；歌词高已占满屏幕时为 0。 */
    fun maxYDp(screenHeightDp: Int, fontSizeSp: Int): Int =
        (screenHeightDp - lyricHeightDp(fontSizeSp)).coerceAtLeast(0)

    /**
     * 把样式收敛到当前屏幕范围内。
     *
     * 依次收敛宽度 → 水平 → 垂直：宽度先变，x 的上限随之变化，
     * 顺序反过来会得到一个已经越界的 x。
     * 横竖屏切换后调用这个方法，就能把原来的位置重新摆回屏幕内，
     * 不会出现「转屏后歌词跑到屏幕外」。
     */
    fun constrain(
        style: DesktopLyricStyle,
        screenWidthDp: Int,
        screenHeightDp: Int,
    ): DesktopLyricStyle {
        val width = style.widthDp
            .coerceIn(DesktopLyricStyle.MIN_WIDTH_DP, maxWidthDp(screenWidthDp, screenHeightDp))
        val x = style.xDp.coerceIn(0, maxXDp(screenWidthDp, width))
        val y = style.yDp.coerceIn(0, maxYDp(screenHeightDp, style.fontSizeSp))
        return style.copy(widthDp = width, xDp = x, yDp = y)
    }

    /** 供设置页直接构造滑块区间。 */
    fun widthRange(screenWidthDp: Int, screenHeightDp: Int): IntRange =
        DesktopLyricStyle.MIN_WIDTH_DP..maxWidthDp(screenWidthDp, screenHeightDp)

    fun xRange(screenWidthDp: Int, widthDp: Int): IntRange =
        0..maxXDp(screenWidthDp, widthDp)

    fun yRange(screenHeightDp: Int, fontSizeSp: Int): IntRange =
        0..maxYDp(screenHeightDp, fontSizeSp)
}
