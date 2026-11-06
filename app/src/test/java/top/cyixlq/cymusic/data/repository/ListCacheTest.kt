package top.cyixlq.cymusic.data.repository

import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.cyixlq.cymusic.model.CACHE_DURATION

class ListCacheTest {

    private class MemoryStore : StringStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
    }

    private val listType = TypeToken.getParameterized(List::class.java, String::class.java).type

    @Test
    fun freshEntryIsReturnedWithinDuration() {
        var clock = 1_000L
        val cache = ListCache(MemoryStore(), now = { clock })
        cache.write("k", listOf("a", "b"))
        clock += CACHE_DURATION
        assertEquals(listOf("a", "b"), cache.read<List<String>>("k", listType))
    }

    @Test
    fun entryExpiresAfterDuration() {
        var clock = 1_000L
        val cache = ListCache(MemoryStore(), now = { clock })
        cache.write("k", listOf("a"))
        clock += CACHE_DURATION + 1
        assertNull(cache.read<List<String>>("k", listType))
    }

    @Test
    fun missingKeyReturnsNull() {
        assertNull(ListCache(MemoryStore()).read<List<String>>("absent", listType))
    }

    @Test
    fun corruptEntryReturnsNullInsteadOfThrowing() {
        val store = MemoryStore()
        store.putString("k", "{not json")
        assertNull(ListCache(store).read<List<String>>("k", listType))
    }
}
