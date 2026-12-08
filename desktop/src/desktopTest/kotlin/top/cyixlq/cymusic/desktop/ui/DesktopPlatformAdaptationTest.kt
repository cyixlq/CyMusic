package top.cyixlq.cymusic.desktop.ui

import org.junit.Test

/**
 * 关闭按钮的平台策略。
 *
 * ## 为什么这条值得测
 *
 * 「点 × 只隐藏窗口」在 Windows 上是好体验（托盘能召回），
 * 但在**没有系统托盘**的 Linux 桌面上会制造一个用户无法自我恢复的状态：
 * 窗口没了、托盘也没有，只剩终端 kill 进程。
 *
 * ## 为什么测 `decideHideOnClose` 而不是 `shouldHideOnClose`
 *
 * 后者直接读 `os.name`，在任何一台机器上都只走**一个**分支。
 * 在 Windows 上跑，Linux 那条最关键的降级逻辑永远测不到——
 * 我曾试着用「改坏实现看测试是否变红」做负对照，发现根本抓不到，
 * 就是因为分支压根没被执行。
 *
 * 把 `osName` 提成参数后，三种平台 × 有无托盘共 6 种组合都能直接断言。
 */
class DesktopPlatformAdaptationTest {

    /** 有托盘时，**所有平台**都应隐藏窗口：这是默认体验，关窗保活。 */
    @Test
    fun hidesOnEveryPlatformWhenTrayIsAvailable() {
        listOf("Windows 10", "Mac OS X", "Linux").forEach { os ->
            assert(DesktopPlatformAdaptation.decideHideOnClose(os, trayAvailable = true)) {
                "$os：托盘可用时应隐藏窗口"
            }
        }
    }

    /**
     * Windows / macOS 无托盘时仍隐藏——它们有系统级召回入口。
     *
     * - Windows：任务栏图标
     * - macOS：Dock 图标（配合 `APP_EVENT_REOPENED` 适配）
     */
    @Test
    fun windowsAndMacStillHideWithoutTray() {
        listOf("Windows 10", "Mac OS X", "Darwin").forEach { os ->
            assert(DesktopPlatformAdaptation.decideHideOnClose(os, trayAvailable = false)) {
                "$os：即使没有托盘，任务栏/Dock 仍是召回入口，应继续隐藏"
            }
        }
    }

    /**
     * **Linux 无托盘时必须退出**——这是整套适配存在的唯一理由。
     *
     * GNOME（Ubuntu/Fedora 默认桌面）已移除传统系统托盘，除非用户手动装
     * AppIndicator 扩展；纯 Wayland 下 Java 的 `SystemTray` 也可能不可用。
     * 这时若仍隐藏窗口，用户除了终端 kill 进程没有任何办法找回界面。
     */
    @Test
    fun linuxWithoutTrayFallsBackToQuit() {
        listOf("Linux", "FreeBSD", "SunOS").forEach { os ->
            assert(!DesktopPlatformAdaptation.decideHideOnClose(os, trayAvailable = false)) {
                "$os：没有托盘就没有召回入口，关闭必须退回退出程序"
            }
        }
    }

    /**
     * 大小写不敏感。
     *
     * `os.name` 的实际取值在不同 JVM/平台上大小写不一（`Linux` / `Mac OS X` / `Windows 10`），
     * 若实现用区分大小写的比较，某些平台会静默走错分支。
     */
    @Test
    fun osNameMatchingIsCaseInsensitive() {
        assert(DesktopPlatformAdaptation.decideHideOnClose("WINDOWS 11", false)) {
            "大写 WINDOWS 应识别为 Windows"
        }
        assert(DesktopPlatformAdaptation.decideHideOnClose("mac os x", false)) {
            "全小写 mac os x 应识别为 macOS"
        }
        assert(!DesktopPlatformAdaptation.decideHideOnClose("LINUX", false)) {
            "大写 LINUX 无托盘时应退出"
        }
    }
}
