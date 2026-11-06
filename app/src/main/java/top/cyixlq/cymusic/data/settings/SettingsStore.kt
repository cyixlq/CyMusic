package top.cyixlq.cymusic.data.settings

import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.AVAILABLE_QUALITIES
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality

/** 自动缓存上限档位（技术方案 8.2 / Q11）。 */
enum class CacheLimit(val id: String, val bytes: Long?) {
    OFF("off", 0L),
    MB500("500mb", 500L * 1024 * 1024),
    GB1("1gb", 1L * 1024 * 1024 * 1024),
    GB2("2gb", 2L * 1024 * 1024 * 1024),
    GB4("4gb", 4L * 1024 * 1024 * 1024),
    GB8("8gb", 8L * 1024 * 1024 * 1024),
    CUSTOM("custom", null);

    companion object {
        const val CUSTOM_MIN_BYTES = 500L * 1024 * 1024
        const val CUSTOM_MAX_BYTES = 64L * 1024 * 1024 * 1024
        val DEFAULT = GB8

        fun fromId(id: String): CacheLimit = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

class SettingsStore(private val store: StringStore) {

    /**
     * 当前音乐源平台。
     *
     * 只返回可播放平台（`PlatformRegistry.playable`）：若历史设置里存的是
     * `wy` / `mg`（当前插件无法解析播放地址），回退到酷我，避免选中后放不出声。
     */
    fun platform(): Platform {
        val stored = store.getString(KEY_PLATFORM).orEmpty()
        val saved = Platform.entries.firstOrNull { it.id == stored }
        return top.cyixlq.cymusic.platform.PlatformRegistry.playableOrFallback(saved)
    }

    fun putPlatform(platform: Platform) =
        store.putString(KEY_PLATFORM, top.cyixlq.cymusic.platform.PlatformRegistry.playableOrFallback(platform).id)

    fun quality(): Quality {
        val stored = store.getString(KEY_QUALITY).orEmpty()
        return Quality.entries.firstOrNull { it.id == stored }?.takeIf { it in AVAILABLE_QUALITIES }
            ?: Quality.K320
    }

    fun putQuality(quality: Quality) = store.putString(KEY_QUALITY, quality.id)

    /**
     * 批量下载优先音质（需求 5）。
     *
     * 批量下载先试该音质，不可用则逐级降到更低音质；全不可用则标记失败。
     * 默认与单项下载一致，为 320k。
     */
    fun batchQuality(): Quality {
        val stored = store.getString(KEY_BATCH_QUALITY).orEmpty()
        return Quality.entries.firstOrNull { it.id == stored }?.takeIf { it in AVAILABLE_QUALITIES }
            ?: Quality.K320
    }

    fun putBatchQuality(quality: Quality) = store.putString(KEY_BATCH_QUALITY, quality.id)

    fun cacheEnabled(): Boolean = store.getString(KEY_CACHE_ENABLED) != "false"

    fun putCacheEnabled(enabled: Boolean) = store.putString(KEY_CACHE_ENABLED, enabled.toString())

    fun cacheLimit(): CacheLimit = CacheLimit.fromId(store.getString(KEY_CACHE_LIMIT).orEmpty())

    fun putCacheLimit(limit: CacheLimit) = store.putString(KEY_CACHE_LIMIT, limit.id)

    /** 自定义上限，取值被夹在 [CacheLimit.CUSTOM_MIN_BYTES, CacheLimit.CUSTOM_MAX_BYTES]。 */
    fun customCacheBytes(): Long {
        val raw = store.getString(KEY_CACHE_CUSTOM_BYTES)?.toLongOrNull() ?: CacheLimit.CUSTOM_MIN_BYTES
        return raw.coerceIn(CacheLimit.CUSTOM_MIN_BYTES, CacheLimit.CUSTOM_MAX_BYTES)
    }

    fun putCustomCacheBytes(bytes: Long) =
        store.putString(KEY_CACHE_CUSTOM_BYTES, bytes.coerceIn(CacheLimit.CUSTOM_MIN_BYTES, CacheLimit.CUSTOM_MAX_BYTES).toString())

    fun desktopLyricEnabled(): Boolean = store.getString(KEY_DESKTOP_LYRIC) == "true"

    fun putDesktopLyricEnabled(enabled: Boolean) = store.putString(KEY_DESKTOP_LYRIC, enabled.toString())

    /**
     * 桌面歌词外观（宽度、字号、位置、颜色）。
     *
     * 由设置页直接配置，悬浮窗不再支持拖动（需求变更 2026-11-03）。
     */
    fun desktopLyricStyle(): DesktopLyricStyle {
        val width = store.getString(KEY_DESKTOP_LYRIC_WIDTH)?.toIntOrNull()
            ?: DesktopLyricStyle.DEFAULT_WIDTH_DP
        val fontSize = store.getString(KEY_DESKTOP_LYRIC_FONT_SIZE)?.toIntOrNull()
            ?: DesktopLyricStyle.DEFAULT_FONT_SIZE_SP
        val x = store.getString(KEY_DESKTOP_LYRIC_X)?.toIntOrNull() ?: DesktopLyricStyle.DEFAULT_X_DP
        val y = store.getString(KEY_DESKTOP_LYRIC_Y)?.toIntOrNull() ?: DesktopLyricStyle.DEFAULT_Y_DP
        val color = store.getString(KEY_DESKTOP_LYRIC_COLOR)?.toLongOrNull()?.toInt()
            ?: DesktopLyricStyle.DEFAULT_COLOR
        return DesktopLyricStyle(
            widthDp = width.coerceIn(DesktopLyricStyle.MIN_WIDTH_DP, DesktopLyricStyle.MAX_WIDTH_DP),
            fontSizeSp = fontSize.coerceIn(DesktopLyricStyle.MIN_FONT_SIZE_SP, DesktopLyricStyle.MAX_FONT_SIZE_SP),
            xDp = x.coerceIn(DesktopLyricStyle.MIN_X_DP, DesktopLyricStyle.MAX_X_DP),
            yDp = y.coerceAtLeast(DesktopLyricStyle.MIN_Y_DP),
            color = color,
        )
    }

    fun putDesktopLyricStyle(style: DesktopLyricStyle) {
        store.putString(KEY_DESKTOP_LYRIC_WIDTH, style.widthDp.toString())
        store.putString(KEY_DESKTOP_LYRIC_FONT_SIZE, style.fontSizeSp.toString())
        store.putString(KEY_DESKTOP_LYRIC_X, style.xDp.toString())
        store.putString(KEY_DESKTOP_LYRIC_Y, style.yDp.toString())
        store.putString(KEY_DESKTOP_LYRIC_COLOR, style.color.toString())
    }

    /** 实际生效的缓存上限（字节）；关闭自动缓存或"不缓存"档位时为 0。 */
    fun effectiveCacheBytes(): Long {
        if (!cacheEnabled()) return 0L
        val limit = cacheLimit()
        return if (limit == CacheLimit.CUSTOM) customCacheBytes() else (limit.bytes ?: 0L)
    }

    /** 是否允许写入缓存（读取缓存不受此限制，见技术方案 8.2）。 */
    fun cacheWritesEnabled(): Boolean = effectiveCacheBytes() > 0L

    private companion object {
        const val KEY_PLATFORM = "settings.platform"
        const val KEY_BATCH_QUALITY = "settings.batch_quality"
        const val KEY_QUALITY = "settings.quality"
        const val KEY_CACHE_ENABLED = "settings.cache.enabled"
        const val KEY_CACHE_LIMIT = "settings.cache.limit"
        const val KEY_CACHE_CUSTOM_BYTES = "settings.cache.customBytes"
        const val KEY_DESKTOP_LYRIC = "settings.desktopLyric.enabled"
        const val KEY_DESKTOP_LYRIC_WIDTH = "settings.desktopLyric.width"
        const val KEY_DESKTOP_LYRIC_FONT_SIZE = "settings.desktopLyric.fontSize"
        const val KEY_DESKTOP_LYRIC_X = "settings.desktopLyric.x"
        const val KEY_DESKTOP_LYRIC_Y = "settings.desktopLyric.y"
        const val KEY_DESKTOP_LYRIC_COLOR = "settings.desktopLyric.color"
    }
}
