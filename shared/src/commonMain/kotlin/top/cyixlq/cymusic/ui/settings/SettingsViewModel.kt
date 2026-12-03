package top.cyixlq.cymusic.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.CacheLimit
import top.cyixlq.cymusic.data.settings.DesktopLyricSettings
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.ui.NoopSettingsPlatform
import top.cyixlq.cymusic.ui.SettingsPlatform

data class SettingsUiState(
    val cacheEnabled: Boolean = true,
    val cacheLimit: CacheLimit = CacheLimit.DEFAULT,
    val customCacheBytes: Long = CacheLimit.CUSTOM_MIN_BYTES,
    val cacheSizeBytes: Long = 0L,
    val quality: Quality = Quality.K320,
    val batchQuality: Quality = Quality.K320,
    val platform: Platform = Platform.KW,
    val desktopLyric: Boolean = false,
    val lyricStyle: DesktopLyricStyle = DesktopLyricStyle(),
)

/**
 * 设置页。
 *
 * 平台特化能力（缓存目录、缓存淘汰器、桌面歌词悬浮窗、悬浮窗权限）全部经
 * [SettingsPlatform] 走——这个 ViewModel 因此不需要 `Context`，可以进 commonMain。
 */
class SettingsViewModel(
    private val platform: SettingsPlatform = NoopSettingsPlatform,
) : ViewModel() {

    private val store = SettingsStore(PreferenceStringStore)

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        // 设置页与「状态栏歌词」二级页是两个独立 ViewModel，
        // 二级页改开关后必须立刻反映到上级页的「已开启 / 已关闭」文案。
        viewModelScope.launch {
            DesktopLyricSettings.enabled.collect { enabled ->
                _state.value = _state.value.copy(desktopLyric = enabled)
            }
        }
        viewModelScope.launch {
            DesktopLyricSettings.style.collect { style ->
                _state.value = _state.value.copy(lyricStyle = style)
            }
        }
    }

    private fun readState() = SettingsUiState(
        cacheEnabled = store.cacheEnabled(),
        cacheLimit = store.cacheLimit(),
        customCacheBytes = store.customCacheBytes(),
        // 缓存大小要读磁盘，构造时先给 0，由 refreshSize() 异步填。
        cacheSizeBytes = 0L,
        quality = store.quality(),
        batchQuality = store.batchQuality(),
        platform = store.platform(),
        desktopLyric = DesktopLyricSettings.enabled.value,
        lyricStyle = DesktopLyricSettings.style.value,
    )

    fun refreshSize() {
        viewModelScope.launch {
            _state.value = _state.value.copy(cacheSizeBytes = platform.cacheSizeBytes())
        }
    }

    fun setCacheEnabled(enabled: Boolean) {
        store.putCacheEnabled(enabled)
        platform.setCacheEnabled(enabled)
        _state.value = _state.value.copy(cacheEnabled = enabled)
    }

    fun setCacheLimit(limit: CacheLimit) {
        store.putCacheLimit(limit)
        // 调低上限后立即淘汰（技术方案 8.3）。
        platform.applyCacheLimit(store.effectiveCacheBytes())
        _state.value = readState()
    }

    fun setCustomCacheBytes(bytes: Long) {
        store.putCustomCacheBytes(bytes)
        platform.applyCacheLimit(store.effectiveCacheBytes())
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
        DesktopLyricSettings.setEnabled(enabled)
        _state.value = _state.value.copy(desktopLyric = enabled)
        // 权限已由调用方校验；启动失败时回滚开关，避免状态与实际情况不一致。
        if (enabled && !platform.setDesktopLyricEnabled(true)) {
            DesktopLyricSettings.setEnabled(false)
            _state.value = _state.value.copy(desktopLyric = false)
        } else if (!enabled) {
            platform.setDesktopLyricEnabled(false)
        }
    }

    /** 悬浮窗权限是否已授予（技术方案 13）。 */
    fun canDrawOverlays(): Boolean = platform.hasOverlayPermission()

    /** 修改桌面歌词外观并即时应用到悬浮窗（需求变更 2026-11-03）。 */
    fun setLyricStyle(style: DesktopLyricStyle) {
        DesktopLyricSettings.setStyle(style)
        _state.value = _state.value.copy(lyricStyle = DesktopLyricSettings.style.value)
        platform.applyLyricStyle(DesktopLyricSettings.style.value)
    }

    suspend fun clearCache() {
        platform.clearCache()
        _state.value = _state.value.copy(cacheSizeBytes = 0L)
    }
}
