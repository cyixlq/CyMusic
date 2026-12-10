package top.cyixlq.cymusic.desktop.ui

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinUser
import top.cyixlq.cymusic.utils.CLog

/**
 * 全局媒体键：播放/暂停、上一首、下一首。
 *
 * 只有 Windows 有实现（用 JNA 注册 `WM_HOTKEY`）。macOS 与 Linux 需要各自的
 * 系统 API 与额外权限，本次不做——**不支持时静默返回 false**，调用方据此决定
 * 是否提示，而不是抛异常让应用起不来。
 *
 * 直接用 `jna-platform` 里现成的 [User32]（VLCJ 已经传递引入），不自己声明
 * 原生方法——自写声明容易在结构体布局或调用约定上出错，运行时表现为
 * `UnsatisfiedLinkError`，而不是编译错误。
 */
object MediaKeyHandler {

    private var registered = false

    /** 注册全局媒体键。已注册或平台不支持时返回 false。 */
    fun register(
        onTogglePlay: () -> Unit,
        onPrev: () -> Unit,
        onNext: () -> Unit,
    ): Boolean {
        if (registered) return false
        if (!Platform.isWindows()) {
            CLog.i(TAG, "媒体键仅支持 Windows，当前平台跳过")
            return false
        }
        return runCatching {
            WindowsMediaKeys.install(onTogglePlay, onPrev, onNext)
            registered = true
            true
        }.onFailure {
            CLog.w(TAG, "注册媒体键失败：${it.message}")
        }.getOrDefault(false)
    }

    fun unregister() {
        if (!registered) return
        // 注销失败没有补救手段；媒体键可能本来就没注册上（例如被别的程序占用）。
        try {
            WindowsMediaKeys.uninstall()
        } catch (error: Throwable) {
            CLog.w(TAG, "注销媒体键失败：${error.message}")
        }
        registered = false
    }

    private const val TAG = "MediaKeyHandler"
}

/**
 * Windows 的媒体键实现。
 *
 * `RegisterHotKey` 要求注册与 `GetMessage` 在同一个线程上，所以整个生命周期
 * 都放在一个独立守护线程里：注册、消息循环、注销都在这条线程上完成。
 */
private object WindowsMediaKeys {

    private const val VK_MEDIA_NEXT_TRACK = 0xB0
    private const val VK_MEDIA_PREV_TRACK = 0xB1
    private const val VK_MEDIA_PLAY_PAUSE = 0xB3
    private const val WM_HOTKEY = 0x0312
    private const val WM_QUIT = 0x0012
    private const val MOD_NOREPEAT = 0x4000

    private const val ID_PLAY_PAUSE = 1
    private const val ID_PREV = 2
    private const val ID_NEXT = 3

    private var thread: Thread? = null

    /** 线程 id 在消息循环里写入，注销时用；`@Volatile` 保证跨线程可见。 */
    @Volatile
    private var threadId: Int = 0

    private var callbacks: Map<Int, () -> Unit> = emptyMap()

    fun install(onTogglePlay: () -> Unit, onPrev: () -> Unit, onNext: () -> Unit) {
        callbacks = mapOf(
            ID_PLAY_PAUSE to onTogglePlay,
            ID_PREV to onPrev,
            ID_NEXT to onNext,
        )
        // **必须保留专用线程，不能换成协程。**
        //
        // Win32 的 `RegisterHotKey` 把热键绑定到「调用它的那个线程的消息队列」：
        // - `messageLoop` 里 `GetCurrentThreadId()` 拿到的 id 就是热键所属线程；
        // - `uninstall()` 用 `PostThreadMessage(id, WM_QUIT)` 往**同一个**线程投退出信号。
        //
        // 协程调度器不保证线程固定（`limitedParallelism(1)` 只限并发数），
        // 换过去会出现「注册在 A 线程、退出发往 B 线程」，表现为热键永久残留、
        // 下次注册失败。这与 QuickJS 的线程绑定是同一类约束。
        thread = Thread(::messageLoop, "media-keys").apply {
            isDaemon = true
            start()
        }
    }

    fun uninstall() {
        val id = threadId
        if (id != 0) {
            // 往消息循环投退出信号，让它自己 UnregisterHotKey 后结束。
            User32.INSTANCE.PostThreadMessage(id, WM_QUIT, null, null)
        }
        thread?.join(1_500)
        thread = null
        threadId = 0
    }

    private fun messageLoop() {
        threadId = Kernel32.INSTANCE.GetCurrentThreadId()
        val user32 = User32.INSTANCE
        val registered = listOf(
            ID_PLAY_PAUSE to VK_MEDIA_PLAY_PAUSE,
            ID_PREV to VK_MEDIA_PREV_TRACK,
            ID_NEXT to VK_MEDIA_NEXT_TRACK,
        ).mapNotNull { (id, vk) ->
            if (user32.RegisterHotKey(null, id, MOD_NOREPEAT, vk)) id else null
        }
        CLog.i(TAG, "已注册媒体键 ${registered.size}/3")
        if (registered.isEmpty()) return

        val msg = WinUser.MSG()
        // GetMessage 在收到 WM_QUIT 时返回 0，比 0 小表示出错。
        while (user32.GetMessage(msg, null, 0, 0) > 0) {
            if (msg.message == WM_HOTKEY) {
                callbacks[msg.wParam.toInt()]?.invoke()
            }
        }
        registered.forEach { user32.UnregisterHotKey(null, it) }
    }

    private const val TAG = "WindowsMediaKeys"
}
