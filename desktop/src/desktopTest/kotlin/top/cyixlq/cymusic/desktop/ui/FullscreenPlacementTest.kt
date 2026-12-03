package top.cyixlq.cymusic.desktop.ui

import androidx.compose.ui.window.WindowPlacement
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 全屏退出时恢复哪一档。
 *
 * 真实场景：用户从「最大化」按 F11 进全屏，退出后必须回到最大化而不是浮动。
 * 这条靠一个持久化的字符串传递，所以边界都在这里固定：
 * 正常值、空值、垃圾值、以及「上次存成了 Fullscreen」这种自指状态。
 */
class FullscreenPlacementTest {

    @Test
    fun restoresMaximized() {
        assertEquals(WindowPlacement.Maximized, parsePlacement("Maximized"))
    }

    @Test
    fun restoresFloating() {
        assertEquals(WindowPlacement.Floating, parsePlacement("Floating"))
    }

    @Test
    fun missingValueFallsBackToFloating() {
        assertEquals(WindowPlacement.Floating, parsePlacement(null))
        assertEquals(WindowPlacement.Floating, parsePlacement(""))
    }

    @Test
    fun garbageFallsBackToFloating() {
        assertEquals(WindowPlacement.Floating, parsePlacement("not-a-placement"))
    }

    @Test
    fun storedFullscreenFallsBackToFloating() {
        // 正常情况下不该存成 Fullscreen（rememberPlacement 会跳过），
        // 但万一历史数据是它，退回 Floating 而不是卡在全屏里出不来。
        assertEquals(WindowPlacement.Floating, parsePlacement("Fullscreen"))
    }
}
