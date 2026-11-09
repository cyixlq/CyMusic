package top.cyixlq.cymusic.platform.tx

import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.Comment
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.HtmlText
import top.cyixlq.cymusic.platform.formatCommentTime
import top.cyixlq.cymusic.platform.forceHttps

internal const val TX_ALBUM_COVER_PREFIX = "https://y.gtimg.cn/music/photo_new/T002R500x500M000"
internal const val TX_SINGER_COVER_PREFIX = "https://y.gtimg.cn/music/photo_new/T001R500x500M000"

/**
 * QQ 音乐歌曲标识（技术方案 4.2）：`id` 用 `mid`，`extra` 保存播放地址解析需要的
 * `songId`（数字 ID）、`strMediaMid`、`albumMid`。
 */
internal fun txExtraOf(numericId: Long, mediaMid: String?, albumMid: String?): Map<String, String> =
    buildMap {
        if (numericId > 0L) put("songId", numericId.toString())
        mediaMid?.takeIf { it.isNotBlank() }?.let { put("strMediaMid", it) }
        albumMid?.takeIf { it.isNotBlank() }?.let { put("albumMid", it) }
    }

/**
 * 音质映射（技术方案 4.4）：按文件大小字段判定，大小为 0 或缺失视为不可用。
 */
internal fun txQualitiesOf(
    size128: Long?,
    size320: Long?,
    sizeFlac: Long?,
    sizeHires: Long?,
): List<Quality> {
    val found = mutableSetOf<Quality>()
    if ((size128 ?: 0L) > 0L) found += Quality.K128
    if ((size320 ?: 0L) > 0L) found += Quality.K320
    if ((sizeFlac ?: 0L) > 0L) found += Quality.FLAC
    if ((sizeHires ?: 0L) > 0L) found += Quality.FLAC24
    return Quality.entries.filter { it in found }
}

internal fun txCoverOf(albumMid: String?, albumName: String?, singerMid: String?): String? =
    when {
        !albumMid.isNullOrBlank() && albumName != "空" -> TX_ALBUM_COVER_PREFIX + albumMid + ".jpg"
        !singerMid.isNullOrBlank() -> TX_SINGER_COVER_PREFIX + singerMid + ".jpg"
        else -> null
    }

internal fun TxPlaylistBasic.toSummary(): PlaylistSummary = PlaylistSummary(
    platform = Platform.TX,
    id = tid.toString(),
    name = HtmlText.decode(title),
    cover = (cover?.mediumUrl ?: cover?.defaultUrl ?: cover?.smallUrl)?.forceHttps(),
    author = HtmlText.decode(creator?.nick),
    playCount = playCount ?: 0L,
    favoriteCount = null,
    songCount = song_cnt ?: 0,
    description = desc?.replace("<br>", "\n")?.let(HtmlText::decode)?.takeIf { it.isNotBlank() },
)

internal fun TxPlaylistDetail.toSummary(id: String): PlaylistSummary = PlaylistSummary(
    platform = Platform.TX,
    id = id,
    name = HtmlText.decode(dissname),
    cover = logo?.forceHttps(),
    author = HtmlText.decode(nickname),
    playCount = visitnum ?: 0L,
    favoriteCount = null,
    songCount = songlist.size,
    description = desc?.replace("<br>", "\n")?.let(HtmlText::decode)?.takeIf { it.isNotBlank() },
)

internal fun TxDissInfoData.toPlaylistDetail(): TxPlaylistDetail? {
    val info = dirinfo ?: return null
    return TxPlaylistDetail(
        dissname = info.title,
        logo = info.picurl,
        nickname = info.hostNick,
        visitnum = info.listennum,
        desc = info.desc,
        songlist = songlist,
    )
}

internal fun TxSong.toSong(): Song {
    val albumMid = album?.mid
    return Song(
        platform = Platform.TX,
        id = mid,
        name = HtmlText.decode(title.ifBlank { name }),
        artist = singer.joinToString("、") { HtmlText.decode(it.name) },
        album = album?.name?.let(HtmlText::decode)?.takeIf { it.isNotBlank() },
        duration = (interval?.toLong() ?: 0L) * 1000,
        cover = txCoverOf(albumMid, album?.name, singer.firstOrNull()?.mid),
        availableQualities = txQualitiesOf(
            file?.size128,
            file?.size320,
            file?.sizeFlac,
            file?.sizeHires,
        ),
        extra = txExtraOf(id, file?.mediaMid, albumMid),
    )
}

internal fun TxSearchItem.toSong(): Song = Song(
    platform = Platform.TX,
    id = songmid,
    name = HtmlText.decode(songname),
    artist = singer.joinToString("、") { HtmlText.decode(it.name) },
    album = albumname?.let(HtmlText::decode)?.takeIf { it.isNotBlank() },
    duration = (interval?.toLong() ?: 0L) * 1000,
    cover = txCoverOf(albummid, albumname, singer.firstOrNull()?.mid),
    availableQualities = txQualitiesOf(size128, size320, sizeFlac, null),
    extra = txExtraOf(songId, strMediaMid, albummid),
)

internal fun TxPlaylistSearchItem.toSummary(): PlaylistSummary = PlaylistSummary(
    platform = Platform.TX,
    id = dissid.toString(),
    // 搜索结果的歌单名带 HTML 实体（&#32; 空格、&#45; 连字符），必须解码后再展示。
    name = HtmlText.decode(dissname),
    cover = imgurl?.forceHttps(),
    author = HtmlText.decode(creator?.nick),
    playCount = listennum ?: 0L,
    favoriteCount = null,
    songCount = song_count ?: 0,
    description = introduction?.replace("<br>", "\n")?.let(HtmlText::decode)?.takeIf { it.isNotBlank() },
)

internal fun TxToplistItem.toBoard(): Board = Board(
    platform = Platform.TX,
    id = id.toString(),
    name = topTitle.removePrefix("巅峰榜·").let { if (it.endsWith("榜")) it else "${it}榜" },
    cover = picUrl?.forceHttps(),
    updateNote = null,
    group = "排行榜",
)

internal fun TxLatestComment.toComment(nowSeconds: Long): Comment = Comment(
    id = commentId,
    userName = rootNick?.removePrefix("@")?.removePrefix("+").orEmpty(),
    content = (rootContent ?: "").replace("\\n", "\n").trim(),
    time = formatCommentTime(time?.toString(), nowSeconds),
    avatarUrl = avatarUrl?.forceHttps(),
    likeCount = praiseNum ?: 0,
)

internal fun TxHotComment.toComment(nowSeconds: Long): Comment = Comment(
    id = cmId,
    userName = nick.orEmpty(),
    content = (content ?: "").trim(),
    time = formatCommentTime(pubTime?.toString(), nowSeconds),
    avatarUrl = avatarUrl?.forceHttps(),
    likeCount = praiseNum ?: 0,
)
