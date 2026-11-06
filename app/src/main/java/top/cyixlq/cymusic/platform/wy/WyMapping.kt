package top.cyixlq.cymusic.platform.wy

import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.Comment
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.formatCommentTimeMillis
import top.cyixlq.cymusic.platform.forceHttps

/** 画像封面：网易云返回 `http://`，改写为 https 以便在 targetSdk 36 下加载。 */
internal fun WyCover(url: String?): String? =
    url?.takeIf { it.isNotBlank() }?.forceHttps()

/**
 * 音质映射（技术方案 4.4）：`maxBrLevel == "hires"` 为 flac24bit，`maxbr` 决定其余三档。
 *
 * 与对标一致，等级是累加的：999000 同时包含 320k 与 128k；本函数直接返回完整集合。
 */
internal fun wyQualitiesOf(privilege: WyPrivilege?, track: WyTrack? = null): List<Quality> {
    val found = mutableSetOf<Quality>()
    if (privilege != null) {
        if (privilege.maxBrLevel == "hires") found += Quality.FLAC24
        when (privilege.maxbr) {
            in 999_000..Int.MAX_VALUE -> {
                found += Quality.FLAC
                found += Quality.K320
                found += Quality.K128
            }
            in 320_000 until 999_000 -> {
                found += Quality.K320
                found += Quality.K128
            }
            in 1 until 320_000 -> found += Quality.K128
        }
    }
    // 没有 privilege 或缺少 maxbr（歌单详情的 privileges 在响应顶层、未嵌入歌曲）时按文件大小回退。
    if ((privilege == null || privilege.maxbr == null) && track != null) {
        if (track.sq != null) found += Quality.FLAC
        if (track.h != null) found += Quality.K320
        if (track.l != null || track.m != null) found += Quality.K128
    }
    return Quality.entries.filter { it in found }
}

internal fun WyPlaylistItem.toSummary(): PlaylistSummary = PlaylistSummary(
    platform = Platform.WY,
    id = id.toString(),
    name = name,
    cover = WyCover(coverImgUrl),
    author = creator?.nickname.orEmpty(),
    playCount = playCount ?: 0L,
    favoriteCount = subscribedCount,
    songCount = trackCount ?: 0,
    description = description?.takeIf { it.isNotBlank() },
)

internal fun WyPlaylistDetail.toSummary(): PlaylistSummary = PlaylistSummary(
    platform = Platform.WY,
    id = id.toString(),
    name = name,
    cover = WyCover(coverImgUrl),
    author = creator?.nickname.orEmpty(),
    playCount = playCount ?: 0L,
    favoriteCount = subscribedCount,
    songCount = trackCount ?: tracks.size,
    description = description?.takeIf { it.isNotBlank() },
)

/**
 * 歌曲映射。`extra` 留空：wy 播放地址只依赖歌曲 ID（技术方案 4.2）。
 *
 * 时长字段 `dt` 为毫秒；搜索结果的部分结构缺失 `dt` 时返回 0，界面按未知处理。
 */
internal fun WyTrack.toSong(privilege: WyPrivilege? = this.privilege): Song = Song(
    platform = Platform.WY,
    id = id.toString(),
    name = name,
    artist = ar.joinToString("、") { it.name },
    album = al?.name?.takeIf { it.isNotBlank() },
    duration = dt ?: 0L,
    cover = WyCover(al?.picUrl),
    availableQualities = wyQualitiesOf(privilege, this),
)

internal fun WyToplistItem.toBoard(): Board = Board(
    platform = Platform.WY,
    id = id.toString(),
    name = name,
    cover = WyCover(coverImgUrl),
    updateNote = updateFrequency?.takeIf { it.isNotBlank() },
    group = GROUP_TOP,
)

internal fun WyComment.toComment(nowSeconds: Long): Comment {
    val replied = beReplied.firstOrNull()
    // 与对标一致：被回复的评论作为根节点，原评论挂在 replies 里，便于界面展示对话。
    val text = replied?.content ?: content
    val user = replied?.user ?: user
    return Comment(
        id = commentId.toString(),
        userName = user?.nickname.orEmpty(),
        content = (text ?: "").trim(),
        time = formatCommentTimeMillis(time, nowSeconds),
        avatarUrl = WyCover(user?.avatarUrl),
        likeCount = if (replied == null) likedCount ?: 0 else 0,
        replies = if (replied != null && content != null) {
            listOf(
                Comment(
                    id = "$commentId-root",
                    userName = this.user?.nickname.orEmpty(),
                    content = content.trim(),
                    time = "",
                    avatarUrl = WyCover(this.user?.avatarUrl),
                    likeCount = 0,
                ),
            )
        } else {
            emptyList()
        },
    )
}

private const val GROUP_TOP = "排行榜"
