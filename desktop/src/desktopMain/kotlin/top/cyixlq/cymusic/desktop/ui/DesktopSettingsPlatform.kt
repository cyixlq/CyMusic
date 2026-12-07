package top.cyixlq.cymusic.desktop.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.DesktopLyricSettings
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.desktop.cache.DesktopMediaCache
import top.cyixlq.cymusic.ui.SettingsPlatform

/**
 * 桌面端的 [SettingsPlatform]。
 *
 * Android 的两件事在桌面根本不存在，所以这里的答案与 Android 完全不同：
 * - **悬浮窗权限**：Android 要 `SYSTEM_ALERT_WINDOW` 运行时授权；桌面的歌词窗口
 *   就是进程内的第二个 `Window`，不需要任何权限，恒为已授权。
 * - **缓存**：桌面没有 Media3 的 `SimpleCache`，缓存由 [DesktopMediaCache]
 *   这个回环 HTTP 代理承担（阶段 9 §5.7.1）。四个缓存方法全部转到它身上，
 *   开关与上限仍以共享的 [SettingsStore] 为准——设置页两边读写的是同一份偏好。
 *
 * 歌词窗口的显示由 `DesktopLyricWindow` 直接订阅 `DesktopLyricSettings.enabled`，
 * 所以 `setDesktopLyricEnabled` 只需确认状态可写。返回 true 是必要的：
 * `SettingsViewModel` 在返回 false 时会把开关回滚成关闭——这正是桌面端
 * 「状态栏歌词开关点不开」的原因（此前用的是默认空实现，恒返回 false）。
 *
 * @param cache 进程内唯一的那份缓存。由 `Main.kt` 创建并注入；
 *   `baseUrl` 为 null（端口绑定失败）时四个方法各自退化为 0 / 空操作。
 */
class DesktopSettingsPlatform(
    private val cache: DesktopMediaCache,
) : SettingsPlatform {

    private val store = SettingsStore(PreferenceStringStore)

    /** 与 Android 一致：读共享偏好，而不是问缓存实例「你现在开没开」。 */
    override fun cacheEnabled(): Boolean = store.cacheEnabled()

    /**
     * 开关落盘后的即时动作：把「此刻生效的上限」重新应用一次。
     *
     * 关掉 → 上限变 0（不淘汰已有字节，与 Android 的 `SongLruEvictor` 一致：
     * 关缓存只表示不再写，用户想清干净得点「清空缓存」）；
     * 打开 → 上限回到用户选的档位并立刻淘汰一次。
     *
     * 不做这一步的话，「启动时缓存是关的 → 上限 0 → 用户打开缓存」之后上限一直停在 0，
     * 淘汰器再也不跑，缓存会无限增长——只有用户恰好又去动了一次上限滑块才会恢复。
     */
    override fun setCacheEnabled(enabled: Boolean) = cache.applyLimit(store.effectiveCacheBytes())

    override suspend fun cacheSizeBytes(): Long = withContext(Dispatchers.IO) { cache.sizeBytes() }

    override suspend fun clearCache() {
        withContext(Dispatchers.IO) { cache.clear() }
    }

    override fun applyCacheLimit(bytes: Long) = cache.applyLimit(bytes)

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
