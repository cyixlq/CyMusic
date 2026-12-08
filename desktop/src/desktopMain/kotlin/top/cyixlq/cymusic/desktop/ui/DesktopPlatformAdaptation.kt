package top.cyixlq.cymusic.desktop.ui

import java.awt.Desktop
import java.awt.desktop.AppReopenedListener
import java.awt.desktop.QuitResponse
import top.cyixlq.cymusic.utils.CLog

/**
 * 桌面端的平台行为适配（macOS / Linux）。
 *
 * ## 为什么需要这个
 *
 * 「关窗口只隐藏、托盘退出才退进程」这套逻辑在 Windows 上是对的，
 * 直接搬到另外两个平台会有**用户找不回界面**甚至**丢数据**的风险：
 *
 * | 场景 | Windows | macOS 默认 | Linux（无托盘环境） |
 * |---|---|---|---|
 * | 点 × | 隐藏 → 托盘可召回 | 隐藏 → **点 Dock 不会召回** | 隐藏 → **彻底找不回** |
 * | 退出 | 托盘菜单 | **Cmd+Q 直接杀进程，跳过收尾** | — |
 *
 * 三条适配各自解决一个具体问题：
 *
 * 1. **Dock 唤起**（macOS）：点 Dock 图标时 `AppReopenedListener` 触发，
 *    把隐藏的主窗口重新显示。没有它，用户关窗后只能去活动监视器杀进程。
 * 2. **Cmd+Q 拦截**（macOS）：系统菜单的「退出」与 Cmd+Q 走 `QuitHandler`，
 *    默认直接结束进程，**不会**经过我们的 `onCloseRequest`——播放快照来不及落盘。
 *    这里接管后先跑收尾动作再 `performQuit()`。
 * 3. **关闭策略降级**（Linux）：见 [shouldHideOnClose]。
 *
 * ## 为什么都做成「能注册就注册」
 *
 * `Desktop.isDesktopSupported()` 与各 `Desktop.Action` 在无头环境、精简 JDK、
 * 部分 Linux 桌面下都可能返回 false。任何一处失败都只记日志、不抛——
 * 最坏结果是「回到未适配前的行为」，绝不能因为适配本身让应用起不来。
 */
internal object DesktopPlatformAdaptation {

    private const val TAG = "PlatformAdaptation"

    /**
     * 是否已注册过。
     *
     * `application {}` 可能因重组再次执行注册代码，而 `addAppEventListener` 是**累加**的：
     * 重复注册会让一次 Dock 点击触发多次窗口恢复。用一个静态标记兜住。
     */
    private var registered = false

    /**
     * 注册平台事件监听。重复调用安全。
     *
     * @param onReopen 用户要求「把主界面带回来」时调用（macOS 点 Dock 图标）。
     *   实现方应负责「置为可见 + 置前 + 聚焦」，与托盘「显示主界面」同一条路径。
     * @param onQuitRequested 系统要求退出时调用（macOS Cmd+Q / 菜单退出）。
     *   实现方应跑完收尾（落盘、释放引擎）再返回；本对象随后调用 `performQuit()`。
     */
    fun install(
        onReopen: () -> Unit,
        onQuitRequested: () -> Unit,
    ) {
        if (registered) return
        if (!Desktop.isDesktopSupported()) {
            CLog.i(TAG, "Desktop API 不可用，跳过平台适配")
            return
        }
        val desktop = runCatching { Desktop.getDesktop() }.getOrNull() ?: run {
            CLog.i(TAG, "Desktop 实例不可用，跳过平台适配")
            return
        }
        registered = true

        installReopen(desktop, onReopen)
        installQuitHandler(desktop, onQuitRequested)
    }

    /** macOS：点 Dock 图标重新唤起主窗口。其它平台不支持该 Action，自动跳过。 */
    private fun installReopen(desktop: Desktop, onReopen: () -> Unit) {
        val supported = runCatching {
            desktop.isSupported(Desktop.Action.APP_EVENT_REOPENED)
        }.getOrDefault(false)
        if (!supported) {
            CLog.i(TAG, "APP_EVENT_REOPENED 不受支持（非 macOS 或 JDK 不支持），跳过 Dock 唤起适配")
            return
        }
        runCatching {
            desktop.addAppEventListener(AppReopenedListener {
                CLog.i(TAG, "收到 APP_EVENT_REOPENED：重新显示主窗口")
                runCatching(onReopen)
                    .onFailure { CLog.w(TAG, "APP_EVENT_REOPENED 处理失败", it) }
            })
        }.onSuccess {
            CLog.i(TAG, "已注册 Dock 唤起监听")
        }.onFailure {
            CLog.w(TAG, "注册 Dock 唤起监听失败", it)
        }
    }

    /**
     * macOS：接管 Cmd+Q / 系统菜单「退出」。
     *
     * 必须在 `performQuit()` 之前跑完收尾：默认行为是直接结束进程，
     * 我们的 `onCloseRequest` 根本不会被调用，播放进度会丢。
     */
    private fun installQuitHandler(desktop: Desktop, onQuitRequested: () -> Unit) {
        val supported = runCatching {
            desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER)
        }.getOrDefault(false)
        if (!supported) {
            CLog.i(TAG, "APP_QUIT_HANDLER 不受支持，跳过退出拦截适配")
            return
        }
        runCatching {
            desktop.setQuitHandler { _, response: QuitResponse ->
                CLog.i(TAG, "收到系统退出请求：先收尾再退出")
                runCatching(onQuitRequested)
                    .onFailure { CLog.w(TAG, "退出收尾失败", it) }
                // 即使收尾失败也要放行：卡住不让退出比丢一次进度更糟，
                // 用户会以为程序挂死而强杀。
                runCatching { response.performQuit() }
                    .onFailure { CLog.w(TAG, "performQuit 失败", it) }
            }
        }.onSuccess {
            CLog.i(TAG, "已注册系统退出拦截")
        }.onFailure {
            CLog.w(TAG, "注册系统退出拦截失败", it)
        }
    }

    /**
     * 点关闭按钮时是否应该「隐藏窗口」而不是「直接退出」。
     *
     * ## 规则
     *
     * - **Windows / macOS**：总是隐藏。两者都有可靠的任务栏 / Dock 图标，
     *   用户随时能找回来；且 macOS 上「关窗不退进程」本身就是系统习惯。
     * - **Linux**：**只有托盘真的可用时才隐藏**。
     *
     * ## 为什么 Linux 要区别对待
     *
     * GNOME（Ubuntu/Fedora 默认桌面）已经移除传统系统托盘，除非用户手动装
     * AppIndicator 扩展；纯 Wayland 会话下 Java 的 `SystemTray` 也可能不可用。
     * 此时若仍按 Windows 的逻辑隐藏窗口，用户窗口没了、托盘也没有，
     * **除了去终端 kill 进程之外没有任何办法**——这比「点 × 就退出」糟糕得多。
     *
     * 所以这里宁可「在没有托盘的桌面上退回传统行为」，
     * 也不要制造一个用户无法自我恢复的状态。
     */
    fun shouldHideOnClose(trayAvailable: Boolean): Boolean =
        decideHideOnClose(osName = System.getProperty("os.name").orEmpty(), trayAvailable)

    /**
     * [shouldHideOnClose] 的纯函数内核。
     *
     * `osName` 做成参数，是为了让**所有分支在任何平台上都能被测到**——
     * 直接读 `os.name` 的话，Windows 上永远只走 Windows 分支，
     * Linux 那条最关键的降级逻辑等于没测（实测负对照确实抓不到）。
     */
    internal fun decideHideOnClose(osName: String, trayAvailable: Boolean): Boolean {
        val os = osName.lowercase()
        val hasSystemEntry = os.contains("win") || os.contains("mac") || os.contains("darwin")
        // Windows / macOS：系统级入口（任务栏 / Dock）保证能召回，一律隐藏。
        // 其它（Linux / 类 Unix）：只有托盘能兜底时才隐藏，否则直接退出。
        return if (hasSystemEntry) true else trayAvailable
    }
}
