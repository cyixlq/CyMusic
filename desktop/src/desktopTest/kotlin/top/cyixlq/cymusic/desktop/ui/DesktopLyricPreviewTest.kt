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
 * 与 Android 的 `DesktopLyricCoordinator` 对齐：进设置页**不**点亮背景、
 * 离开恢复透明、拖滑块亮 500ms 后自动熄灭。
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

    /** 进设置页不点亮背景：Android 的 `enterPreview` 只同步样式。 */
    @Test
    fun enterDoesNotTurnBackgroundOn() {
        DesktopLyricPreview.enter()
        assertFalse("进设置页不应常驻深色底", DesktopLyricPreview.background.value)
    }

    @Test
    fun exitTurnsBackgroundOff() {
        DesktopLyricPreview.flash()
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

    /** 再拖一次会重置计时：第一次的计时器不能把第二次的亮底提前熄灭。 */
    @Test
    fun secondFlashExtendsTheWindow() = runBlocking {
        DesktopLyricPreview.flash()
        delay(400)
        DesktopLyricPreview.flash()
        // 第一闪本该在 500ms 熄灭；第二次刷新后到 800ms 时仍应亮着。
        delay(400)
        assertTrue("后一次的 flash 覆盖旧计时，背景仍亮", DesktopLyricPreview.background.value)
        delay(300)
        assertFalse("最终仍会熄灭", DesktopLyricPreview.background.value)
    }
}
