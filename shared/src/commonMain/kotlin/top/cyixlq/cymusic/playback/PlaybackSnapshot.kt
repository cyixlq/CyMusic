package top.cyixlq.cymusic.playback

import com.google.gson.annotations.SerializedName
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.utils.GsonUtil

/**
 * 播放快照的一首歌（队列里的一条）。
 *
 * 与 [top.cyixlq.cymusic.model.bean.Song] 的区别：只留恢复队列必需的可序列化字段，
 * 不依赖任何平台类型（`Platform` / `Quality` 都退化成 id 字符串）。
 *
 * `@SerializedName` 一个都不能少：release 下 R8 会重命名字段，
 * 缺注解会让老用户设备上的快照在升级后解析成空对象。
 */
data class PersistedSong(
    @SerializedName(value = "platform")
    val platform: String = "",
    @SerializedName(value = "id")
    val id: String = "",
    @SerializedName(value = "quality")
    val quality: String = "",
    @SerializedName(value = "name")
    val name: String = "",
    @SerializedName(value = "artist")
    val artist: String = "",
    @SerializedName(value = "cover")
    val cover: String = "",
    @SerializedName(value = "availableQualities")
    val availableQualities: List<String> = emptyList(),
    @SerializedName(value = "extra")
    val extra: Map<String, String> = emptyMap(),
    @SerializedName(value = "localUri")
    val localUri: String = "",
)

/**
 * 上次播放的队列、进度与播放模式。
 *
 * `alternate = ["a"]` 这类短键名是更早版本的存储格式，必须原样保留——
 * 用户设备上已经存在用短键名写下的快照，删掉 `alternate` 就等于清空他们的播放进度。
 *
 * 属性名是 `mode`（共享层的通用叫法），但磁盘上的键名仍是 `repeatMode`，
 * 与旧实现保持一致；数值沿用 [PlayMode]（与 Media3 `Player.REPEAT_MODE_*` 数值相同），
 * 因此旧数据可以原样读取。
 */
data class PlaybackSnapshot(
    @SerializedName(value = "songs", alternate = ["a"])
    val songs: List<PersistedSong> = emptyList(),
    @SerializedName(value = "currentIndex", alternate = ["b"])
    val currentIndex: Int = 0,
    @SerializedName(value = "position", alternate = ["c"])
    val position: Long = 0L,
    /**
     * 上次的总时长（毫秒），0 表示未知。
     *
     * 存它是为了让 UI **在恢复瞬间**就能画出正确的进度比例与时长文字，
     * 而不是先显示 00:00、等引擎解析完再跳一下。旧快照没有这个字段，
     * 反序列化后是 0，UI 按「未知」处理即可。
     */
    @SerializedName(value = "duration", alternate = ["f"])
    val duration: Long = 0L,
    @SerializedName(value = "repeatMode", alternate = ["d"])
    val mode: Int = PlayMode.SEQUENTIAL_ORDER,
    @SerializedName(value = "shuffleEnabled", alternate = ["e"])
    val shuffleEnabled: Boolean = false,
)

/**
 * 播放快照的读写。
 *
 * 只负责序列化，不关心队列语义——这样 Android 与桌面共用同一份持久化格式，
 * 用户在两端的播放进度可以互认（同一台机器上）。
 */
class PlaybackSnapshotStore(
    private val store: StringStore,
    private val key: String = DEFAULT_KEY,
) {
    fun read(): PlaybackSnapshot? {
        val raw = store.getString(key)?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { GsonUtil.fromJson<PlaybackSnapshot>(raw) }.getOrNull()
    }

    fun write(snapshot: PlaybackSnapshot) {
        // 同步写：调用点都是「进程可能马上消失」的时刻（服务销毁、切歌、暂停），
        // 异步写在这些时刻会被进程退出吃掉，用户重启后回到上一首。
        store.putStringSync(key, GsonUtil.toJson(snapshot))
    }

    companion object {
        /** v2 起改键名，旧键 `playback_snapshot` 直接丢弃不做迁移（见 AGENTS.md）。 */
        const val DEFAULT_KEY = "playback_snapshot_v2"
    }
}
