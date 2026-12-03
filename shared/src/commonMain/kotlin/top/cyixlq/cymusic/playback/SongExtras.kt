package top.cyixlq.cymusic.playback

import top.cyixlq.cymusic.model.bean.PlayListItemInfo
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.GsonUtil

/**
 * `Song` ↔ 引擎条目 `extras` 的编解码。
 *
 * 存在的理由：引擎层（[PlayerEngine]）不该知道业务实体 `Song` 的存在，它只保证
 * [PlayerEngine.Item.extras] 原样透传（Media3 存进 `MediaMetadata.extras`，VLCJ 直接持有 map）。
 * 于是「业务字段怎么塞、怎么取」这条契约落在编排层，必须是**一对严格对称的纯函数**：
 * 少写一个 key，队列里的歌在反解后就丢字段（最典型的是 `extra` 丢了 → 换源/重试拿到空参数）。
 *
 * 这是**唯一**一份 extras 编解码：Android 侧原来的私有实现在阶段 5 Task 4 已删除，
 * 现在两端（以及快照恢复）都走这里。改 key 会让已存在的 `MediaItem` 与快照解析不出歌曲。
 *
 * 刻意不编码的字段：`album` 与 `duration` 不在 extras schema 里，反解后固定为
 * `null` / `0`。它们只影响展示（队列条目不显示专辑与时长），不影响播放与快照恢复。
 */
private const val EXTRA_PLATFORM = "top.cyixlq.cymusic.extra.PLATFORM"
private const val EXTRA_SONG_ID = "top.cyixlq.cymusic.extra.SONG_ID"
private const val EXTRA_QUALITY = "top.cyixlq.cymusic.extra.QUALITY"
private const val EXTRA_NAME = "top.cyixlq.cymusic.extra.NAME"
private const val EXTRA_ARTIST = "top.cyixlq.cymusic.extra.ARTIST"
private const val EXTRA_COVER = "top.cyixlq.cymusic.extra.COVER"
private const val EXTRA_AVAILABLE_QUALITIES = "top.cyixlq.cymusic.extra.AVAILABLE_QUALITIES"
private const val EXTRA_PLATFORM_EXTRA = "top.cyixlq.cymusic.extra.PLATFORM_EXTRA"
private const val EXTRA_LOCAL_URI = "top.cyixlq.cymusic.extra.LOCAL_URI"

/**
 * `Song` → 引擎条目的 extras。与 [toPlayListItemInfo] 严格对称。
 *
 * 公开而不是 `internal`：Android 侧要反解 `MediaItem`（失败降级时读当前曲目的音质），
 * 跨模块读 `internal` 是不行的。两条解码路径共用这一份，才能保证同一条 `MediaItem`
 * 在两端解析结果一致。
 */
fun Song.toExtras(quality: Quality): Map<String, String> = buildMap {
    put(EXTRA_PLATFORM, platform.id)
    put(EXTRA_SONG_ID, id)
    put(EXTRA_QUALITY, quality.id)
    put(EXTRA_NAME, name)
    put(EXTRA_ARTIST, artist)
    // 可空字段统一落成空串：Media3 的 Bundle 里区分「没有 key」与「空串」没有价值，
    // 反解时按空串视为 null（见 [toPlayListItemInfo]）。
    put(EXTRA_COVER, cover.orEmpty())
    put(EXTRA_AVAILABLE_QUALITIES, GsonUtil.toJson(availableQualities.map { it.id }))
    put(EXTRA_PLATFORM_EXTRA, GsonUtil.toJson(extra))
    put(EXTRA_LOCAL_URI, localUri.orEmpty())
}

/**
 * extras → [PlayListItemInfo]。字段缺失时返回 null，不构造半成品。
 *
 * 判空只针对「没有就播不了」的两个字段：平台（决定走哪个音源解析地址）与歌曲 ID。
 * 其余字段缺失时按空值处理——展示信息不全总比整条队列项凭空消失要好。
 *
 * @param mediaId 引擎条目的 `key`，原样作为 [PlayListItemInfo.key]（UI 列表的唯一键）。
 */
fun Map<String, String>.toPlayListItemInfo(mediaId: String): PlayListItemInfo? {
    val platformId = this[EXTRA_PLATFORM] ?: return null
    val platform = Platform.entries.firstOrNull { it.id == platformId } ?: return null
    val songId = this[EXTRA_SONG_ID] ?: return null
    val song = Song(
        platform = platform,
        id = songId,
        name = this[EXTRA_NAME].orEmpty(),
        artist = this[EXTRA_ARTIST].orEmpty(),
        album = null,
        duration = 0L,
        cover = this[EXTRA_COVER]?.takeIf { it.isNotBlank() },
        availableQualities = this[EXTRA_AVAILABLE_QUALITIES].qualitiesOf(),
        extra = this[EXTRA_PLATFORM_EXTRA].extraOf(),
        localUri = this[EXTRA_LOCAL_URI]?.takeIf { it.isNotBlank() },
    )
    return PlayListItemInfo(
        key = mediaId,
        song = song,
        quality = this[EXTRA_QUALITY],
    )
}

/** JSON 里的音质 id 列表 → 枚举；无法识别的 id 丢弃（平台可能新增档位）。 */
private fun String?.qualitiesOf(): List<Quality> {
    if (isNullOrBlank()) return emptyList()
    val ids = GsonUtil.fromJsonByToken<List<String>>(this).orEmpty()
    return ids.mapNotNull { id -> Quality.entries.firstOrNull { it.id == id } }
}

/** JSON 里的平台附加字段 → map；解析失败按空处理（老数据可能没有这个 key）。 */
private fun String?.extraOf(): Map<String, String> {
    if (isNullOrBlank()) return emptyMap()
    return GsonUtil.fromJsonByToken<Map<String, String>>(this).orEmpty()
}
