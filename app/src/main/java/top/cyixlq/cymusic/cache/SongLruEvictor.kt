package top.cyixlq.cymusic.cache

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan

/**
 * 按歌曲整体淘汰的缓存策略（技术方案 8.3 / D4）。
 *
 * 不采用 Media3 自带的 [androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor]：
 * 后者按片段淘汰，可能删掉一首歌的一部分，导致播放时重新请求。
 * 这里以缓存键（`平台:ID:音质`）为单位统计并淘汰整首，同时跳过当前播放的键。
 */
@UnstableApi
class SongLruEvictor(
    private var maxBytes: Long,
    private val now: () -> Long = { System.currentTimeMillis() },
    /** 便于测试注入；默认委托给 [Cache.removeResource]。 */
    private val removeResource: (Cache, String) -> Unit = { cache, key -> cache.removeResource(key) },
) : CacheEvictor {

    private data class SongEntry(var bytes: Long, var lastUsed: Long)

    private val songs = mutableMapOf<String, SongEntry>()

    @Volatile
    private var protectedKey: String? = null

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        touch(key)
        evictIfNeeded(cache)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        val entry = songs.getOrPut(span.key) { SongEntry(0L, now()) }
        entry.bytes += span.length
        entry.lastUsed = now()
        evictIfNeeded(cache)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        val entry = songs[span.key] ?: return
        entry.bytes -= span.length
        if (entry.bytes <= 0L) songs.remove(span.key)
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        touch(newSpan.key)
    }

    /** 播放层在切歌时告知当前歌曲键，淘汰时跳过它（技术方案 8.3）。 */
    fun protect(key: String?) {
        protectedKey = key
    }

    fun updateMaxBytes(bytes: Long) {
        maxBytes = bytes.coerceAtLeast(0L)
    }

    /** 供测试与诊断：当前统计的歌曲数与总量。 */
    fun cachedBytes(): Long = songs.values.sumOf { it.bytes }

    fun cachedSongCount(): Int = songs.size

    private fun touch(key: String) {
        songs[key]?.lastUsed = now()
    }

    private fun evictIfNeeded(cache: Cache) {
        if (maxBytes <= 0L) return
        while (cachedBytes() > maxBytes) {
            val victim = songs.entries
                .filter { it.key != protectedKey }
                .minByOrNull { it.value.lastUsed }
                ?: return
            songs.remove(victim.key)
            removeResource(cache, victim.key)
        }
    }
}
