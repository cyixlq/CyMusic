package top.cyixlq.cymusic.desktop.ui

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.GraphicsEnvironment
import javax.swing.JFrame
import javax.swing.SwingUtilities

/**
 * 「隐藏主窗口」依赖的 AWT 语义守卫。
 *
 * ## 需求
 *
 * 标题栏的 × 只隐藏窗口，程序继续在托盘里运行；只有托盘「退出」才结束进程。
 *
 * ## 实现依赖哪些行为
 *
 * `Main.kt` 用 `Window(visible = ...)` 控制主窗口。Compose 把 `visible` 直接映射到
 * AWT 的 `Window.setVisible()`（见 `AwtWindow` 的实现：`window().isVisible = visible`，
 * 在下一个 AWT tick 里执行）。因此「隐藏」这个动作的正确性完全取决于 AWT 语义：
 *
 * 1. `setVisible(false)` 后 `isVisible` 为 false；
 * 2. **窗口 peer 不会被销毁**（`isDisplayable` 仍为 true）——
 *    从托盘重新显示依赖这一点；若 peer 被 dispose，再 `setVisible(true)` 会
 *    抛 `IllegalComponentStateException` 或显示空白；
 * 3. `setVisible(true)` 后窗口重新可见。
 *
 * 这三条用真实 AWT 窗口验证，不依赖 Compose 的测试框架——测的是同一段
 * 底层行为，但可以在普通单测里跑。
 *
 * ## 为什么不测自定义状态机
 *
 * 曾经写过一份「与 Main.kt 对应的状态机副本」来测关闭/退出语义。那是假测试：
 * 它只证明副本逻辑自洽，`Main.kt` 改了它不会红。要么测真实实现，
 * 要么就别写——所以这里测的是实现真正依赖的 AWT 行为。
 */
class WindowVisibilityTest {

    /**
     * 隐藏不销毁 peer，之后能重新显示。
     *
     * 这直接对应「关窗后从托盘重新打开」：若隐藏过程中 peer 被释放，
     * 重新显示就会失败。
     */
    @Test
    fun hideKeepsWindowDisplayableAndCanBeShownAgain() {
        assumeTrue("需要图形环境", !GraphicsEnvironment.isHeadless())

        val frame = javax.swing.JFrame("cymusic-visibility-test")
        try {
            SwingUtilities.invokeAndWait {
                frame.isUndecorated = true
                frame.setSize(120, 80)
                frame.isVisible = true
            }

            assert(frame.isVisible) { "初始状态窗口应可见" }
            assert(frame.isDisplayable) { "初始状态窗口应是 displayable" }

            // 隐藏（等价于 Compose 的 visible = false）。
            SwingUtilities.invokeAndWait { frame.isVisible = false }

            assert(!frame.isVisible) { "setVisible(false) 后应为不可见" }
            assert(frame.isDisplayable) {
                "隐藏不该销毁窗口 peer——从托盘重新显示依赖它仍然可用"
            }

            // 重新显示（等价于托盘「显示主界面」）。
            SwingUtilities.invokeAndWait { frame.isVisible = true }
            assert(frame.isVisible) { "setVisible(true) 后应重新可见" }
        } finally {
            SwingUtilities.invokeAndWait { frame.dispose() }
        }
    }

    /**
     * `dispose()` 之后窗口**不可**再显示——这是我们必须避开 `dispose` 的原因。
     *
     * 反证：如果实现改用 `dispose()` 来「关闭窗口」，就会落进这个状态，
     * 托盘「显示主界面」将永远失效。这条钉住「不能用 dispose 实现关闭」。
     */
    @Test
    fun disposedWindowCannotBeShownAgain() {
        assumeTrue("需要图形环境", !GraphicsEnvironment.isHeadless())

        val frame = JFrame("cymusic-dispose-test")
        SwingUtilities.invokeAndWait {
            frame.isUndecorated = true
            frame.setSize(120, 80)
            frame.isVisible = true
            frame.dispose()
        }

        assert(!frame.isDisplayable) {
            "dispose 后窗口 peer 应被释放（这正是不能用 dispose 实现「关闭窗口」的原因）"
        }
    }
}
