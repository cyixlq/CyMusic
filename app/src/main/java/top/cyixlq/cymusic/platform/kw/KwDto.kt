package top.cyixlq.cymusic.platform.kw

import com.google.gson.annotations.SerializedName

data class KwPlaylistListResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: KwPlaylistListData? = null,
)

data class KwPlaylistListData(
    @SerializedName("total") val total: String? = null,
    @SerializedName("pn") val pn: Int = 0,
    @SerializedName("rn") val rn: Int = 0,
    @SerializedName("data") val data: List<KwPlaylistItem> = emptyList(),
)

data class KwPlaylistItem(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("img") val img: String? = null,
    @SerializedName("uname") val uname: String = "",
    @SerializedName("listencnt") val listencnt: String? = null,
    @SerializedName("favorcnt") val favorcnt: String? = null,
    @SerializedName("total") val total: String? = null,
    @SerializedName("desc") val desc: String? = null,
    @SerializedName("digest") val digest: String? = null,
)

/** 歌单分类标签列表（`classify/playlist/getTagList`）。 */
data class KwTagListResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: List<KwTagGroup>? = null,
)

data class KwTagGroup(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("data") val data: List<KwTag>? = null,
)

data class KwTag(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    /** `10000` 是普通歌单标签；`43` 是专区，列表走另一个接口。 */
    @SerializedName("digest") val digest: String? = null,
)

data class KwPlaylistDetailResponse(
    @SerializedName("result") val result: String = "",
    @SerializedName("id") val id: Long = 0,
    @SerializedName("title") val title: String = "",
    @SerializedName("info") val info: String? = null,
    @SerializedName("pic") val pic: String? = null,
    @SerializedName("uname") val uname: String = "",
    @SerializedName("playnum") val playnum: Long = 0,
    @SerializedName("total") val total: Int = 0,
    @SerializedName("pn") val pn: Int = 0,
    @SerializedName("rn") val rn: Int = 0,
    @SerializedName("musiclist") val musiclist: List<KwPlaylistSong> = emptyList(),
)

data class KwPlaylistSong(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("artist") val artist: String = "",
    @SerializedName("album") val album: String? = null,
    @SerializedName("duration") val duration: String? = null,
    @SerializedName("albumpic") val albumpic: String? = null,
    @SerializedName("N_MINFO") val nMinfo: String? = null,
)

data class KwSearchResponse(
    @SerializedName("TOTAL") val total: String? = null,
    @SerializedName("SHOW") val show: String? = null,
    @SerializedName("abslist") val abslist: List<KwSearchSong> = emptyList(),
)

data class KwSearchSong(
    @SerializedName("MUSICRID") val musicRid: String = "",
    @SerializedName("SONGNAME") val songName: String = "",
    @SerializedName("ARTIST") val artist: String = "",
    @SerializedName("ALBUM") val album: String? = null,
    @SerializedName("DURATION") val duration: String? = null,
    @SerializedName("N_MINFO") val nMinfo: String? = null,
    @SerializedName("web_albumpic_short") val albumPicShort: String? = null,
)

data class KwBoardNode(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("source") val source: String = "",
    @SerializedName("sourceid") val sourceid: String = "",
    @SerializedName("pic") val pic: String? = null,
    @SerializedName("info") val info: String? = null,
    @SerializedName("child") val child: List<KwBoardNode> = emptyList(),
)

/** 榜单详情响应（解密后的 JSON）。 */
data class KwBangResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: KwBangData? = null,
)

data class KwBangData(
    @SerializedName("total") val total: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("musiclist") val musiclist: List<KwBangSong> = emptyList(),
    /** 服务端给出的下一页标记；缺失时按 total 计算。 */
    @SerializedName("nextpage") val nextpage: String? = null,
)

data class KwBangSong(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("artist") val artist: String = "",
    @SerializedName("album") val album: String? = null,
    /** 时长（秒）。 */
    @SerializedName("duration") val duration: String? = null,
    @SerializedName("n_minfo") val nMinfo: String? = null,
    @SerializedName("albumpic") val albumpic: String? = null,
    @SerializedName("pic") val pic: String? = null,
    @SerializedName("pic300") val pic300: String? = null,
)

/** 歌单搜索结果（`search.kuwo.cn` 的 `ft=playlist`）。 */
data class KwPlaylistSearchResponse(
    @SerializedName("TOTAL") val total: String? = null,
    @SerializedName("abslist") val abslist: List<KwPlaylistSearchItem> = emptyList(),
)

data class KwPlaylistSearchItem(
    @SerializedName("DC_TARGETID") val targetId: String = "",
    @SerializedName("DC_TARGETTYPE") val targetType: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("nickname") val nickname: String = "",
    @SerializedName("pic") val pic: String? = null,
    @SerializedName("hts_pic") val htsPic: String? = null,
    @SerializedName("playcnt") val playcnt: String? = null,
    @SerializedName("songnum") val songnum: String? = null,
    @SerializedName("intro") val intro: String? = null,
)

/** 搜索联想（`tips.kuwo.cn/t.s`，对标 lx-music-mobile 的 `kw/tipSearch.js`）。 */
data class KwTipResponse(
    @SerializedName("STATUS") val status: String? = null,
    @SerializedName("WORDITEMS") val wordItems: List<KwTipItem>? = null,
)

data class KwTipItem(
    @SerializedName("RELWORD") val relWord: String? = null,
)
