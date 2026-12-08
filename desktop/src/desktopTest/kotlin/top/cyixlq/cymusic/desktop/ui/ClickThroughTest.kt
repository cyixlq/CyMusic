package top.cyixlq.cymusic.desktop.ui

import com.sun.jna.Platform
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

/**
 * 桌面歌词窗口的点击穿透。
 *
 * 「点下去真的漏到下层窗口」只能人工验（需要两个窗口 + 真实鼠标），这里钉住的是
 * 能在进程内可靠验证的部分：
 *
 * 1. 非 Windows / 0 句柄：安全返回 false，不抛（不能让歌词窗口因穿透失败而起不来）；
 * 2. **`enableWhenReady` 会等句柄就绪**——最容易写错的一处：AWT 的 `windowHandle`
 *    在窗口 displayable 之前是 0，组合期只调一次会静默失败，表现为「加了穿透但没生效」；
 * 3. 拿到真实 HWND 时设置成功，且**幂等**。
 *
 * 用真实 AWT 窗口拿 HWND，而不是伪造一个数字：假句柄会让 `SetWindowLongPtr` 失败
 * 并置错误码，那样测出来的是「调用失败」而不是「逻辑正确」。
 */
class ClickThroughTest {

    /** 非 Windows：一律 false 且不抛。 */
    @Test
    fun returnsFalseOnNonWindows() {
        assumeTrue("仅在非 Windows 上验证", !Platform.isWindows())
        assert(!ClickThrough.enable(0x1234L)) { "非 Windows 不该声称设置成功" }
    }

    /** 句柄为 0（窗口还没 displayable）：不崩、返回 false。 */
    @Test
    fun zeroHandleIsSafe() {
        assert(!ClickThrough.enable(0L)) { "0 句柄不该声称设置成功" }
    }

    /**
     * 句柄**晚到**时仍然成功。
     *
     * 前 3 次返回 0 模拟「窗口尚未 displayable」，之后才给真实 HWND。若实现只调一次、
     * 或把首次的 0 当终态，这条会红——而那正是实际会发生的时序。
     */
    @Test
    fun waitsForLateHandle() {
        assumeTrue("需要 Windows 的窗口句柄", Platform.isWindows())
        withTempAwtWindow { realHwnd ->
            val calls = AtomicLong(0)
            val ok = runBlocking {
                ClickThrough.enableWhenReady(
                    hwndProvider = { if (calls.incrementAndGet() < 4) 0L else realHwnd },
                    timeoutMs = 2_000L,
                )
            }
            assert(ok) { "句柄晚到时应继续轮询并最终成功" }
            assert(calls.get() >= 4) { "应至少轮询 4 次，实际 ${calls.get()}" }
        }
    }

    /** 句柄永远不来：超时返回 false，而不是挂死。 */
    @Test
    fun timesOutWhenHandleNeverArrives() {
        assumeTrue("轮询走的是 Windows 分支", Platform.isWindows())
        val startedAt = System.nanoTime()
        val ok = runBlocking { ClickThrough.enableWhenReady({ 0L }, timeoutMs = 300L) }
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
        assert(!ok) { "句柄一直不来时应返回 false" }
        assert(elapsedMs < 2_000) { "应在超时附近返回，实际 ${elapsedMs}ms" }
    }

    /**
     * 真实窗口上设置成功，且**幂等**。
     *
     * 幂等不是形式主义：`enableWhenReady` 可能被重复调用（窗口重建、重组合），
     * 若第二次因为「已经带这个位」而判失败，调用方会以为没设上而反复重试。
     */
    @Test
    fun enableIsIdempotentOnRealWindow() {
        assumeTrue("需要 Windows 的窗口句柄", Platform.isWindows())
        withTempAwtWindow { hwnd ->
            assert(!hasTransparentBit(hwnd)) { "前置条件不成立：测试窗口本来就带 WS_EX_TRANSPARENT" }
            assert(ClickThrough.enable(hwnd)) { "首次设置应成功" }
            // 关键断言：不是「函数返回 true」，而是**样式位真的写进了窗口**。
            assert(hasTransparentBit(hwnd)) { "设置后 WS_EX_TRANSPARENT 应在扩展样式里" }
            assert(ClickThrough.enable(hwnd)) { "重复设置也应返回 true（幂等）" }
            assert(hasTransparentBit(hwnd)) { "重复设置后样式位应仍在" }
        }
    }

    // ---- 辅助 ----

    /**
     * 建一个临时 AWT 窗口，取到 HWND 后交给 [block]。
     *
     * 句柄直接从 **JNA 用 `FindWindow`** 找这个窗口的标题，不走 JDK 内部反射：
     * `WComponentPeer.getHWND()` 在模块化下需要 `--add-opens`，测试里拿不到
     * （实测三条用例全部 SKIP，等于没测）。
     *
     * `FindWindow` 按窗口标题查找是 Win32 的公开 API，JNA 已经声明好了，
     * 不需要任何运行时权限。标题带随机后缀，避免与别的窗口（甚至是另一个
     * 并行跑的测试进程）撞名。
     */
    private fun withTempAwtWindow(block: (Long) -> Unit) {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            assumeTrue("headless 环境没有窗口句柄", false)
            return
        }
        val title = "cymusic-clickthrough-test-" + System.nanoTime()
        val frame = java.awt.Frame(title)
        try {
            frame.isUndecorated = true
            frame.setSize(1, 1)
            frame.isVisible = true

            val hwnd = awaitHwndByTitle(title)
            if (hwnd == 0L) {
                assumeTrue("FindWindow 找不到测试窗口，跳过", false)
                return
            }
            block(hwnd)
        } finally {
            frame.dispose()
        }
    }

    private fun awaitHwndByTitle(title: String): Long {
        val deadline = System.nanoTime() + 3_000L * 1_000_000
        while (System.nanoTime() < deadline) {
            val hwnd = runCatching {
                com.sun.jna.platform.win32.User32.INSTANCE.FindWindow(null, title)
            }.getOrNull()
            if (hwnd != null && hwnd.pointer != com.sun.jna.Pointer.NULL) {
                return com.sun.jna.Pointer.nativeValue(hwnd.pointer)
            }
            Thread.sleep(16)
        }
        return 0L
    }

    /** 读回窗口的扩展样式位，用来确认 `WS_EX_TRANSPARENT` **真的**写进去了。 */
    private fun exStyleOf(hwnd: Long): Long? = runCatching {
        val handle = com.sun.jna.platform.win32.WinDef.HWND(com.sun.jna.Pointer(hwnd))
        if (com.sun.jna.Native.POINTER_SIZE == 8) {
            com.sun.jna.platform.win32.User32.INSTANCE
                .GetWindowLongPtr(handle, -20)?.toLong()
        } else {
            com.sun.jna.platform.win32.User32.INSTANCE
                .GetWindowLong(handle, -20).toLong()
        }
    }.getOrNull()

    private fun hasTransparentBit(hwnd: Long): Boolean =
        exStyleOf(hwnd)?.let { it and 0x00000020L != 0L } ?: false
}
