package top.cyixlq.cymusic.ui.platform

import android.content.Context
import androidx.core.net.toUri
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.cyixlq.cymusic.cache.MediaCache
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.desktoplyric.DesktopLyricCoordinator
import top.cyixlq.cymusic.ui.SettingsPlatform

/**
 * 设置页的 Android 实现：缓存走 Media3 的 [MediaCache]，桌面歌词走悬浮窗协调器。
 */
class AndroidSettingsPlatform(context: Context) : SettingsPlatform {

    private val app = context.applicationContext
    private val store = SettingsStore(PreferenceStringStore)
    private val lyricCoordinator by lazy { DesktopLyricCoordinator(app) }

    override fun cacheEnabled(): Boolean = store.cacheEnabled()

    override fun setCacheEnabled(enabled: Boolean) = Unit

    override suspend fun cacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        MediaCache.sizeBytes(app, store.effectiveCacheBytes())
    }

    override suspend fun clearCache() {
        withContext(Dispatchers.IO) {
            MediaCache.clear(app, store.effectiveCacheBytes())
        }
    }

    override fun applyCacheLimit(bytes: Long) = MediaCache.updateMaxBytes(bytes)

    override fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(app)

    override fun requestOverlayPermission() = Unit

    override fun setDesktopLyricEnabled(enabled: Boolean): Boolean =
        if (enabled) lyricCoordinator.start() else { lyricCoordinator.stop(); true }

    override fun applyLyricStyle(style: DesktopLyricStyle) = lyricCoordinator.applyStyle(style)

    override fun enterLyricPreview(style: DesktopLyricStyle) = lyricCoordinator.enterPreview(style)

    override fun exitLyricPreview() = lyricCoordinator.exitPreview()

    override fun flashLyricPreviewBackground() = lyricCoordinator.flashPreviewBackground()

    override fun openOverlayPermissionSettings() {
        try {
            app.startActivity(
                android.content.Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    "package:${app.packageName}".toUri(),
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Throwable) {
            // 部分 ROM 没有这个设置页，跳转失败不提示（开关会保持关闭）。
        }
    }
}
