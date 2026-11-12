package top.cyixlq.cymusic.data.repository

import com.google.gson.reflect.TypeToken
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.utils.GsonUtil

/**
 * 歌单分类标签的选择记忆（本地持久化）。
 *
 * 按「平台 + 排序」分开保存：切到别的平台或别的页签时不该串用标签，
 * 标签 ID 本身也是平台私有格式。只存 [PlaylistTag.id] 与 [PlaylistTag.name]，
 * 足够恢复页签文字「最新-运动」和下一次的列表筛选，不依赖标签列表接口。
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

    fun read(platform: Platform, sort: PlaylistSort): PlaylistTag? = read()[keyOf(platform, sort)]

    /** [tag] 为 null 表示回到「全部」，要清掉这条记录，否则重启后又会筛回去。 */
    fun put(platform: Platform, sort: PlaylistSort, tag: PlaylistTag?) {
        val current = read().toMutableMap()
        val key = keyOf(platform, sort)
        if (tag == null) current.remove(key) else current[key] = tag
        store.putString(KEY, GsonUtil.toJson(current))
    }

    private fun keyOf(platform: Platform, sort: PlaylistSort): String = "${platform.id}:${sort.name}"

    companion object {
        private const val KEY = "playlist_tag_v1"
    }
}
