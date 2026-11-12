package top.cyixlq.cymusic.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistTag

/**
 * 歌单标签选择的持久化。
 *
 * 覆盖回归点：重启后要恢复「最新-跑步」（不能回到「最新」）、选回「全部」要清掉记录、
 * 平台与排序互不串用、坏数据按空处理。
 */
class PlaylistTagStoreTest {

    private class MemoryStore : StringStore {
        val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
    }

    private val running = PlaylistTag(id = "366-10000", name = "跑步", group = "场景")
    private val hot = PlaylistTag(id = "393-10000", name = "流行", group = "曲风流派")

    @Test
    fun remembersSelectionPerPlatformAndSort() {
        val store = PlaylistTagStore(MemoryStore())
        store.put(Platform.KW, PlaylistSort.NEW, running)

        assertEquals(running, store.read(Platform.KW, PlaylistSort.NEW))
        assertNull(store.read(Platform.KW, PlaylistSort.HOT))
        assertNull(store.read(Platform.TX, PlaylistSort.NEW))
    }

    @Test
    fun selectingAllClearsTheRecord() {
        val store = PlaylistTagStore(MemoryStore())
        store.put(Platform.KW, PlaylistSort.NEW, running)
        store.put(Platform.KW, PlaylistSort.NEW, null)

        assertNull(store.read(Platform.KW, PlaylistSort.NEW))
    }

    @Test
    fun differentSortsKeepTheirOwnTags() {
        val store = PlaylistTagStore(MemoryStore())
        store.put(Platform.KW, PlaylistSort.NEW, running)
        store.put(Platform.KW, PlaylistSort.HOT, hot)

        assertEquals(running, store.read(Platform.KW, PlaylistSort.NEW))
        assertEquals(hot, store.read(Platform.KW, PlaylistSort.HOT))
    }

    @Test
    fun corruptDataIsTreatedAsEmpty() {
        val memory = MemoryStore().apply { map["playlist_tag_v1"] = "{not json" }
        assertNull(PlaylistTagStore(memory).read(Platform.KW, PlaylistSort.NEW))
    }

    @Test
    fun survivesNewInstance() {
        val memory = MemoryStore()
        PlaylistTagStore(memory).put(Platform.KW, PlaylistSort.NEW, running)
        // 新实例模拟进程重启后重新读取。
        assertEquals(running, PlaylistTagStore(memory).read(Platform.KW, PlaylistSort.NEW))
    }
}
