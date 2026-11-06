package top.cyixlq.cymusic.platform.mg

import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.Comment
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.forceHttps
import top.cyixlq.cymusic.platform.formatCommentTime

/**
 * 音质映射（技术方案 4.4）：PQ→128k，HQ→320k，SQ→flac，ZQ/ZQ24→flac24bit。
 * 优先读 `rateFormats`，缺失时回退 `newRateFormats` 与 `audioFormats`。
 */
internal fun mgQualitiesOf(vararg groups: List<MgFormat>): List<Quality> {
    val found = mutableSetOf<Quality>()
    groups.filter { it.isNotEmpty() }.forEach { formats ->
        formats.forEach { format ->
            when (format.formatType?.uppercase()) {
                "PQ" -> if (hasSize(format)) found += Quality.K128
                "HQ" -> if (hasSize(format)) found += Quality.K320
                "SQ" -> if (hasSize(format)) found += Quality.FLAC
                "ZQ", "ZQ24" -> if (hasSize(format) || format.androidSize != null) found += Quality.FLAC24
            }
        }
    }
    return Quality.entries.filter { it in found }
}

/** 咪咕部分音质只给 `isize`/`asize`（无损与 24bit 没有 `size`），任一大 0 即视为可用。 */
private fun hasSize(format: MgFormat): Boolean =
    (format.size?.toLongOrNull() ?: 0L) > 0L ||
        (format.isize?.toLongOrNull() ?: 0L) > 0L ||
        (format.asize?.toLongOrNull() ?: 0L) > 0L

/** 咪咕封面返回相对路径（`/data/oss/...`）或 `//host`，统一补成 https。 */
internal fun mgCover(raw: String?): String? {
    val url = raw?.takeIf { it.isNotBlank() } ?: return null
    return when {
        url.startsWith("http://") || url.startsWith("https://") -> url.forceHttps()
        url.startsWith("//") -> "https:$url"
        url.startsWith("/") -> "https://d.musicapp.migu.cn$url"
        else -> url
    }
}

internal fun List<MgImgItem>.bestImg(): String? =
    firstOrNull { it.imgSizeType == "02" }?.img ?: firstOrNull()?.img

/**
 * 时长：`duration` 为秒；榜单接口只给 `length`（毫秒）。
 */
private fun mgDurationSeconds(duration: Int?, length: String?): Long {
    if (duration != null && duration > 0) return duration.toLong() * 1000
    val millis = length?.toLongOrNull() ?: 0L
    return millis
}

internal fun MgSong.toSong(): Song = Song(
    platform = Platform.MG,
    // 搜索接口的歌曲 ID 在 `id`，歌单接口在 `songId`；评论与歌词接口都要求这个数字 ID。
    id = (songId ?: id ?: copyrightId).orEmpty(),
    name = name ?: songName.orEmpty(),
    artist = singers.mapNotNull { it.name }.joinToString("、").ifBlank {
        singerList.mapNotNull { it.name }.joinToString("、")
    },
    album = albums.firstOrNull()?.name?.takeIf { it.isNotBlank() } ?: album?.takeIf { it.isNotBlank() },
    duration = mgDurationSeconds(duration, length),
    cover = mgCover(imgItems.bestImg() ?: albumImgs.bestImg() ?: img3 ?: img2 ?: img1),
    availableQualities = mgQualitiesOf(rateFormats, newRateFormats, audioFormats),
    // 咪咕播放地址需要 copyrightId 换歌曲 ID（技术方案 4.2）；lrcUrl 供歌词直接取用。
    extra = buildMap {
        copyrightId?.takeIf { it.isNotBlank() }?.let { put("copyrightId", it) }
        // 搜索接口只给 lyricUrl，歌单/榜单接口给 lrcUrl；两者内容都是标准 LRC。
        (lrcUrl ?: lyricUrl)?.takeIf { it.isNotBlank() }?.let { put("lrcUrl", it) }
    },
)

internal fun MgColumnSong.toSong(): Song = Song(
    platform = Platform.MG,
    id = songId.orEmpty(),
    name = songName.orEmpty(),
    artist = singer.orEmpty(),
    album = album?.takeIf { it.isNotBlank() },
    duration = mgDurationSeconds(duration, length),
    cover = mgCover(albumImgs.bestImg()),
    availableQualities = mgQualitiesOf(rateFormats, newRateFormats),
    extra = buildMap {
        copyrightId?.takeIf { it.isNotBlank() }?.let { put("copyrightId", it) }
        // 搜索接口只给 lyricUrl，歌单/榜单接口给 lrcUrl；两者内容都是标准 LRC。
        (lrcUrl ?: lyricUrl)?.takeIf { it.isNotBlank() }?.let { put("lrcUrl", it) }
    },
)

internal fun MgPlazaItem.toSummary(): PlaylistSummary? {
    val id = actionUrl?.substringAfter("id=", "")?.substringBefore("&")?.takeIf { it.isNotBlank() } ?: return null
    return PlaylistSummary(
        platform = Platform.MG,
        id = id,
        name = title.orEmpty(),
        cover = mgCover(imageUrl),
        author = subTitle.orEmpty(),
        playCount = 0L,
        favoriteCount = null,
        songCount = 0,
        description = null,
    )
}

internal fun MgPlaylistInfo.toSummary(id: String, songCount: Int): PlaylistSummary = PlaylistSummary(
    platform = Platform.MG,
    id = id,
    name = title,
    cover = mgCover(imgItem?.img),
    author = ownerName.orEmpty(),
    playCount = opNumItem?.playNum ?: 0L,
    favoriteCount = null,
    songCount = songCount,
    description = summary?.takeIf { it.isNotBlank() },
)

internal fun MgPlaylistSearchItem.toSummary(): PlaylistSummary = PlaylistSummary(
    platform = Platform.MG,
    id = id.orEmpty(),
    name = name.orEmpty(),
    cover = mgCover(cover),
    author = nickname.orEmpty(),
    playCount = playNum?.toLongOrNull() ?: 0L,
    favoriteCount = keepNum?.toLongOrNull(),
    songCount = musicNum?.toIntOrNull() ?: 0,
    description = summary?.takeIf { it.isNotBlank() },
)

internal fun MgRankItem.toBoard(group: String?): Board = Board(
    platform = Platform.MG,
    id = rankId.orEmpty(),
    name = rankName.orEmpty(),
    cover = mgCover(imageUrl),
    updateNote = null,
    group = group,
)

internal fun MgComment.toComment(nowSeconds: Long): Comment {
    val avatar = user?.middleIcon ?: user?.bigIcon ?: user?.smallIcon
    return Comment(
        id = commentId.orEmpty(),
        userName = user?.nickName.orEmpty(),
        content = (commentInfo ?: "").trim(),
        time = formatMgTime(commentTime, nowSeconds),
        avatarUrl = mgCover(avatar),
        likeCount = opNumItem?.thumbNum ?: 0,
        replies = replyComments.map { it.toComment(nowSeconds) },
    )
}

/**
 * 咪咕评论时间形如 `2024-12-25 13:20:11`；解析失败时原样返回，界面仍可展示。
 */
internal fun formatMgTime(raw: String?, nowSeconds: Long): String {
    if (raw.isNullOrBlank()) return ""
    return try {
        val pattern = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        val date = pattern.parse(raw) ?: return raw
        formatCommentTime((date.time / 1000).toString(), nowSeconds)
    } catch (_: Exception) {
        raw
    }
}
