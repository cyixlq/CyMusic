package top.cyixlq.cymusic.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 搜索历史的存取与去重规则。
 *
 * 覆盖回归点：重复搜索要提到最前（不能出现两条）、大小写视为同一个词、
 * 空串不写入、超出 [SearchHistoryStore.MAX_SIZE] 丢弃最旧的一条、坏数据按空历史处理。
 */
class SearchHistoryStoreTest {

    private class MemoryStore : StringStore {
        val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
    }

    @Test
    fun addPutsLatestFirst() {
        val store = SearchHistoryStore(MemoryStore())
        assertEquals(listOf("a"), store.add("a"))
        assertEquals(listOf("b", "a"), store.add("b"))
        assertEquals(listOf("b", "a"), store.read())
    }

    @Test
    fun repeatedKeywordMovesToFrontWithoutDuplicating() {
        val store = SearchHistoryStore(MemoryStore())
        store.add("a")
        store.add("b")
        assertEquals(listOf("a", "b"), store.add("a"))
    }

    @Test
    fun duplicateIgnoringCaseIsDeduplicated() {
        val store = SearchHistoryStore(MemoryStore())
        store.add("Jay")
        val next = store.add("jay")
        assertEquals(listOf("jay"), next)
    }

    @Test
    fun blankKeywordIsIgnored() {
        val store = SearchHistoryStore(MemoryStore())
        store.add("a")
        assertEquals(listOf("a"), store.add("   "))
        assertEquals(listOf("a"), store.read())
    }

    @Test
    fun keywordIsTrimmedBeforeSaving() {
        val store = SearchHistoryStore(MemoryStore())
        assertEquals(listOf("周杰伦"), store.add("  周杰伦  "))
    }

    @Test
    fun exceedingMaxSizeDropsOldest() {
        val store = SearchHistoryStore(MemoryStore())
        repeat(SearchHistoryStore.MAX_SIZE + 3) { index -> store.add("w$index") }
        val history = store.read()
        assertEquals(SearchHistoryStore.MAX_SIZE, history.size)
        assertEquals("w${SearchHistoryStore.MAX_SIZE + 2}", history.first())
        assertTrue(history.none { it == "w0" })
        assertTrue(history.none { it == "w1" })
        assertTrue(history.none { it == "w2" })
    }

    @Test
    fun removeDropsOnlyTheGivenWord() {
        val store = SearchHistoryStore(MemoryStore())
        store.add("a")
        store.add("b")
        store.add("c")
        assertEquals(listOf("c", "a"), store.remove("b"))
    }

    @Test
    fun clearEmptiesEverything() {
        val store = SearchHistoryStore(MemoryStore())
        store.add("a")
        store.add("b")
        assertTrue(store.clear().isEmpty())
        assertTrue(store.read().isEmpty())
    }

    @Test
    fun malformedJsonFallsBackToEmpty() {
        val memory = MemoryStore()
        memory.putString("search_history_v1", "{not json")
        assertTrue(SearchHistoryStore(memory).read().isEmpty())
    }

    @Test
    fun blankEntriesAreFilteredOnRead() {
        val memory = MemoryStore()
        memory.putString("search_history_v1", """["a","","b","  "]""")
        assertEquals(listOf("a", "b"), SearchHistoryStore(memory).read())
    }

    @Test
    fun readCapsSizeWhenStoredDataIsTooLong() {
        val memory = MemoryStore()
        val tooMany = (1..SearchHistoryStore.MAX_SIZE + 5).joinToString(",") { "\"w$it\"" }
        memory.putString("search_history_v1", "[$tooMany]")
        assertEquals(SearchHistoryStore.MAX_SIZE, SearchHistoryStore(memory).read().size)
    }
}
