package top.cyixlq.cymusic.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.utils.GsonUtil

private class MemoryStore : StringStore {
    private val map = HashMap<String, String>()
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) { map[key] = value }
}

class PlaybackSnapshotTest {

    private fun sampleSong(id: String = "1") = PersistedSong(
        platform = "kw",
        id = id,
        quality = "320k",
        name = "歌$id",
        artist = "歌手",
        cover = "https://x/cover.jpg",
        availableQualities = listOf("320k", "128k"),
        extra = mapOf("rid" to "123"),
        // 与现有实现一致：无本地文件时存空串而不是 null（旧快照里也是这么写的）。
        localUri = "",
    )

    @Test
    fun roundTripsThroughStore() {
        val store = PlaybackSnapshotStore(MemoryStore())
        val original = PlaybackSnapshot(
            songs = listOf(sampleSong("1"), sampleSong("2")),
            currentIndex = 1,
            position = 45_000L,
            mode = 2,
            shuffleEnabled = false,
        )
        store.write(original)
        val restored = store.read()
        assertEquals(original, restored)
    }

    @Test
    fun returnsNullWhenAbsent() {
        assertNull(PlaybackSnapshotStore(MemoryStore()).read())
    }

    @Test
    fun returnsNullOnCorruptJson() {
        val raw = MemoryStore().apply { putString("playback_snapshot_v2", "{not json") }
        assertNull(PlaybackSnapshotStore(raw).read())
    }

    @Test
    fun emptySongsRoundTrips() {
        val store = PlaybackSnapshotStore(MemoryStore())
        store.write(
            PlaybackSnapshot(songs = emptyList(), currentIndex = 0, position = 0L, mode = 0),
        )
        assertEquals(emptyList(), store.read()?.songs)
    }

    /**
     * 历史格式兼容：旧版本用短键名（a/b/c/d/e）存快照。
     *
     * 用户设备上已存在的快照必须还能解析出来——`alternate` 一旦丢掉，
     * 升级后所有老用户的「上次播放队列」都会静默清空。
     */
    @Test
    fun readsLegacyShortKeys() {
        val raw = MemoryStore().apply {
            putString(
                "playback_snapshot_v2",
                """{"a":[{"platform":"kw","id":"9","quality":"128k","name":"旧歌","artist":"旧歌手","cover":"","availableQualities":[],"extra":{},"localUri":""}],"b":0,"c":1234,"d":1,"e":true}""",
            )
        }
        val snapshot = PlaybackSnapshotStore(raw).read()
        assertEquals(1, snapshot?.songs?.size)
        assertEquals("9", snapshot?.songs?.get(0)?.id)
        assertEquals(1234L, snapshot?.position)
        assertEquals(1, snapshot?.mode)
        assertEquals(true, snapshot?.shuffleEnabled)
    }

    /**
     * 线上字段名必须是 `repeatMode`（旧键名），不能跟着 Kotlin 属性名走。
     *
     * 属性叫 `mode` 是为了和 shared 的播放模式语义一致，但磁盘上的键名一旦变了，
     * 老快照里的播放模式就丢了。这里直接断言序列化结果，防止有人「顺手」改注解。
     */
    @Test
    fun serializesModeAsLegacyRepeatModeKey() {
        val json = GsonUtil.toJson(
            PlaybackSnapshot(songs = emptyList(), currentIndex = 0, position = 0L, mode = 2),
        )
        assertEquals(true, json.contains("\"repeatMode\":2"), "unexpected json: $json")
        assertEquals(false, json.contains("\"mode\":"), "unexpected json: $json")
    }
}
