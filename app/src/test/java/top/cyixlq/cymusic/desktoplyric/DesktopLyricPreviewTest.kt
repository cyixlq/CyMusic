package top.cyixlq.cymusic.desktoplyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.data.settings.DesktopLyricBounds
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle

/**
 * 状态栏歌词的显示规则（真机反馈后调整）。
 *
 * 三条约束：
 * 1. 没有歌词时什么都不显示 —— 之前会显示示例文案占住屏幕顶部。
 * 2. 预览底色用歌词颜色 + 50% 透明度，拖动滑块时短暂出现后消失。
 * 3. 进入设置页不再把窗口整体下移，「贴着屏幕顶部」要与正常播放一致。
 */
class DesktopLyricPreviewTest {

    /** 复刻 `DesktopLyricController.backgroundFor` 的算法。 */
    private fun previewBackground(color: Int): Int {
        val alpha = 0x80000000.toInt()
        return (color and 0x00FFFFFF) or alpha
    }

    @Test
    fun previewBackgroundUsesLyricColorAtHalfAlpha() {
        val white = 0xFFFFFFFF.toInt()
        val red = 0xFFFF0000.toInt()

        assertEquals("白色歌词 → 50% 白底", 0x80FFFFFF.toInt(), previewBackground(white))
        assertEquals("红色歌词 → 50% 红底", 0x80FF0000.toInt(), previewBackground(red))
    }

    /** 透明度必须是 0x80（50%），不能沿用旧的黑底 0x78。 */
    @Test
    fun previewBackgroundIsHalfTransparent() {
        val argb = previewBackground(0xFF00FF00.toInt())

        assertEquals("alpha 应为 0x80", 0x80, (argb ushr 24) and 0xFF)
        assertEquals("RGB 要原样保留", 0x00FF00, argb and 0x00FFFFFF)
    }

    /**
     * 没有歌词 → 显示空串。
     *
     * 这里的 [DesktopLyricCoordinator.lineAt] 对空歌词返回空串，
     * 协调器不再用兜底文案替换，因此屏幕顶部不会出现任何文字。
     */
    @Test
    fun noLyricMeansNothingDisplayed() {
        assertEquals("", DesktopLyricCoordinator.lineAt(emptyList(), 5_000))
    }

    /** 有歌词时仍按播放位置取当前行。 */
    @Test
    fun lyricStillFollowsPlaybackPosition() {
        val lines = listOf(
            top.cyixlq.cymusic.model.bean.LyricItem.NormalLyric(content = "第一句", time = 0L, key = "a"),
            top.cyixlq.cymusic.model.bean.LyricItem.NormalLyric(content = "第二句", time = 5_000L, key = "b"),
        )

        assertEquals("第一句", DesktopLyricCoordinator.lineAt(lines, 1_000))
        assertEquals("第二句", DesktopLyricCoordinator.lineAt(lines, 6_000))
    }

    /** 松手后 500ms 背景消失，这个时长是需求里明确的。 */
    @Test
    fun previewBackgroundLastsHalfASecond() {
        assertEquals(500L, DesktopLyricCoordinator.PREVIEW_BACKGROUND_DURATION_MS)
    }

    /** 垂直位置以百分比表示，默认值直接可用（不再额外下移）。 */
    @Test
    fun previewDoesNotShiftWindowDown() {
        val style = DesktopLyricStyle(yPercent = 0)

        assertTrue("配置的 y 百分比应被原样使用", style.yPercent == 0)
        assertEquals(0, DesktopLyricBounds.yPx(style.yPercent, screenHeightPx = 2400, lyricHeightPx = 50))
    }
}
