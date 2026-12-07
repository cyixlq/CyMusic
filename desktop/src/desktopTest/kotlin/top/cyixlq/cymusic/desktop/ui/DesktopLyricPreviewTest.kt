package top.cyixlq.cymusic.desktop.ui

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预览背景状态源的语义。
 *
 * 与 Android 的 `DesktopLyricCoordinator` 对齐：进设置页常亮、离开恢复透明、
 * 拖滑块亮 500ms 后自动熄灭。
 *
 * 这是**单例对象**（与 `DesktopLyricSettings` 同样按进程内唯一状态设计），
 * 所以每个用例结束都要 `exit()` 复位，避免影响其它用例。
 * 时间相关的断言留了足够余量：只在「500ms 之后一定已熄灭」这一侧断言，
 * 不在临界点附近断言，避免机器负载导致抖动。
 */
class DesktopLyricPreviewTest {

    @After
    fun restore() {
        DesktopLyricPreview.exit()
    }

    @Test
    fun enterTurnsBackgroundOn() {
        DesktopLyricPreview.enter()
        assertTrue(DesktopLyricPreview.background.value)
    }

    @Test
    fun exitTurnsBackgroundOff() {
        DesktopLyricPreview.enter()
        DesktopLyricPreview.exit()
        assertFalse(DesktopLyricPreview.background.value)
    }

    @Test
    fun flashTurnsOnImmediately() {
        DesktopLyricPreview.flash()
        assertTrue("拖动滑块当下就该亮起", DesktopLyricPreview.background.value)
    }

    @Test
    fun flashTurnsOffAfterDelay() = runBlocking {
        DesktopLyricPreview.flash()
        // 500ms 后熄灭；多等 300ms 避免临界点抖动。
        delay(800)
        assertFalse("500ms 后应自动熄灭", DesktopLyricPreview.background.value)
    }

    @Test
    fun flashDoesNotOverrideAnExplicitEnter() = runBlocking {
        DesktopLyricPreview.flash()
        // 期间进入设置页（或再拖一次）：预览应常亮，不被上一次计时熄灭。
        DesktopLyricPreview.enter()
        delay(800)
        assertTrue("enter 之后旧计时不应熄灭背景", DesktopLyricPreview.background.value)
    }
}
