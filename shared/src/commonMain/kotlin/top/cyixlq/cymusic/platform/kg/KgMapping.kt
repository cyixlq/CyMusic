package top.cyixlq.cymusic.platform.kg

import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.Comment
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.forceHttps

/**
 * 酷狗歌曲标识（技术方案 4.2）：`songId` 用 `audio_id`，`extra` 保存各音质的 `hash`。
 *
 * 播放地址解析需要按音质选择对应 hash：`128k` 用 `hash`、`320k` 用 `hash_320`、
 * `flac` 用 `hash_flac`、`flac24bit` 用 `hash_high`。
 */
internal fun kgExtraOf(
    hash128: String?,
    hash320: String?,
    hashFlac: String?,
    hashHigh: String? = null,
): Map<String, String> = buildMap {
    hash128?.takeIf { it.isNotBlank() }?.let { put("hash", it) }
    hash320?.takeIf { it.isNotBlank() }?.let { put("hash_320", it) }
    hashFlac?.takeIf { it.isNotBlank() }?.let { put("hash_flac", it) }
    hashHigh?.takeIf { it.isNotBlank() }?.let { put("hash_high", it) }
}

/** 音质映射（技术方案 4.4）：各音质文件大小大于 0 即视为可用。 */
internal fun kgQualitiesOf(
    size128: Long?,
    size320: Long?,
    sizeFlac: Long?,
    sizeHigh: Long?,
): List<Quality> {
    val found = mutableSetOf<Quality>()
    if ((size128 ?: 0L) > 0L) found += Quality.K128
    if ((size320 ?: 0L) > 0L) found += Quality.K320
    if ((sizeFlac ?: 0L) > 0L) found += Quality.FLAC
    if ((sizeHigh ?: 0L) > 0L) found += Quality.FLAC24
    return Quality.entries.filter { it in found }
}

/**
 * 音质 → `extra` 中该音质 hash 的键（与对标 `kg/songList.js` 的 `_types[quality].hash` 对应）。
 * 插件按 `_types[quality].hash` 取值拼播放地址，缺失时会退化为 audio_id，导致 502。
 */
internal fun kgHashKeyOf(quality: Quality): String = when (quality) {
    Quality.K128 -> "hash"
    Quality.K320 -> "hash_320"
    Quality.FLAC -> "hash_flac"
    Quality.FLAC24 -> "hash_high"
}

/** 酷狗封面地址形如 `http://imge.kugou.com/stdmusic/{size}/...`，`{size}` 需替换为像素值。 */
internal fun kgCover(raw: String?, size: Int = 240): String? {
    val url = raw?.takeIf { it.isNotBlank() } ?: return null
    return url.replace("{size}", size.toString()).forceHttps()
}

/** `filename` 形如 `歌手 - 歌名`，拆成两个字段；拆不开时整串作为歌名。 */
internal fun kgSplitFileName(filename: String?): Pair<String, String> {
    val raw = filename?.trim().orEmpty()
    val index = raw.indexOf(" - ")
    if (index <= 0 || index + 3 >= raw.length) return "" to raw
    return raw.substring(0, index).trim() to raw.substring(index + 3).trim()
}

internal fun KgPlaylist.toSummary(): PlaylistSummary = PlaylistSummary(
    platform = Platform.KG,
    id = specialid?.toString().orEmpty(),
    name = specialname.orEmpty(),
    // 列表接口用 `img`，详情接口用 `imgurl`，两者都兼容。
    cover = kgCover(img ?: imgurl),
    author = (nickname ?: username).orEmpty(),
    playCount = playcount ?: 0L,
    favoriteCount = collectcount,
    songCount = songcount ?: 0,
    description = intro?.takeIf { it.isNotBlank() },
)

internal fun KgRank.toBoard(group: String?): Board = Board(
    platform = Platform.KG,
    id = rankid?.toString().orEmpty(),
    name = rankname.orEmpty(),
    cover = kgCover(album_img_9 ?: imgurl),
    updateNote = update_frequency?.takeIf { it.isNotBlank() },
    group = group,
)

internal fun KgPlistSong.toSong(): Song {
    val (artist, name) = kgSplitFileName(filename)
    return Song(
        platform = Platform.KG,
        id = audio_id?.toString().orEmpty(),
        name = name,
        artist = artist,
        album = null,
        duration = (duration?.toLong() ?: 0L) * 1000,
        // 歌单歌曲（web 接口）没有独立封面字段，用 `union_cover` 兜底；仍为空则由界面显示占位图。
        cover = kgCover(trans_param?.unionCover),
        availableQualities = kgQualitiesOf(filesize, size320, sqfilesize, null),
        extra = kgExtraOf(hash, hash320, sqhash),
    )
}

internal fun KgSpecialSong.toSong(): Song {
    val (artist, name) = kgSplitFileName(filename)
    return Song(
        platform = Platform.KG,
        id = (audio_id ?: album_audio_id)?.toString().orEmpty(),
        name = name,
        artist = artist,
        album = remark?.takeIf { it.isNotBlank() },
        duration = (duration?.toLong() ?: 0L) * 1000,
        cover = kgCover(trans_param?.unionCover),
        availableQualities = kgQualitiesOf(filesize, size320, sqfilesize, null),
        extra = kgExtraOf(hash, hash320, sqhash),
    )
}

internal fun KgRankSong.toSong(): Song {
    val (artist, name) = kgSplitFileName(filename)
    val displayArtist = authors.mapNotNull { it.name }.joinToString("、").ifBlank { artist }
    return Song(
        platform = Platform.KG,
        id = audio_id?.toString().orEmpty(),
        name = name.ifBlank { songname.orEmpty() },
        artist = displayArtist,
        album = remark?.takeIf { it.isNotBlank() },
        duration = (duration?.toLong() ?: 0L) * 1000,
        // 榜单接口的 `trans_obj` 只含排序字段，封面要取 `trans_param.union_cover`，
        // 再退化到 `album_sizable_cover`；否则整页歌曲都会落到默认占位图。
        // 注意空串不能当兜底命中，按非空白取第一个可用值。
        cover = kgCover(
            listOf(trans_param?.unionCover, trans_obj?.unionCover, albumSizableCover)
                .firstOrNull { !it.isNullOrBlank() },
        ),
        availableQualities = kgQualitiesOf(filesize, size320, sqfilesize, filesize_high),
        extra = kgExtraOf(hash, hash320, sqhash, hash_high),
    )
}

internal fun KgSearchSong.toSong(): Song {
    val artist = singerName.orEmpty()
    val name = songName.orEmpty()
    return Song(
        platform = Platform.KG,
        id = audioId?.toString().orEmpty(),
        name = name,
        artist = artist,
        album = albumName?.takeIf { it.isNotBlank() },
        duration = (duration?.toLong() ?: 0L) * 1000,
        cover = kgCover(image),
        availableQualities = kgQualitiesOf(fileSize, hqFileSize, sqFileSize, null),
        extra = kgExtraOf(fileHash, hqFileHash, sqFileHash),
    )
}

internal fun KgComment.toComment(nowSeconds: Long): Comment = Comment(
    id = id.orEmpty(),
    userName = user_name.orEmpty(),
    content = (content ?: "").trim(),
    time = kgCommentTime(addtime, nowSeconds),
    avatarUrl = kgCover(user_pic, 100),
    likeCount = like?.count ?: like?.likenum ?: 0,
    replies = replyList().map { it.toComment(nowSeconds) },
)

/** `replys` 可能是数组、`""` 或 null；只有数组才当作子评论列表。 */
internal fun KgComment.replyList(): List<KgComment> {
    val element = replys ?: return emptyList()
    if (!element.isJsonArray) return emptyList()
    return runCatching {
        element.asJsonArray.map { com.google.gson.Gson().fromJson(it, KgComment::class.java) }
    }.getOrDefault(emptyList())
}

/** 酷狗评论时间是 `yyyy-MM-dd HH:mm:ss` 字符串（本地时区）。 */
internal fun kgCommentTime(raw: String?, nowSeconds: Long): String {
    if (raw.isNullOrBlank()) return ""
    return try {
        val pattern = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        val date = pattern.parse(raw) ?: return raw
        top.cyixlq.cymusic.platform.formatCommentTime((date.time / 1000).toString(), nowSeconds)
    } catch (_: Exception) {
        raw
    }
}

/** 酷狗签名参数（对标 `kg/util.js` 的 `signatureParams`）。公开常量，不含凭据。 */
internal fun kgSignatureParams(params: String, body: String = ""): String {
    val keyParam = "OIlwieks28dk2k092lksi2UIkp"
    val sorted = params.split("&").sorted().joinToString("")
    return java.security.MessageDigest.getInstance("MD5")
        .digest("$keyParam$sorted$body$keyParam".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
