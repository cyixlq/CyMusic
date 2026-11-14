package top.cyixlq.cymusic.data.repository

import com.google.gson.reflect.TypeToken
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.utils.GsonUtil

/**
 * 歌单分类标签的选择记忆（本地持久化）。
 *
 * 按平台分开保存：标签 ID 是平台私有格式，切平台不能沿用。
 * 不再按排序分开——标签筛出来的是独立的分类歌单，与本页签的「最新 / 最热」无关，
 * 同一个平台只记一个分类就够了。只存 [PlaylistTag.id] 与 [PlaylistTag.name]，
 * 足够恢复页签文字与下一次的列表筛选，不依赖标签列表接口。
 */
class PlaylistTagStore(
    private val store: StringStore,
) {

    fun read(): Map<String, PlaylistTag> {
        val raw = store.getString(KEY)?.takeIf { it.isNotBlank() } ?: return emptyMap()
        return runCatching {
            GsonUtil.getGson().fromJson<Map<String, PlaylistTag>>(
                raw,
                object : TypeToken<Map<String, PlaylistTag>>() {}.type,
            )
        }.getOrNull().orEmpty()
    }

    fun read(platform: Platform): PlaylistTag? {
        val all = read()
        all[platform.id]?.let { return it }
        // 旧版本按「平台:排序」分开存过；升级后并入平台一档，取任意一档即可。
        return PlaylistSort.entries.firstNotNullOfOrNull { all["${platform.id}:${it.name}"] }
    }

    /** [tag] 为 null 表示回到「全部」，要清掉这条记录，否则重启后又会筛回去。 */
    fun put(platform: Platform, tag: PlaylistTag?) {
        val current = read().toMutableMap()
        // 同时清掉旧版本留下的按排序分档的记录，避免升级后又被恢复回来。
        PlaylistSort.entries.forEach { current.remove("${platform.id}:${it.name}") }
        if (tag == null) current.remove(platform.id) else current[platform.id] = tag
        store.putString(KEY, GsonUtil.toJson(current))
    }

    companion object {
        private const val KEY = "playlist_tag_v1"
    }
}
