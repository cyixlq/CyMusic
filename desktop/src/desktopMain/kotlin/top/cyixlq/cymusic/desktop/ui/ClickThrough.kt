package top.cyixlq.cymusic.desktop.ui

import com.sun.jna.Platform
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import top.cyixlq.cymusic.utils.CLog

/**
 * 让窗口**不拦截鼠标事件**（点击穿透）。
 *
 * 桌面歌词是一个覆盖在其它窗口之上的置顶窗口。Compose 的 `Window(focusable = false)`
 * 只保证「点它不会抢焦点」，**不保证点击会漏到下层窗口**——窗口本身仍然参与命中测试，
 * 于是歌词所覆盖的那一块区域点不动下面界面的按钮，用户不得绕开它。
 *
 * 真正的穿透在 Win32 里是扩展样式 `WS_EX_TRANSPARENT`：它把窗口从鼠标命中测试里摘出去，
 * 之后 `HTTRANSPARENT` 让系统把消息转给下面的窗口。另有三种实现方式的取舍：
 *
 * - `WS_EX_LAYERED + alpha=0`：会把内容也弄没，不适用（我们要显示歌词）；
 * - 重写 `WM_NCHITTEST` 返回 `HTTRANSPARENT`：效果等价，但要在窗口过程里挂回调，
 *   跨 JVM/AWT 边界更脆弱；
 * - **`WS_EX_TRANSPARENT`（本实现）**：一次 `SetWindowLongPtr`，无回调，无竞态。
 *
 * 只实现了 Windows：macOS 与 Linux 需要各自的机制（`ignoresMouseEvents` /
 * `XShape`+`Xfixes`），本仓库目前只在 Windows 上发布桌面端。非 Windows 上静默返回，
 * 调用方不需要分支——最坏结果是「和不加这个功能之前一样」，不会崩。
 *
 * **必须在窗口 peer 创建之后调用**：HWND 是 AWT 窗口创建时才有的，组合期调用时为 null。
 * 调用点放在 `LaunchedEffect(Unit)` 里并先 `isDisplayable` 轮询，见 `DesktopLyricWindow`。
 */
internal object ClickThrough {

    /** `WS_EX_TRANSPARENT`：该窗口不接收鼠标消息，落到下层窗口。 */
    private const val WS_EX_TRANSPARENT = 0x00000020
    private const val GWL_EXSTYLE = -20

    /**
     * 给 [hwnd] 加上点击穿透。
     *
     * @return true 表示已设置（或本来就已设置）。false 表示平台不支持 / 句柄无效，
     *   调用方不必提示——这只是「这一台机器上做不到穿透」，不是错误。
     */
    fun enable(hwnd: Long): Boolean {
        if (!Platform.isWindows()) return false
        if (hwnd == 0L) return false
        return runCatching {
            val handle = HWND(com.sun.jna.Pointer(hwnd))
            val current = getWindowLong(handle) ?: return@runCatching false
            // 幂等：已经带这个位就不必再调一次 SetWindowLong。
            if (current and WS_EX_TRANSPARENT.toLong() != 0L) return@runCatching true
            setWindowLong(handle, current or WS_EX_TRANSPARENT.toLong())
        }.onFailure {
            CLog.w(TAG, "设置点击穿透失败", it)
        }.getOrDefault(false)
    }

    /**
     * 等窗口真正拿到原生句柄后再设置穿透，最多等 [timeoutMs]。
     *
     * AWT 的 `windowHandle` 在窗口 **displayable 之前是 0**，而 Compose 的首次组合
     * 早于「窗口显示」。因此不能只在 `LaunchedEffect(Unit)` 里调一次——必须轮询。
     *
     * **挂起**（`delay`）而不是阻塞等：这段跑在 UI 线程上，`Thread.sleep` 会把整个
     * 界面冻住，最坏是「窗口出来了但内容不画」。
     */
    suspend fun enableWhenReady(hwndProvider: () -> Long, timeoutMs: Long = READY_TIMEOUT_MS): Boolean {
        if (!Platform.isWindows()) return false
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (System.nanoTime() < deadline) {
            val handle = runCatching { hwndProvider() }.getOrDefault(0L)
            if (handle != 0L && enable(handle)) return true
            kotlinx.coroutines.delay(POLL_INTERVAL_MS)
        }
        CLog.w(TAG, "等待窗口句柄超时，本次未启用点击穿透")
        return false
    }

    /** 轮询句柄的间隔；窗口通常几毫秒内就 displayable。 */
    private const val POLL_INTERVAL_MS = 16L

    /** 等句柄的上限。超过就放弃——宁可歌词挡住点击，也不要卡住组合。 */
    private const val READY_TIMEOUT_MS = 3_000L

    /**
     * 读窗口扩展样式。
     *
     * 分 32/64 位取：`GetWindowLong` 在 64 位下会截断，必须用 `GetWindowLongPtr`。
     * jna-platform 的 `User32` 没有把这一对包成统一接口，只能按位宽分支。
     */
    private fun getWindowLong(hwnd: HWND): Long? =
        if (com.sun.jna.Native.POINTER_SIZE == 8) {
            User32.INSTANCE.GetWindowLongPtr(hwnd, GWL_EXSTYLE)?.toLong()
        } else {
            User32.INSTANCE.GetWindowLong(hwnd, GWL_EXSTYLE).toLong()
        }

    /**
     * 写回扩展样式。
     *
     * 返回值是「设置之前的值」，失败时是 0——但 0 也可能是合法旧值，所以不能靠返回值
     * 判成败。这里改用 `GetLastError`：`SetWindowLong(Ptr)` 成功时**不**清零错误码，
     * 因此调用前必须先清一次，否则会读到上一次无关调用的残留。
     */
    private fun setWindowLong(hwnd: HWND, exStyle: Long): Boolean = runCatching {
        com.sun.jna.platform.win32.Kernel32.INSTANCE.SetLastError(0)
        if (com.sun.jna.Native.POINTER_SIZE == 8) {
            // 注意签名不对称：`GetWindowLongPtr` 返回 `LONG_PTR`，但 `SetWindowLongPtr`
            // 收的是裸 `Pointer`（jna-platform 的历史遗留）。传 `LONG_PTR` 编译不过。
            User32.INSTANCE.SetWindowLongPtr(hwnd, GWL_EXSTYLE, com.sun.jna.Pointer(exStyle))
        } else {
            User32.INSTANCE.SetWindowLong(hwnd, GWL_EXSTYLE, exStyle.toInt())
        }
        com.sun.jna.platform.win32.Kernel32.INSTANCE.GetLastError() == 0
    }.onFailure { CLog.w(TAG, "写入扩展样式失败", it) }.getOrDefault(false)

    private const val TAG = "ClickThrough"
}
