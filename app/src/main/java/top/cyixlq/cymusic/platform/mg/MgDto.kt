package top.cyixlq.cymusic.platform.mg

import com.google.gson.annotations.SerializedName

/** 歌单广场（`getMusicData.do`）：嵌套的 `contentItemList` → `itemList`。 */
data class MgPlazaResponse(
    @SerializedName("code") val code: String? = null,
    @SerializedName("info") val info: String? = null,
    @SerializedName("data") val data: MgPlazaData? = null,
)

data class MgPlazaData(@SerializedName("contentItemList") val contentItemList: List<MgPlazaRow> = emptyList())

data class MgPlazaRow(
    @SerializedName("id") val id: String? = null,
    @SerializedName("itemList") val itemList: List<MgPlazaItem> = emptyList(),
)

data class MgPlazaItem(
    @SerializedName("title") val title: String? = null,
    @SerializedName("subTitle") val subTitle: String? = null,
    @SerializedName("imageUrl") val imageUrl: String? = null,
    @SerializedName("actionUrl") val actionUrl: String? = null,
    @SerializedName("barList") val barList: List<MgPlazaBar> = emptyList(),
)

data class MgPlazaBar(@SerializedName("title") val title: String? = null)

/** 歌单信息（`MIGUM3.0/resource/playlist/v2.0`）。 */
data class MgPlaylistInfoResponse(
    @SerializedName("code") val code: String? = null,
    @SerializedName("data") val data: MgPlaylistInfo? = null,
)

data class MgPlaylistInfo(
    @SerializedName("title") val title: String = "",
    @SerializedName("summary") val summary: String? = null,
    @SerializedName("ownerName") val ownerName: String? = null,
    @SerializedName("imgItem") val imgItem: MgImgItem? = null,
    @SerializedName("opNumItem") val opNumItem: MgOpNum? = null,
)

data class MgImgItem(
    @SerializedName("img") val img: String? = null,
    @SerializedName("imgSizeType") val imgSizeType: String? = null,
)

data class MgOpNum(@SerializedName("playNum") val playNum: Long? = null)

/** 歌单歌曲（`MIGUM3.0/resource/playlist/song/v2.0`）。 */
data class MgPlaylistSongsResponse(
    @SerializedName("code") val code: String? = null,
    @SerializedName("data") val data: MgPlaylistSongs? = null,
)

data class MgPlaylistSongs(
    @SerializedName("totalCount") val totalCount: Int? = null,
    @SerializedName("songList") val songList: List<MgSong> = emptyList(),
)

data class MgSong(
    /** 搜索结果里歌曲 ID 放在 `id`（没有 `songId` 字段）；歌单接口用 `songId`。 */
    @SerializedName("id") val id: String? = null,
    @SerializedName("songId") val songId: String? = null,
    @SerializedName("copyrightId") val copyrightId: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("songName") val songName: String? = null,
    @SerializedName("album") val album: String? = null,
    @SerializedName("albumId") val albumId: String? = null,
    @SerializedName("duration") val duration: Int? = null,
    @SerializedName("length") val length: String? = null,
    @SerializedName("singers") val singers: List<MgSinger> = emptyList(),
    @SerializedName("singerList") val singerList: List<MgSinger> = emptyList(),
    @SerializedName("albums") val albums: List<MgAlbum> = emptyList(),
    @SerializedName("albumImgs") val albumImgs: List<MgImgItem> = emptyList(),
    @SerializedName("imgItems") val imgItems: List<MgImgItem> = emptyList(),
    /** 歌单歌曲接口的封面是相对路径（`/data/oss/...`）。 */
    @SerializedName("img1") val img1: String? = null,
    @SerializedName("img2") val img2: String? = null,
    @SerializedName("img3") val img3: String? = null,
    @SerializedName("audioFormats") val audioFormats: List<MgFormat> = emptyList(),
    @SerializedName("rateFormats") val rateFormats: List<MgFormat> = emptyList(),
    @SerializedName("newRateFormats") val newRateFormats: List<MgFormat> = emptyList(),
    @SerializedName("lrcUrl") val lrcUrl: String? = null,
    @SerializedName("lyricUrl") val lyricUrl: String? = null,
)

data class MgSinger(@SerializedName("name") val name: String? = null)

data class MgAlbum(
    @SerializedName("id") val id: String? = null,
    @SerializedName("name") val name: String? = null,
)

data class MgFormat(
    @SerializedName("formatType") val formatType: String? = null,
    @SerializedName("size") val size: String? = null,
    @SerializedName("isize") val isize: String? = null,
    @SerializedName("asize") val asize: String? = null,
    @SerializedName("androidSize") val androidSize: String? = null,
)

/** 榜单列表（`pc/bmw/rank/rank-index/v1.0`）。 */
data class MgRankResponse(
    @SerializedName("code") val code: String? = null,
    @SerializedName("data") val data: MgRankData? = null,
)

data class MgRankData(@SerializedName("contents") val contents: List<MgRankGroup> = emptyList())

data class MgRankGroup(
    @SerializedName("style") val style: String? = null,
    @SerializedName("contents") val contents: List<MgRankItem> = emptyList(),
)

data class MgRankItem(
    @SerializedName("rankId") val rankId: String? = null,
    @SerializedName("rankName") val rankName: String? = null,
    @SerializedName("imageUrl") val imageUrl: String? = null,
)

/** 榜单歌曲（`MIGUM2.0/v1.0/content/querycontentbyId.do`）。 */
data class MgColumnResponse(
    @SerializedName("code") val code: String? = null,
    @SerializedName("columnInfo") val columnInfo: MgColumnInfo? = null,
)

data class MgColumnInfo(
    @SerializedName("contents") val contents: List<MgColumnItem> = emptyList(),
)

data class MgColumnItem(@SerializedName("objectInfo") val objectInfo: MgColumnSong? = null)

data class MgColumnSong(
    @SerializedName("songId") val songId: String? = null,
    @SerializedName("copyrightId") val copyrightId: String? = null,
    @SerializedName("songName") val songName: String? = null,
    @SerializedName("singer") val singer: String? = null,
    @SerializedName("album") val album: String? = null,
    @SerializedName("albumId") val albumId: String? = null,
    @SerializedName("albumImgs") val albumImgs: List<MgImgItem> = emptyList(),
    @SerializedName("rateFormats") val rateFormats: List<MgFormat> = emptyList(),
    @SerializedName("newRateFormats") val newRateFormats: List<MgFormat> = emptyList(),
    @SerializedName("lrcUrl") val lrcUrl: String? = null,
    @SerializedName("lyricUrl") val lyricUrl: String? = null,
    @SerializedName("length") val length: String? = null,
    @SerializedName("duration") val duration: Int? = null,
)

/** 搜索（`MIGUM2.0/v1.0/content/search_all.do`，实测无需签名）。 */
data class MgSearchResponse(
    @SerializedName("code") val code: String? = null,
    @SerializedName("songResultData") val songResultData: MgSearchData? = null,
)

data class MgSearchData(
    @SerializedName("totalCount") val totalCount: String? = null,
    @SerializedName("resultList") val resultList: List<List<MgSong>> = emptyList(),
)

/** 评论（`MIGUM3.0/user/comment/stack/v1.0`）。 */
data class MgCommentResponse(
    @SerializedName("code") val code: String? = null,
    @SerializedName("data") val data: MgCommentData? = null,
)

data class MgCommentData(
    @SerializedName("commentNums") val commentNums: String? = null,
    @SerializedName("cfgHotCount") val hotCount: String? = null,
    @SerializedName("comments") val comments: List<MgComment> = emptyList(),
    @SerializedName("hotComments") val hotComments: List<MgComment> = emptyList(),
)

data class MgComment(
    @SerializedName("commentId") val commentId: String? = null,
    @SerializedName("commentInfo") val commentInfo: String? = null,
    @SerializedName("commentTime") val commentTime: String? = null,
    @SerializedName("user") val user: MgCommentUser? = null,
    @SerializedName("opNumItem") val opNumItem: MgCommentOpNum? = null,
    @SerializedName("replyComments") val replyComments: List<MgComment> = emptyList(),
)

data class MgCommentUser(
    @SerializedName("nickName") val nickName: String? = null,
    @SerializedName("middleIcon") val middleIcon: String? = null,
    @SerializedName("bigIcon") val bigIcon: String? = null,
    @SerializedName("smallIcon") val smallIcon: String? = null,
)

data class MgCommentOpNum(@SerializedName("thumbNum") val thumbNum: Int? = null)

/** 歌单分类标签（`pc/v1.0/template/musiclistplaza-taglist`）。 */
data class MgTagListResponse(
    @SerializedName("code") val code: String? = null,
    @SerializedName("data") val data: List<MgTagGroup>? = null,
)

data class MgTagGroup(
    @SerializedName("header") val header: MgTagHeader? = null,
    @SerializedName("content") val content: List<MgTagContent> = emptyList(),
)

/** 分组标题嵌在 `header.title` 下，不在分组本身。 */
data class MgTagHeader(@SerializedName("title") val title: String = "")

data class MgTagContent(
    /** `[显示名, 标签 ID, URL 编码名]`。 */
    @SerializedName("texts") val texts: List<String> = emptyList(),
)

/** 歌单搜索结果（`search_all.do` 打开 songlist 开关）。 */
data class MgPlaylistSearchResponse(
    @SerializedName("code") val code: String? = null,
    @SerializedName("songListResultData") val songListResultData: MgPlaylistSearchData? = null,
)

data class MgPlaylistSearchData(
    @SerializedName("totalCount") val totalCount: String? = null,
    @SerializedName("result") val result: List<MgPlaylistSearchItem> = emptyList(),
)

data class MgPlaylistSearchItem(
    @SerializedName("id") val id: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("nickname") val nickname: String? = null,
    @SerializedName("musicNum") val musicNum: String? = null,
    @SerializedName("playNum") val playNum: String? = null,
    @SerializedName("keepNum") val keepNum: String? = null,
    @SerializedName("musicListPicUrl") val cover: String? = null,
    @SerializedName("summary") val summary: String? = null,
)

/** 搜索联想（`content/search_suggest.do`）。 */
data class MgSuggestResponse(
    @SerializedName("code") val code: String? = null,
    @SerializedName("songSuggests") val songSuggests: List<MgSuggestItem> = emptyList(),
    @SerializedName("albumSuggests") val albumSuggests: List<MgSuggestItem> = emptyList(),
)

data class MgSuggestItem(
    @SerializedName("name") val name: String? = null,
    @SerializedName("singerName") val singerName: String? = null,
)
