package top.cyixlq.cymusic.platform.wy

import com.google.gson.annotations.SerializedName

data class WyPlaylistListResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("total") val total: Int? = null,
    @SerializedName("more") val more: Boolean? = null,
    @SerializedName("playlists") val playlists: List<WyPlaylistItem> = emptyList(),
)

/** 歌单分类（`weapi/playlist/catalogue`）。[categories] 是「分类 id → 分类名」映射。 */
data class WyCatalogueResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("categories") val categories: Map<String, String>? = null,
    @SerializedName("sub") val sub: List<WyCatalogueTag> = emptyList(),
)

data class WyCatalogueTag(
    @SerializedName("name") val name: String = "",
    @SerializedName("category") val category: Int = 0,
)

data class WyPlaylistItem(
    @SerializedName("id") val id: Long = 0,
    @SerializedName("name") val name: String = "",
    @SerializedName("coverImgUrl") val coverImgUrl: String? = null,
    @SerializedName("creator") val creator: WyUser? = null,
    @SerializedName("playCount") val playCount: Long? = null,
    @SerializedName("subscribedCount") val subscribedCount: Long? = null,
    @SerializedName("trackCount") val trackCount: Int? = null,
    @SerializedName("description") val description: String? = null,
)

data class WyUser(
    @SerializedName("nickname") val nickname: String = "",
    @SerializedName("avatarUrl") val avatarUrl: String? = null,
)

data class WyPlaylistDetailResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("playlist") val playlist: WyPlaylistDetail? = null,
    @SerializedName("privileges") val privileges: List<WyPrivilege> = emptyList(),
)

data class WyPlaylistDetail(
    @SerializedName("id") val id: Long = 0,
    @SerializedName("name") val name: String = "",
    @SerializedName("coverImgUrl") val coverImgUrl: String? = null,
    @SerializedName("creator") val creator: WyUser? = null,
    @SerializedName("playCount") val playCount: Long? = null,
    @SerializedName("subscribedCount") val subscribedCount: Long? = null,
    @SerializedName("trackCount") val trackCount: Int? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("tracks") val tracks: List<WyTrack> = emptyList(),
    @SerializedName("trackIds") val trackIds: List<WyTrackId> = emptyList(),
)

data class WyTrackId(@SerializedName("id") val id: Long = 0)

data class WyTrack(
    @SerializedName("id") val id: Long = 0,
    @SerializedName("name") val name: String = "",
    @SerializedName("dt") val dt: Long? = null,
    @SerializedName("ar") val ar: List<WyArtist> = emptyList(),
    @SerializedName("al") val al: WyAlbum? = null,
    @SerializedName("h") val h: WyFile? = null,
    @SerializedName("m") val m: WyFile? = null,
    @SerializedName("l") val l: WyFile? = null,
    @SerializedName("sq") val sq: WyFile? = null,
    @SerializedName("hr") val hr: WyFile? = null,
    @SerializedName("privilege") val privilege: WyPrivilege? = null,
)

data class WyArtist(@SerializedName("name") val name: String = "")

data class WyAlbum(
    @SerializedName("id") val id: Long = 0,
    @SerializedName("name") val name: String = "",
    @SerializedName("picUrl") val picUrl: String? = null,
)

data class WyFile(@SerializedName("size") val size: Long? = null, @SerializedName("br") val br: Int? = null)

data class WyPrivilege(
    @SerializedName("id") val id: Long = 0,
    @SerializedName("maxbr") val maxbr: Int? = null,
    @SerializedName("maxBrLevel") val maxBrLevel: String? = null,
    @SerializedName("pl") val pl: Int? = null,
    @SerializedName("st") val st: Int? = null,
)

data class WySongDetailResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("songs") val songs: List<WyTrack> = emptyList(),
    @SerializedName("privileges") val privileges: List<WyPrivilege> = emptyList(),
)

data class WySearchResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("result") val result: WySearchResult? = null,
)

data class WySearchResult(
    @SerializedName("songCount") val songCount: Int? = null,
    @SerializedName("songs") val songs: List<WyTrack> = emptyList(),
)

data class WyToplistResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("list") val list: List<WyToplistItem> = emptyList(),
)

data class WyToplistItem(
    @SerializedName("id") val id: Long = 0,
    @SerializedName("name") val name: String = "",
    @SerializedName("coverImgUrl") val coverImgUrl: String? = null,
    @SerializedName("updateFrequency") val updateFrequency: String? = null,
    @SerializedName("description") val description: String? = null,
)

data class WyLyricResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("lrc") val lrc: WyLyricLine? = null,
    @SerializedName("tlyric") val tlyric: WyLyricLine? = null,
    @SerializedName("klyric") val klyric: WyLyricLine? = null,
)

data class WyLyricLine(@SerializedName("lyric") val lyric: String? = null)

data class WyCommentResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("total") val total: Int? = null,
    @SerializedName("more") val more: Boolean? = null,
    @SerializedName("hotComments") val hotComments: List<WyComment> = emptyList(),
    @SerializedName("comments") val comments: List<WyComment> = emptyList(),
)

data class WyComment(
    @SerializedName("commentId") val commentId: Long = 0,
    @SerializedName("content") val content: String? = null,
    @SerializedName("time") val time: Long? = null,
    @SerializedName("likedCount") val likedCount: Int? = null,
    @SerializedName("user") val user: WyCommentUser? = null,
    @SerializedName("beReplied") val beReplied: List<WyReplied> = emptyList(),
)

data class WyCommentUser(
    @SerializedName("nickname") val nickname: String = "",
    @SerializedName("avatarUrl") val avatarUrl: String? = null,
)

data class WyReplied(
    @SerializedName("content") val content: String? = null,
    @SerializedName("user") val user: WyCommentUser? = null,
)

/** 歌单搜索响应（`cloudsearch` 的 `type=1000`）。 */
data class WySearchPlaylistResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("result") val result: WySearchPlaylistResult? = null,
)

data class WySearchPlaylistResult(
    @SerializedName("playlistCount") val playlistCount: Int? = null,
    @SerializedName("playlists") val playlists: List<WyPlaylistItem> = emptyList(),
)

/** 搜索联想（`api/search/suggest/web`）。 */
data class WySuggestResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("result") val result: WySuggestResult? = null,
)

data class WySuggestResult(
    @SerializedName("order") val order: List<String> = emptyList(),
    @SerializedName("songs") val songs: List<WySuggestItem> = emptyList(),
    @SerializedName("artists") val artists: List<WySuggestItem> = emptyList(),
    @SerializedName("albums") val albums: List<WySuggestItem> = emptyList(),
)

data class WySuggestItem(
    @SerializedName("name") val name: String? = null,
    @SerializedName("artist") val artist: WySuggestArtist? = null,
)

data class WySuggestArtist(@SerializedName("name") val name: String? = null)
