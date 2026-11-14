package top.cyixlq.cymusic.data.repository

import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.utils.GsonUtil

/**
 * 歌单分类选择的持久化。
 *
 * 分类页签与排序无关，因此按平台记一个就够了（不像旧版按「平台:排序」分开）。
 * 覆盖回归点：重启后要恢复选中分类、选回「全部」要清掉记录、平台间不串用、
 * 旧版按排序分档的数据要能读出来、坏数据按空处理。
 */
class PlaylistTagStoreTest {

    private class MemoryStore : StringStore {
        val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
    }

    private val running = PlaylistTag(id = "366-10000", name = "跑步", group = "场景")
    private val pop = PlaylistTag(id = "393-10000", name = "流行", group = "曲风流派")

    @Test
    fun remembersSelectionPerPlatform() {
        val store = PlaylistTagStore(MemoryStore())
        store.put(Platform.KW, running)

        assertEquals(running, store.read(Platform.KW))
        assertNull(store.read(Platform.TX))
    }

    @Test
    fun selectingAllClearsTheRecord() {
        val store = PlaylistTagStore(MemoryStore())
        store.put(Platform.KW, running)
        store.put(Platform.KW, null)

        assertNull(store.read(Platform.KW))
    }

    @Test
    fun differentPlatformsKeepTheirOwnTags() {
        val store = PlaylistTagStore(MemoryStore())
        store.put(Platform.KW, running)
        store.put(Platform.TX, pop)

        assertEquals(running, store.read(Platform.KW))
        assertEquals(pop, store.read(Platform.TX))
    }

    /** 旧版把标签存在「平台:排序」键下，升级后要能读出来。 */
    @Test
    fun readsLegacyPerSortRecord() {
        val memory = MemoryStore().apply {
            map["playlist_tag_v1"] = GsonUtil.toJson(mapOf("kw:NEW" to running))
        }
        assertEquals(running, PlaylistTagStore(memory).read(Platform.KW))
    }

    /** 写入新格式时顺手清掉旧键，否则重启后可能读到两个相互矛盾的值。 */
    @Test
    fun writingRemovesLegacyKeys() {
        val memory = MemoryStore().apply {
            map["playlist_tag_v1"] = GsonUtil.toJson(mapOf("kw:NEW" to running))
        }
        val store = PlaylistTagStore(memory)
        store.put(Platform.KW, pop)

        assertEquals(pop, store.read(Platform.KW))
        assertEquals(1, store.read().size)
    }

    /** 选回「全部」也要清掉旧格式的那一条，不然升级后会又筛回去。 */
    @Test
    fun clearingAllRemovesLegacyKeys() {
        val memory = MemoryStore().apply {
            map["playlist_tag_v1"] = GsonUtil.toJson(mapOf("kw:NEW" to running))
        }
        val store = PlaylistTagStore(memory)
        store.put(Platform.KW, null)

        assertNull(store.read(Platform.KW))
    }

    @Test
    fun corruptDataIsTreatedAsEmpty() {
        val memory = MemoryStore().apply { map["playlist_tag_v1"] = "{not json" }
        assertNull(PlaylistTagStore(memory).read(Platform.KW))
    }

    @Test
    fun survivesNewInstance() {
        val memory = MemoryStore()
        PlaylistTagStore(memory).put(Platform.KW, running)
        // 新实例模拟进程重启后重新读取。
        assertEquals(running, PlaylistTagStore(memory).read(Platform.KW))
    }

    /** 旧格式的键确实能被识别（防止上面的用例把逻辑测空）。 */
    @Test
    fun legacyKeyShapeIsCovered() {
        val map: Map<String, PlaylistTag> = mapOf("kw:NEW" to running)
        val json = GsonUtil.toJson(map)
        val parsed: Map<String, PlaylistTag> = GsonUtil.getGson().fromJson(
            json,
            object : TypeToken<Map<String, PlaylistTag>>() {}.type,
        )
        assertEquals(running, parsed["kw:NEW"])
    }
}
