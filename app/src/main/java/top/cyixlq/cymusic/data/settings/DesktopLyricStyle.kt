package top.cyixlq.cymusic.data.settings

import android.graphics.Color

/**
 * 桌面歌词外观（需求变更 2026-11-03）。
 *
 * 宽度、字号、位置与颜色全部由设置页配置，悬浮窗不支持拖动。
 * 位置以屏幕左上角为原点，单位 dp；`x`、`y` 都不允许为负，窗口必须落在屏幕可见范围内。
 */
data class DesktopLyricStyle(
    val widthDp: Int = DEFAULT_WIDTH_DP,
    val fontSizeSp: Int = DEFAULT_FONT_SIZE_SP,
    val xDp: Int = DEFAULT_X_DP,
    val yDp: Int = DEFAULT_Y_DP,
    val color: Int = DEFAULT_COLOR,
) {
    companion object {
        const val DEFAULT_WIDTH_DP = 320
        const val MIN_WIDTH_DP = 100
        const val MAX_WIDTH_DP = 1080

        const val DEFAULT_FONT_SIZE_SP = 18
        const val MIN_FONT_SIZE_SP = 10
        const val MAX_FONT_SIZE_SP = 30

        const val DEFAULT_X_DP = 0
        const val MIN_X_DP = 0
        const val MAX_X_DP = 1080

        const val DEFAULT_Y_DP = 40
        const val MIN_Y_DP = 0

        val DEFAULT_COLOR: Int = Color.WHITE
    }
}
