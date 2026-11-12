package top.cyixlq.cymusic.platform.tx

import com.google.gson.annotations.SerializedName

/** 推荐歌单（`music.playlist.PlaylistSquare` / `GetRecommendWhole`）。 */
data class TxRecommendResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("playlist") val playlist: TxRecommendPayload? = null,
)

data class TxRecommendPayload(@SerializedName("data") val data: TxRecommendData? = null)

data class TxRecommendData(
    @SerializedName("FeedRsp") val feedRsp: TxFeedRsp? = null,
)

data class TxFeedRsp(
    @SerializedName("List") val list: List<TxFeedItem> = emptyList(),
    @SerializedName("FromLimit") val fromLimit: Int? = null,
)

data class TxFeedItem(
    @SerializedName("Playlist") val playlist: TxFeedPlaylist? = null,
)

/** 推荐歌单在 `Playlist.basic` 下，比分类接口多一层包装。 */
data class TxFeedPlaylist(@SerializedName("basic") val basic: TxPlaylistBasic? = null)

/** 分类歌单（`playlist.PlayListCategoryServer` / `get_category_content`）。 */
data class TxCategoryResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("playlist") val playlist: TxCategoryPayload? = null,
)

data class TxCategoryPayload(@SerializedName("data") val data: TxCategoryData? = null)

data class TxCategoryData(@SerializedName("content") val content: TxCategoryContent? = null)

data class TxCategoryContent(
    @SerializedName("v_item") val items: List<TxCategoryItem> = emptyList(),
    @SerializedName("total_cnt") val totalCount: Int? = null,
)

data class TxCategoryItem(@SerializedName("basic") val basic: TxPlaylistBasic? = null)

data class TxPlaylistBasic(
    @SerializedName("tid") val tid: Long = 0,
    @SerializedName("title") val title: String = "",
    @SerializedName("desc") val desc: String? = null,
    @SerializedName("cover") val cover: TxCoverUrls? = null,
    @SerializedName("creator") val creator: TxCreator? = null,
    @SerializedName("song_cnt") val song_cnt: Int? = null,
    @SerializedName("play_cnt") val playCount: Long? = null,
)

data class TxCoverUrls(
    @SerializedName("medium_url") val mediumUrl: String? = null,
    @SerializedName("default_url") val defaultUrl: String? = null,
    @SerializedName("small_url") val smallUrl: String? = null,
)

data class TxCreator(@SerializedName("nick") val nick: String = "")

/** 歌单分类标签（`musicu.fcg` 的 `playlist.PlaylistAllCategoriesServer`）。 */
data class TxTagsResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("tags") val tags: TxTagsPayload? = null,
)

data class TxTagsPayload(@SerializedName("data") val data: TxTagsData? = null)

data class TxTagsData(
    @SerializedName("v_group") val groups: List<TxTagGroup> = emptyList(),
)

data class TxTagGroup(
    @SerializedName("group_name") val groupName: String = "",
    @SerializedName("v_item") val items: List<TxTagItem> = emptyList(),
)

data class TxTagItem(
    @SerializedName("id") val id: Long = 0,
    @SerializedName("name") val name: String = "",
)

/** 歌单详情（`fcg_ucc_getcdinfo_byids_cp.fcg`）。 */
data class TxPlaylistDetailResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("subcode") val subcode: Int = 0,
    @SerializedName("cdlist") val cdlist: List<TxPlaylistDetail> = emptyList(),
)

data class TxPlaylistDetail(
    @SerializedName("dissname") val dissname: String = "",
    @SerializedName("logo") val logo: String? = null,
    @SerializedName("nickname") val nickname: String = "",
    @SerializedName("visitnum") val visitnum: Long? = null,
    @SerializedName("desc") val desc: String? = null,
    @SerializedName("songlist") val songlist: List<TxSong> = emptyList(),
)

data class TxSong(
    @SerializedName("id") val id: Long = 0,
    @SerializedName("mid") val mid: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("title") val title: String = "",
    @SerializedName("interval") val interval: Int? = null,
    @SerializedName("singer") val singer: List<TxSinger> = emptyList(),
    @SerializedName("album") val album: TxAlbum? = null,
    @SerializedName("file") val file: TxFile? = null,
)

data class TxSinger(@SerializedName("name") val name: String = "", @SerializedName("mid") val mid: String = "")

data class TxAlbum(
    @SerializedName("id") val id: Long = 0,
    @SerializedName("mid") val mid: String = "",
    @SerializedName("name") val name: String = "",
)

data class TxFile(
    @SerializedName("media_mid") val mediaMid: String? = null,
    @SerializedName("size_128mp3") val size128: Long? = null,
    @SerializedName("size_320mp3") val size320: Long? = null,
    @SerializedName("size_flac") val sizeFlac: Long? = null,
    @SerializedName("size_hires") val sizeHires: Long? = null,
)

/** 歌单详情回退（`uniform_get_Dissinfo`）。 */
data class TxDissInfoResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("req_1") val req: TxDissInfoPayload? = null,
)

data class TxDissInfoPayload(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: TxDissInfoData? = null,
)

data class TxDissInfoData(
    @SerializedName("dirinfo") val dirinfo: TxDirInfo? = null,
    @SerializedName("songlist") val songlist: List<TxSong> = emptyList(),
)

data class TxDirInfo(
    @SerializedName("title") val title: String = "",
    @SerializedName("picurl") val picurl: String? = null,
    @SerializedName("desc") val desc: String? = null,
    @SerializedName("host_nick") val hostNick: String = "",
    @SerializedName("listennum") val listennum: Long? = null,
)

/** 搜索（`client_search_cp`，无需签名）。 */
data class TxSearchResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: TxSearchData? = null,
)

data class TxSearchData(@SerializedName("song") val song: TxSearchSong? = null)

data class TxSearchSong(
    @SerializedName("totalnum") val totalnum: Int? = null,
    @SerializedName("list") val list: List<TxSearchItem> = emptyList(),
)

data class TxSearchItem(
    @SerializedName("songmid") val songmid: String = "",
    @SerializedName("songid") val songId: Long = 0,
    @SerializedName("songname") val songname: String = "",
    @SerializedName("albummid") val albummid: String? = null,
    @SerializedName("albumname") val albumname: String? = null,
    @SerializedName("interval") val interval: Int? = null,
    @SerializedName("singer") val singer: List<TxSinger> = emptyList(),
    @SerializedName("size128") val size128: Long? = null,
    @SerializedName("size320") val size320: Long? = null,
    @SerializedName("sizeflac") val sizeFlac: Long? = null,
    @SerializedName("strMediaMid") val strMediaMid: String? = null,
)

/** 榜单（`fcg_myqq_toplist.fcg` 列表 + `musicToplist.ToplistInfoServer` 详情）。 */
data class TxToplistListResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: TxToplistListData? = null,
)

data class TxToplistListData(
    @SerializedName("topList") val topList: List<TxToplistItem> = emptyList(),
)

data class TxToplistItem(
    @SerializedName("id") val id: Int = 0,
    @SerializedName("topTitle") val topTitle: String = "",
    @SerializedName("picUrl") val picUrl: String? = null,
)

data class TxToplistDetailResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("toplist") val toplist: TxToplistPayload? = null,
)

data class TxToplistPayload(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: TxToplistData? = null,
)

data class TxToplistData(
    @SerializedName("songInfoList") val songs: List<TxSong> = emptyList(),
    @SerializedName("data") val data: TxToplistMeta? = null,
)

data class TxToplistMeta(@SerializedName("title") val title: String? = null)

/** 歌词（`music.musichallSong.PlayLyricInfo` / `GetPlayLyricInfo`）。 */
data class TxLyricResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("req") val req: TxLyricPayload? = null,
)

data class TxLyricPayload(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: TxLyricData? = null,
)

data class TxLyricData(
    @SerializedName("lyric") val lyric: String? = null,
    @SerializedName("trans") val trans: String? = null,
    @SerializedName("roma") val roma: String? = null,
)

/** 评论。 */
data class TxCommentResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("comment") val comment: TxCommentData? = null,
)

data class TxCommentData(
    @SerializedName("commenttotal") val total: Int? = null,
    @SerializedName("commentlist") val comments: List<TxLatestComment> = emptyList(),
)

data class TxLatestComment(
    @SerializedName("commentid") val commentId: String = "",
    @SerializedName("rootcommentcontent") val rootContent: String? = null,
    @SerializedName("rootcommentnick") val rootNick: String? = null,
    @SerializedName("avatarurl") val avatarUrl: String? = null,
    @SerializedName("praisenum") val praiseNum: Int? = null,
    @SerializedName("time") val time: Long? = null,
)

data class TxHotCommentResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("req") val req: TxHotCommentPayload? = null,
)

data class TxHotCommentPayload(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: TxHotCommentData? = null,
)

data class TxHotCommentData(
    @SerializedName("CommentList") val commentList: TxHotCommentList? = null,
)

data class TxHotCommentList(
    @SerializedName("Total") val total: Int? = null,
    @SerializedName("Comments") val comments: List<TxHotComment> = emptyList(),
)

data class TxHotComment(
    @SerializedName("CmId") val cmId: String = "",
    @SerializedName("Content") val content: String? = null,
    @SerializedName("Nick") val nick: String? = null,
    @SerializedName("Avatar") val avatarUrl: String? = null,
    @SerializedName("PraiseNum") val praiseNum: Int? = null,
    @SerializedName("PubTime") val pubTime: Long? = null,
)

/** 歌单搜索结果（`client_music_search_songlist`）。 */
data class TxPlaylistSearchResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: TxPlaylistSearchData? = null,
)

data class TxPlaylistSearchData(
    @SerializedName("sum") val sum: Int? = null,
    @SerializedName("list") val list: List<TxPlaylistSearchItem> = emptyList(),
)

data class TxPlaylistSearchItem(
    @SerializedName("dissid") val dissid: Long = 0,
    @SerializedName("dissname") val dissname: String = "",
    @SerializedName("imgurl") val imgurl: String? = null,
    @SerializedName("creator") val creator: TxCreator? = null,
    @SerializedName("listennum") val listennum: Long? = null,
    @SerializedName("song_count") val song_count: Int? = null,
    @SerializedName("introduction") val introduction: String? = null,
)

/** 搜索联想（`smartbox_new.fcg`）；歌曲/歌手/专辑各自带一组候选。 */
data class TxSmartBoxResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: TxSmartBoxData? = null,
)

data class TxSmartBoxData(
    @SerializedName("song") val song: TxSmartBoxGroup? = null,
    @SerializedName("singer") val singer: TxSmartBoxGroup? = null,
    @SerializedName("album") val album: TxSmartBoxGroup? = null,
)

data class TxSmartBoxGroup(
    @SerializedName("count") val count: Int? = null,
    @SerializedName("itemlist") val itemlist: List<TxSmartBoxItem> = emptyList(),
)

data class TxSmartBoxItem(
    @SerializedName("name") val name: String? = null,
    @SerializedName("singer") val singer: String? = null,
)
