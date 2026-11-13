package top.cyixlq.cymusic.data.settings

import kotlin.math.roundToInt

/**
 * 状态栏歌词的几何换算（需求变更 2026-11-14）。
 *
 * 配置项以**百分比**存储，这里负责把百分比换算成当前屏幕下的绝对像素：
 *
 * - **宽度**：屏幕宽度 × 百分比。竖屏、横屏都以当前屏幕宽度为 100%，
 *   转屏后自动按新宽度重算，不需要保存两套数值。
 * - **水平位置**：可移动范围 = 屏幕宽 − 歌词宽。0% 让歌词左边贴屏幕最左端，
 *   100% 让右边贴屏幕最右端，中间线性插值。
 * - **垂直位置**：可移动范围 = 屏幕高 − 歌词高，0% 顶边贴顶、100% 底边贴底。
 *
 * 因为所有位置都是相对量，转屏 / 分屏后**不需要再「夹回屏幕内」**——
 * 旧实现存的是 dp 绝对值，转屏时必须重新收敛，也正是「设置值被悄悄改掉」的来源。
 */
object DesktopLyricBounds {

    /** 歌词行高估算系数：字号 × 该系数。仅在尚未测量到实际高度时使用。 */
    private const val LINE_HEIGHT_FACTOR = 1.5f

    /** 歌词高度估算（px）。[scaledDensity] 是 sp → px 的换算比。 */
    fun lyricHeightPx(fontSizeSp: Int, scaledDensity: Float): Int =
        (fontSizeSp * scaledDensity * LINE_HEIGHT_FACTOR).roundToInt().coerceAtLeast(1)

    /** 宽度百分比换算成像素；越界百分比先夹到 10%–100%，结果不会超过屏幕宽。 */
    fun widthPx(widthPercent: Int, screenWidthPx: Int): Int {
        val percent = widthPercent.coerceIn(
            DesktopLyricStyle.MIN_WIDTH_PERCENT,
            DesktopLyricStyle.MAX_WIDTH_PERCENT,
        )
        val screen = screenWidthPx.coerceAtLeast(1)
        return (screen * percent / 100f)
            .roundToInt()
            .coerceIn(1, screen)
    }

    /** 水平方向的可移动距离：歌词右边能贴到屏幕右边时的位移量。 */
    fun travelXPx(screenWidthPx: Int, widthPx: Int): Int =
        (screenWidthPx - widthPx).coerceAtLeast(0)

    /** 垂直方向的可移动距离：歌词底边能贴到屏幕底部时的位移量。 */
    fun travelYPx(screenHeightPx: Int, lyricHeightPx: Int): Int =
        (screenHeightPx - lyricHeightPx).coerceAtLeast(0)

    /** 水平位置的绝对像素：0% 贴左、100% 贴右。 */
    fun xPx(xPercent: Int, screenWidthPx: Int, widthPx: Int): Int =
        (travelXPx(screenWidthPx, widthPx) * clampPercent(xPercent) / 100f).roundToInt()

    /** 垂直位置的绝对像素：0% 贴顶、100% 贴底。 */
    fun yPx(yPercent: Int, screenHeightPx: Int, lyricHeightPx: Int): Int =
        (travelYPx(screenHeightPx, lyricHeightPx) * clampPercent(yPercent) / 100f).roundToInt()

    fun clampPercent(percent: Int): Int = percent.coerceIn(DesktopLyricStyle.MIN_PERCENT, DesktopLyricStyle.MAX_PERCENT)

    /**
     * 把样式的百分比收敛到合法区间。
     *
     * 只夹百分比本身，不再依赖屏幕尺寸：宽度 10%–100%，位置 0%–100%。
     * 这样横竖屏切换时配置值原样保留，用户看到的数字不会被后台悄悄改动。
     */
    fun constrain(style: DesktopLyricStyle): DesktopLyricStyle = style.copy(
        widthPercent = style.widthPercent.coerceIn(
            DesktopLyricStyle.MIN_WIDTH_PERCENT,
            DesktopLyricStyle.MAX_WIDTH_PERCENT,
        ),
        xPercent = clampPercent(style.xPercent),
        yPercent = clampPercent(style.yPercent),
    )
}
