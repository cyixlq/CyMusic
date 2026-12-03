package top.cyixlq.cymusic.data.settings

/**
 * 桌面歌词外观（需求变更 2026-11-14）。
 *
 * 宽度与位置改用**百分比**而不是 dp/sx 绝对像素：
 * - 宽度百分比相对**屏幕宽**；竖屏、横屏都以当前屏幕宽度为 100%，转屏时自动按新宽度换算。
 * - 水平位置 0% 让歌词左边贴屏幕最左端，100% 让右边贴屏幕最右端（中间线性插值）。
 * - 垂直位置同理：0% 顶边贴屏幕顶部，100% 底边贴屏幕底部。
 *
 * 用百分比的直接好处是**位置与分辨率无关**：同一份配置在竖屏、横屏、分屏下都落在
 * 相同的相对位置，转屏后不需要再把数值夹回屏幕范围（旧实现就是这么做的）。
 *
 * `color` 用 ARGB 整数表示（与 `android.graphics.Color` 编码一致），
 * 不依赖 Android 类，桌面端可直接传给 Compose 的 `Color(value.toULong())`。
 */
data class DesktopLyricStyle(
    val widthPercent: Int = DEFAULT_WIDTH_PERCENT,
    val fontSizeSp: Int = DEFAULT_FONT_SIZE_SP,
    val xPercent: Int = DEFAULT_X_PERCENT,
    val yPercent: Int = DEFAULT_Y_PERCENT,
    val color: Int = DEFAULT_COLOR,
) {
    companion object {
        /** 默认宽度：接近旧版的 320dp/360dp 屏幕。 */
        const val DEFAULT_WIDTH_PERCENT = 90
        const val MIN_WIDTH_PERCENT = 10
        const val MAX_WIDTH_PERCENT = 100

        const val DEFAULT_FONT_SIZE_SP = 18
        const val MIN_FONT_SIZE_SP = 10
        const val MAX_FONT_SIZE_SP = 30

        const val DEFAULT_X_PERCENT = 0
        const val DEFAULT_Y_PERCENT = 5

        const val MIN_PERCENT = 0
        const val MAX_PERCENT = 100

        /** ARGB 不透明白色，等价于 `android.graphics.Color.WHITE`。 */
        const val DEFAULT_COLOR: Int = 0xFFFFFFFF.toInt()
    }
}
