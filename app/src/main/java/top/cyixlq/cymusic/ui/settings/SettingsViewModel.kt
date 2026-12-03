package top.cyixlq.cymusic.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.cyixlq.cymusic.cache.MediaCache
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.CacheLimit
import top.cyixlq.cymusic.data.settings.DesktopLyricSettings
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.desktoplyric.DesktopLyricCoordinator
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
    val lyricStyle: DesktopLyricStyle = DesktopLyricStyle(),
)

/**
 * 设置页。
 *
 * 这是 12 个 ViewModel 里唯一不拿 `AppDependencies` 的一个：它要的东西
 * （缓存目录大小、悬浮窗权限、桌面歌词协调器）全是 Android 特化能力，
 * 不属于容器里的六项数据依赖。因此仍然接收 `Context`，但**不再自己从全局单例取协调器**
 * ——那个对象由界面层传进来，阶段 6 Task 5 会把这两项一起换成平台切口。
 */
class SettingsViewModel(
    private val app: Context,
    /** 桌面歌词悬浮窗协调器；由界面层提供（Android 侧目前是应用级单例）。 */
    private val lyricCoordinator: DesktopLyricCoordinator,
) : ViewModel() {

    private val store = SettingsStore(PreferenceStringStore)

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        // 订阅共享状态：设置页与「状态栏歌词」二级页是两个独立 ViewModel，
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
        cacheSizeBytes = MediaCache.sizeBytes(app, store.effectiveCacheBytes()),
        quality = store.quality(),
        batchQuality = store.batchQuality(),
        platform = store.platform(),
        desktopLyric = DesktopLyricSettings.enabled.value,
        lyricStyle = DesktopLyricSettings.style.value,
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
        DesktopLyricSettings.setEnabled(enabled)
        _state.value = _state.value.copy(desktopLyric = enabled)
        if (enabled) {
            // 权限已由调用方校验；启动失败时回滚开关，避免状态与实际情况不一致。
            if (!lyricCoordinator.start()) {
                DesktopLyricSettings.setEnabled(false)
                _state.value = _state.value.copy(desktopLyric = false)
            }
        } else {
            lyricCoordinator.stop()
        }
    }

    /** 悬浮窗权限是否已授予（技术方案 13）。 */
    fun canDrawOverlays(): Boolean = android.provider.Settings.canDrawOverlays(app)

    /** 修改桌面歌词外观并即时应用到悬浮窗（需求变更 2026-11-03）。 */
    fun setLyricStyle(style: DesktopLyricStyle) {
        DesktopLyricSettings.setStyle(style)
        _state.value = _state.value.copy(lyricStyle = DesktopLyricSettings.style.value)
        lyricCoordinator.applyStyle(DesktopLyricSettings.style.value)
    }

    suspend fun clearCache() {
        withContext(Dispatchers.IO) {
            MediaCache.clear(app, store.effectiveCacheBytes())
        }
        _state.value = _state.value.copy(cacheSizeBytes = 0L)
    }
}
