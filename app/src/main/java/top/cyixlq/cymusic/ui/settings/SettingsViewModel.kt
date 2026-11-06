package top.cyixlq.cymusic.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import top.cyixlq.cymusic.cache.MediaCache
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.CacheLimit
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality

data class SettingsUiState(
    val cacheEnabled: Boolean = true,
    val cacheLimit: CacheLimit = CacheLimit.DEFAULT,
    val customCacheBytes: Long = CacheLimit.CUSTOM_MIN_BYTES,
    val cacheSizeBytes: Long = 0L,
    val quality: Quality = Quality.K320,
    val batchQuality: Quality = Quality.K320,
    val platform: Platform = Platform.KW,
    val desktopLyric: Boolean = false,
    val lyricStyle: top.cyixlq.cymusic.data.settings.DesktopLyricStyle =
        top.cyixlq.cymusic.data.settings.DesktopLyricStyle(),
)

class SettingsViewModel(private val app: Context) : ViewModel() {

    private val store = SettingsStore(PreferenceStringStore)

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private fun readState() = SettingsUiState(
        cacheEnabled = store.cacheEnabled(),
        cacheLimit = store.cacheLimit(),
        customCacheBytes = store.customCacheBytes(),
        cacheSizeBytes = MediaCache.sizeBytes(app, store.effectiveCacheBytes()),
        quality = store.quality(),
        batchQuality = store.batchQuality(),
        platform = store.platform(),
        desktopLyric = store.desktopLyricEnabled(),
        lyricStyle = store.desktopLyricStyle(),
    )

    fun refreshSize() {
        _state.value = _state.value.copy(
            cacheSizeBytes = MediaCache.sizeBytes(app, store.effectiveCacheBytes()),
        )
    }

    fun setCacheEnabled(enabled: Boolean) {
        store.putCacheEnabled(enabled)
        _state.value = _state.value.copy(cacheEnabled = enabled)
    }

    fun setCacheLimit(limit: CacheLimit) {
        store.putCacheLimit(limit)
        // 调低上限后立即淘汰（技术方案 8.3）。
        MediaCache.updateMaxBytes(store.effectiveCacheBytes())
        _state.value = readState()
    }

    fun setCustomCacheBytes(bytes: Long) {
        store.putCustomCacheBytes(bytes)
        MediaCache.updateMaxBytes(store.effectiveCacheBytes())
        _state.value = readState()
    }

    fun setQuality(quality: Quality) {
        store.putQuality(quality)
        _state.value = _state.value.copy(quality = quality)
    }

    /** 批量下载优先音质（需求 5）。 */
    fun setBatchQuality(quality: Quality) {
        store.putBatchQuality(quality)
        _state.value = _state.value.copy(batchQuality = quality)
    }

    fun setPlatform(platform: Platform) {
        store.putPlatform(platform)
        _state.value = _state.value.copy(platform = platform)
    }

    fun setDesktopLyric(enabled: Boolean) {
        store.putDesktopLyricEnabled(enabled)
        _state.value = _state.value.copy(desktopLyric = enabled)
        val coordinator = top.cyixlq.cymusic.data.AppContainer.desktopLyric(app)
        if (enabled) {
            // 权限已由调用方校验；启动失败时回滚开关，避免状态与实际情况不一致。
            if (!coordinator.start()) {
                store.putDesktopLyricEnabled(false)
                _state.value = _state.value.copy(desktopLyric = false)
            }
        } else {
            coordinator.stop()
        }
    }

    /** 悬浮窗权限是否已授予（技术方案 13）。 */
    fun canDrawOverlays(): Boolean = android.provider.Settings.canDrawOverlays(app)

    /** 修改桌面歌词外观并即时应用到悬浮窗（需求变更 2026-11-03）。 */
    fun setLyricStyle(style: top.cyixlq.cymusic.data.settings.DesktopLyricStyle) {
        store.putDesktopLyricStyle(style)
        _state.value = _state.value.copy(lyricStyle = style)
        top.cyixlq.cymusic.data.AppContainer.desktopLyric(app).applyStyle(style)
    }

    suspend fun clearCache() {
        withContext(Dispatchers.IO) {
            MediaCache.clear(app, store.effectiveCacheBytes())
        }
        _state.value = _state.value.copy(cacheSizeBytes = 0L)
    }
}
