package top.cyixlq.cymusic.desktop.ui

import top.cyixlq.cymusic.data.settings.DesktopLyricSettings
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import top.cyixlq.cymusic.ui.SettingsPlatform

/**
 * 桌面端的 [SettingsPlatform]。
 *
 * Android 的两件事在桌面根本不存在，所以这里的答案与 Android 完全不同：
 * - **悬浮窗权限**：Android 要 `SYSTEM_ALERT_WINDOW` 运行时授权；桌面的歌词窗口
 *   就是进程内的第二个 `Window`，不需要任何权限，恒为已授权。
 * - **缓存**：桌面暂未实现缓存统计，恒报 0、清空为空操作。
 *
 * 歌词窗口的显示由 `DesktopLyricWindow` 直接订阅 `DesktopLyricSettings.enabled`，
 * 所以 `setDesktopLyricEnabled` 只需确认状态可写。返回 true 是必要的：
 * `SettingsViewModel` 在返回 false 时会把开关回滚成关闭——这正是桌面端
 * 「状态栏歌词开关点不开」的原因（此前用的是默认空实现，恒返回 false）。
 */
class DesktopSettingsPlatform : SettingsPlatform {

    override fun cacheEnabled(): Boolean = true
    override fun setCacheEnabled(enabled: Boolean) = Unit
    override suspend fun cacheSizeBytes(): Long = 0L
    override suspend fun clearCache() = Unit
    override fun applyCacheLimit(bytes: Long) = Unit

    // 桌面没有悬浮窗权限概念：歌词窗口是应用自己的窗口。
    override fun hasOverlayPermission(): Boolean = true
    override fun requestOverlayPermission() = Unit
    override fun openOverlayPermissionSettings() = Unit

    override fun setDesktopLyricEnabled(enabled: Boolean): Boolean {
        DesktopLyricSettings.setEnabled(enabled)
        return true
    }

    /** 外观改动写回唯一状态源；歌词窗口订阅同一份 Flow，拖动滑块即时生效。 */
    override fun applyLyricStyle(style: DesktopLyricStyle) = DesktopLyricSettings.setStyle(style)

    // 预览背景由 DesktopLyricPreview 驱动，DesktopLyricContent 订阅它的 state。
    // 这里不再重复写 `style`：调用方传入的就是 `DesktopLyricSettings.style` 的当前值，
    // 而每次滑块改动都已由 [applyLyricStyle] 落盘，重复写只会多一次无谓的偏好 IO。
    override fun enterLyricPreview(style: DesktopLyricStyle) = DesktopLyricPreview.enter()

    override fun exitLyricPreview() = DesktopLyricPreview.exit()
    override fun flashLyricPreviewBackground() = DesktopLyricPreview.flash()
}
