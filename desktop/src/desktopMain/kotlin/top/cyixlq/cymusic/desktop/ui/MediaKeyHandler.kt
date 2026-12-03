package top.cyixlq.cymusic.desktop.ui

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinUser
import top.cyixlq.cymusic.utils.CLog

/**
 * 全局媒体键：播放/暂停、上一首、下一首。
 *
 * 只有 Windows 有实现（用 JNA 注册 `WM_HOTKEY`）。macOS 与 Linux 需要各自的
 * 系统 API 与额外权限，本次不做——**不支持时静默返回 false**，调用方据此决定
 * 是否提示，而不是抛异常让应用起不来。
 *
 * 为什么用 `RegisterHotKey` 而不是 `RegisterRawInputDevices`：媒体键在 Windows 上
 * 是标准热键（VK_MEDIA_PLAY_PAUSE 等），注册热键即可拿到，逻辑简单且不需要
 * 处理原始输入报文。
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
        runCatching { WindowsMediaKeys.uninstall() }
        registered = false
    }

    private const val TAG = "MediaKeyHandler"
}

/**
 * Windows 的媒体键实现。
 *
 * `RegisterHotKey` 需要一个消息循环所在的线程来接收 `WM_HOTKEY`。这里用一个
 * 独立守护线程跑 `GetMessage`，收到消息后回调——不占用 UI 线程，也不干扰
 * Compose 自己的事件循环。
 */
private object WindowsMediaKeys {

    private const val VK_MEDIA_NEXT_TRACK = 0xB0
    private const val VK_MEDIA_PREV_TRACK = 0xB1
    private const val VK_MEDIA_PLAY_PAUSE = 0xB3
    private const val WM_HOTKEY = 0x0312
    private const val MOD_NOREPEAT = 0x4000

    private var thread: Thread? = null
    private var callbacks: Map<Int, () -> Unit> = emptyMap()

    fun install(onTogglePlay: () -> Unit, onPrev: () -> Unit, onNext: () -> Unit) {
        callbacks = mapOf(
            ID_PLAY_PAUSE to onTogglePlay,
            ID_PREV to onPrev,
            ID_NEXT to onNext,
        )
        thread = Thread(::messageLoop, "media-keys").apply {
            isDaemon = true
            start()
        }
    }

    fun uninstall() {
        // 往消息循环投一个退出信号；线程自己 UnregisterHotKey 后结束。
        User32.INSTANCE.PostThreadMessageW(
            threadId,
            WM_QUIT,
            NativeLong(0),
            Pointer.NULL,
        )
        thread?.join(1_000)
        thread = null
    }

    @Volatile
    private var threadId: Int = 0

    private fun messageLoop() {
        threadId = Kernel32.INSTANCE.GetCurrentThreadId()
        val registered = listOf(
            ID_PLAY_PAUSE to VK_MEDIA_PLAY_PAUSE,
            ID_PREV to VK_MEDIA_PREV_TRACK,
            ID_NEXT to VK_MEDIA_NEXT_TRACK,
        ).mapNotNull { (id, vk) ->
            if (User32.INSTANCE.RegisterHotKey(HWND(Pointer.NULL), id, MOD_NOREPEAT, vk)) id else null
        }
        CLog.i(TAG, "已注册媒体键 ${registered.size}/3")

        val msg = WinUser.MSG()
        while (User32.INSTANCE.GetMessage(msg, null, 0, 0) > 0) {
            if (msg.message == WM_HOTKEY) {
                val id = msg.wParam.toInt()
                callbacks[id]?.invoke()
            }
        }
        registered.forEach { User32.INSTANCE.UnregisterHotKey(HWND(Pointer.NULL), it) }
    }

    private const val TAG = "WindowsMediaKeys"
    private const val ID_PLAY_PAUSE = 1
    private const val ID_PREV = 2
    private const val ID_NEXT = 3
    private const val WM_QUIT = 0x0012

    private interface User32 : Library {
        fun RegisterHotKey(hWnd: HWND?, id: Int, fsModifiers: Int, vk: Int): Boolean
        fun UnregisterHotKey(hWnd: HWND?, id: Int): Boolean
        fun GetMessage(lpMsg: WinUser.MSG, hWnd: HWND?, wMsgFilterMin: Int, wMsgFilterMax: Int): Int
        fun PostThreadMessageW(idThread: Int, msg: Int, wParam: NativeLong, lParam: Pointer): Boolean

        companion object {
            val INSTANCE: User32 = Native.load("user32", User32::class.java)
        }
    }

    private interface Kernel32 : Library {
        fun GetCurrentThreadId(): Int

        companion object {
            val INSTANCE: Kernel32 = Native.load("kernel32", Kernel32::class.java)
        }
    }
}
