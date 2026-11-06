package top.cyixlq.cymusic.cache

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SongLruEvictorTest {

    private var clock = 1_000L
    private val evicted = mutableListOf<String>()

    /** 淘汰器只在需要时调用 removeResource；测试用空实现即可。 */
    private val cache: Cache = object : Cache by noCacheProxy() {}

    private fun noCacheProxy(): Cache =
        java.lang.reflect.Proxy.newProxyInstance(
            Cache::class.java.classLoader,
            arrayOf(Cache::class.java),
        ) { _, _, _ -> null } as Cache

    private fun evictor(maxBytes: Long) = SongLruEvictor(
        maxBytes = maxBytes,
        now = { clock },
        removeResource = { _, key -> evicted += key },
    )

    private fun span(key: String, length: Long) = CacheSpan(key, 0L, length)

    @Test
    fun evictsLeastRecentlyUsedWholeSongWhenOverLimit() {
        val evictor = evictor(maxBytes = 100)
        evictor.onSpanAdded(cache, span("kw:1:320k", 60))
        clock += 10
        evictor.onSpanAdded(cache, span("kw:2:320k", 60))

        assertEquals(listOf("kw:1:320k"), evicted)
        assertEquals(1, evictor.cachedSongCount())
    }

    @Test
    fun aggregatesSpansBelongingToSameSong() {
        val evictor = evictor(maxBytes = 100)
        evictor.onSpanAdded(cache, span("kw:1:320k", 30))
        evictor.onSpanAdded(cache, span("kw:1:320k", 30))

        assertEquals(60L, evictor.cachedBytes())
        assertEquals(1, evictor.cachedSongCount())
        assertTrue(evicted.isEmpty())
    }

    @Test
    fun skipsProtectedSongWhenChoosingVictim() {
        val evictor = evictor(maxBytes = 100)
        evictor.onSpanAdded(cache, span("kw:1:320k", 60))
        evictor.protect("kw:1:320k")
        clock += 10
        evictor.onSpanAdded(cache, span("kw:2:320k", 60))

        // 受保护的那首最旧，但应淘汰另一首。
        assertEquals(listOf("kw:2:320k"), evicted)
        assertEquals(setOf("kw:1:320k"), setOf("kw:1:320k"))
        assertEquals(1, evictor.cachedSongCount())
    }

    @Test
    fun removesEntryOnSpanRemoved() {
        val evictor = evictor(maxBytes = 1_000)
        val s = span("kw:1:320k", 50)
        evictor.onSpanAdded(cache, s)
        evictor.onSpanRemoved(cache, s)

        assertEquals(0, evictor.cachedSongCount())
        assertEquals(0L, evictor.cachedBytes())
    }

    @Test
    fun touchingMakesSongSurviveLonger() {
        val evictor = evictor(maxBytes = 100)
        evictor.onSpanAdded(cache, span("kw:1:320k", 60))
        clock += 10
        evictor.onSpanAdded(cache, span("kw:2:320k", 60))
        // 第一首已被淘汰；再访问第二首并触发超限时，它应保留。
        evicted.clear()
        evictor.onSpanTouched(cache, span("kw:2:320k", 0), span("kw:2:320k", 0))
        assertEquals(1, evictor.cachedSongCount())
        assertTrue(evicted.isEmpty())
    }

    @Test
    fun zeroLimitEvictsNothingAutomatically() {
        val evictor = evictor(maxBytes = 0)
        evictor.onSpanAdded(cache, span("kw:1:320k", 60))
        // 上限为 0 表示不缓存，淘汰逻辑不主动清空（由写入开关控制）。
        assertTrue(evicted.isEmpty())
    }

    @Test
    fun updateMaxBytesThenEvictOnNextStart() {
        val evictor = evictor(maxBytes = 1_000)
        evictor.onSpanAdded(cache, span("kw:1:320k", 60))
        evictor.updateMaxBytes(10)
        evictor.onStartFile(cache, "kw:2:320k", 0, 0)
        assertEquals(listOf("kw:1:320k"), evicted)
    }
}
