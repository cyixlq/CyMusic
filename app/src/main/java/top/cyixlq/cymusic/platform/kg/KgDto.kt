package top.cyixlq.cymusic.platform.kg

import com.google.gson.annotations.SerializedName

/** 歌单列表（`m.kugou.com/plist/index?json=true`）。 */
data class KgPlistIndexResponse(
    @SerializedName("plist") val plist: KgPlistList? = null,
)

data class KgPlistList(@SerializedName("list") val list: KgPlistPage? = null, @SerializedName("pagesize") val pagesize: Int? = null)

data class KgPlistPage(@SerializedName("info") val info: List<KgPlaylist> = emptyList())

data class KgPlaylist(
    @SerializedName("specialid") val specialid: Long? = null,
    @SerializedName("specialname") val specialname: String? = null,
    /** 歌单列表接口的封面字段名是 `img`（不是 `imgurl`）。 */
    @SerializedName("img") val img: String? = null,
    @SerializedName("imgurl") val imgurl: String? = null,
    @SerializedName("nickname") val nickname: String? = null,
    @SerializedName("username") val username: String? = null,
    @SerializedName("playcount") val playcount: Long? = null,
    @SerializedName("songcount") val songcount: Int? = null,
    @SerializedName("intro") val intro: String? = null,
    @SerializedName("collectcount") val collectcount: Long? = null,
)

/** 歌单详情（`m.kugou.com/plist/list/{id}/?json=true`）。 */
data class KgPlistDetailResponse(
    @SerializedName("info") val info: KgPlistDetailInfo? = null,
    @SerializedName("list") val list: KgPlistSongs? = null,
)

data class KgPlistDetailInfo(@SerializedName("list") val list: KgPlaylist? = null)

data class KgPlistSongs(@SerializedName("list") val list: KgPlistSongPage? = null)

data class KgPlistSongPage(
    @SerializedName("info") val info: List<KgPlistSong> = emptyList(),
    @SerializedName("page") val page: Int? = null,
    @SerializedName("pagesize") val pagesize: Int? = null,
)

data class KgPlistSong(
    @SerializedName("hash") val hash: String? = null,
    @SerializedName("sqhash") val sqhash: String? = null,
    @SerializedName("320hash") val hash320: String? = null,
    @SerializedName("filename") val filename: String? = null,
    @SerializedName("duration") val duration: Int? = null,
    @SerializedName("filesize") val filesize: Long? = null,
    @SerializedName("320filesize") val size320: Long? = null,
    @SerializedName("sqfilesize") val sqfilesize: Long? = null,
    @SerializedName("album_id") val album_id: String? = null,
    @SerializedName("audio_id") val audio_id: Long? = null,
    @SerializedName("trans_param") val trans_param: KgTransParam? = null,
)

/** 歌单歌曲（`mobiles.kugou.com/api/v3/special/song`，与 web 接口字段不同）。 */
data class KgSpecialSongsResponse(
    @SerializedName("status") val status: Int = 0,
    @SerializedName("errcode") val errcode: Int? = null,
    @SerializedName("data") val data: KgSpecialSongs? = null,
)

data class KgSpecialSongs(
    @SerializedName("total") val total: Int? = null,
    @SerializedName("info") val info: List<KgSpecialSong> = emptyList(),
)

data class KgSpecialSong(
    @SerializedName("hash") val hash: String? = null,
    @SerializedName("sqhash") val sqhash: String? = null,
    @SerializedName("320hash") val hash320: String? = null,
    @SerializedName("filename") val filename: String? = null,
    @SerializedName("duration") val duration: Int? = null,
    @SerializedName("filesize") val filesize: Long? = null,
    @SerializedName("320filesize") val size320: Long? = null,
    @SerializedName("sqfilesize") val sqfilesize: Long? = null,
    @SerializedName("album_id") val album_id: String? = null,
    @SerializedName("album_audio_id") val album_audio_id: Long? = null,
    @SerializedName("audio_id") val audio_id: Long? = null,
    @SerializedName("remark") val remark: String? = null,
    @SerializedName("trans_param") val trans_param: KgTransParam? = null,
)

data class KgTransParam(
    @SerializedName("union_cover") val unionCover: String? = null,
    @SerializedName("hash_multitrack") val hashMultitrack: String? = null,
)

/** 歌曲搜索（`songsearch.kugou.com/song_search_v2`）。 */
data class KgSearchResponse(
    @SerializedName("status") val status: Int = 0,
    @SerializedName("data") val data: KgSearchData? = null,
)

data class KgSearchData(
    @SerializedName("total") val total: Int? = null,
    @SerializedName("lists") val lists: List<KgSearchSong> = emptyList(),
)

data class KgSearchSong(
    @SerializedName("FileHash") val fileHash: String? = null,
    @SerializedName("SQFileHash") val sqFileHash: String? = null,
    @SerializedName("HQFileHash") val hqFileHash: String? = null,
    @SerializedName("SongName") val songName: String? = null,
    @SerializedName("SingerName") val singerName: String? = null,
    @SerializedName("AlbumName") val albumName: String? = null,
    @SerializedName("AlbumID") val albumId: String? = null,
    @SerializedName("Duration") val duration: Int? = null,
    @SerializedName("FileSize") val fileSize: Long? = null,
    @SerializedName("HQFileSize") val hqFileSize: Long? = null,
    @SerializedName("SQFileSize") val sqFileSize: Long? = null,
    @SerializedName("Audioid") val audioId: Long? = null,
    @SerializedName("Image") val image: String? = null,
    @SerializedName("Privilege") val Privilege: Int? = null,
    @SerializedName("HQPrivilege") val hqPrivilege: Int? = null,
    @SerializedName("SQPrivilege") val sqPrivilege: Int? = null,
)

/** 榜单列表（`mobiles.kugou.com/api/v5/rank/list`）。 */
data class KgRankListResponse(
    @SerializedName("errcode") val errcode: Int? = null,
    @SerializedName("data") val data: KgRankListData? = null,
)

data class KgRankListData(@SerializedName("info") val info: List<KgRank> = emptyList())

data class KgRank(
    @SerializedName("rankid") val rankid: Long? = null,
    @SerializedName("rankname") val rankname: String? = null,
    @SerializedName("imgurl") val imgurl: String? = null,
    @SerializedName("album_img_9") val album_img_9: String? = null,
    @SerializedName("update_frequency") val update_frequency: String? = null,
    @SerializedName("isvol") val isvol: Int? = null,
)

/** 榜单歌曲（`mobiles.kugou.com/api/v3/rank/song`）。 */
data class KgRankSongsResponse(
    @SerializedName("errcode") val errcode: Int? = null,
    @SerializedName("data") val data: KgRankSongs? = null,
)

data class KgRankSongs(
    @SerializedName("total") val total: Int? = null,
    @SerializedName("info") val info: List<KgRankSong> = emptyList(),
)

data class KgRankSong(
    @SerializedName("hash") val hash: String? = null,
    @SerializedName("sqhash") val sqhash: String? = null,
    @SerializedName("320hash") val hash320: String? = null,
    @SerializedName("hash_high") val hash_high: String? = null,
    @SerializedName("filename") val filename: String? = null,
    @SerializedName("duration") val duration: Int? = null,
    @SerializedName("filesize") val filesize: Long? = null,
    @SerializedName("320filesize") val size320: Long? = null,
    @SerializedName("sqfilesize") val sqfilesize: Long? = null,
    @SerializedName("filesize_high") val filesize_high: Long? = null,
    @SerializedName("album_id") val album_id: String? = null,
    @SerializedName("audio_id") val audio_id: Long? = null,
    @SerializedName("remark") val remark: String? = null,
    @SerializedName("authors") val authors: List<KgAuthor> = emptyList(),
    @SerializedName("songname") val songname: String? = null,
    @SerializedName("trans_obj") val trans_obj: KgTransObj? = null,
    /** 榜单接口的 `trans_obj` 只有排序字段，真实封面在 `trans_param.union_cover`。 */
    @SerializedName("trans_param") val trans_param: KgTransParam? = null,
    /** 专辑封面模板（含 `{size}` 占位），作为 `union_cover` 缺失时的兜底。 */
    @SerializedName("album_sizable_cover") val albumSizableCover: String? = null,
)

data class KgTransObj(@SerializedName("union_cover") val unionCover: String? = null)

data class KgAuthor(@SerializedName("author_name") val name: String? = null)

/** 歌词搜索与下载。 */
data class KgLyricSearchResponse(
    @SerializedName("candidates") val candidates: List<KgLyricCandidate> = emptyList(),
)

data class KgLyricCandidate(
    @SerializedName("id") val id: String? = null,
    @SerializedName("accesskey") val accesskey: String? = null,
    @SerializedName("krctype") val krctype: Int? = null,
    @SerializedName("contenttype") val contenttype: Int? = null,
)

data class KgLyricDownloadResponse(
    @SerializedName("status") val status: Int? = null,
    @SerializedName("fmt") val fmt: String? = null,
    @SerializedName("content") val content: String? = null,
)

/** 评论（`m.comment.service.kugou.com/r/v1/rank/...`）。 */
data class KgCommentResponse(
    @SerializedName("err_code") val errCode: Int? = null,
    @SerializedName("count") val count: Int? = null,
    @SerializedName("list") val list: List<KgComment> = emptyList(),
)

data class KgComment(
    @SerializedName("id") val id: String? = null,
    @SerializedName("content") val content: String? = null,
    @SerializedName("addtime") val addtime: String? = null,
    @SerializedName("user_name") val user_name: String? = null,
    @SerializedName("user_pic") val user_pic: String? = null,
    @SerializedName("like") val like: KgCommentLike? = null,
    /**
     * 歌词榜单接口里 `replys` 是 `""`（字符串），评论接口里是数组；
     * 用 [com.google.gson.JsonElement] 接收，由映射层判断，避免整页解析失败。
     */
    @SerializedName("replys") val replys: com.google.gson.JsonElement? = null,
)

data class KgCommentLike(@SerializedName("count") val count: Int? = null, @SerializedName("likenum") val likenum: Int? = null)

/** 歌单搜索结果（`api/v3/search/special`）。 */
data class KgSpecialSearchResponse(
    @SerializedName("status") val status: Int = 0,
    @SerializedName("errcode") val errcode: Int? = null,
    @SerializedName("data") val data: KgSpecialSearchData? = null,
)

data class KgSpecialSearchData(
    @SerializedName("total") val total: Int? = null,
    @SerializedName("info") val info: List<KgPlaylist> = emptyList(),
)

/** 歌单分类标签（`yueku/v9/special/getSpecial` 不带 t/c/p 的响应）。 */
data class KgTagResponse(
    @SerializedName("status") val status: Int = 0,
    @SerializedName("data") val data: KgTagData? = null,
)

data class KgTagData(
    /** 「分组名 → 该组标签列表」的映射，分组名只在 JSON 的键上。 */
    @SerializedName("tagids") val tagIds: Map<String, KgTagGroup> = emptyMap(),
)

data class KgTagGroup(@SerializedName("data") val data: List<KgTag> = emptyList())

data class KgTag(
    @SerializedName("id") val id: Long = 0,
    @SerializedName("name") val name: String = "",
)

/** 搜索联想（`searchtip.kugou.com/getSearchTip`）。 */
data class KgSuggestResponse(
    @SerializedName("status") val status: Int = 0,
    @SerializedName("data") val data: List<KgSuggestGroup>? = null,
)

data class KgSuggestGroup(
    @SerializedName("RecordDatas") val recordDatas: List<KgSuggestItem>? = null,
    @SerializedName("LableName") val labelName: String? = null,
)

data class KgSuggestItem(
    @SerializedName("HintInfo") val hintInfo: String? = null,
    @SerializedName("subtitle") val subtitle: String? = null,
)
