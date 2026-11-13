package top.cyixlq.cymusic.model.bean

import com.google.gson.annotations.SerializedName

/**
 * 公用实体（R2）。
 *
 * **每个字段都必须有 `@SerializedName`**：release 开启 R8 会重命名字段，
 * 而 Gson 默认按字段名读写 JSON，缺注解会导致快照/下载任务等持久化数据在 release 下解析失败。
 * 同时 `extra` 的键名是平台字段（如 `copyrightId`、`hash`），也必须稳定：
 * 这里通过 `@SerializedName` 固定外层字段，`extra` 作为 Map 其键本身不受字段重命名影响。
 */
data class Song(
    @SerializedName("platform") val platform: Platform,
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("artist") val artist: String,
    @SerializedName("album") val album: String?,
    @SerializedName("duration") val duration: Long,
    @SerializedName("cover") val cover: String?,
    @SerializedName("availableQualities") val availableQualities: List<Quality>,
    /** 平台解析播放地址所需的附加字段（技术方案 4.2），kw 为空。 */
    @SerializedName("extra") val extra: Map<String, String> = emptyMap(),
    /** 已下载到本地时的播放地址（MediaStore content:// 或 file://），有值则直接播放本地文件。 */
    @SerializedName("localUri") val localUri: String? = null,
)

/**
 * 是否为设备上的本地文件（扫描出来的本地音乐，或已下载完成带着 `localUri` 的歌）。
 *
 * 这类歌只有一份音频，没有平台音质概念，播放失败时不应做音质降级重试。
 */
val Song.isLocalFile: Boolean
    get() = platform == Platform.LOCAL || !localUri.isNullOrBlank()

data class PlaylistSummary(
    @SerializedName("platform") val platform: Platform,
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("cover") val cover: String?,
    @SerializedName("author") val author: String,
    @SerializedName("playCount") val playCount: Long,
    @SerializedName("favoriteCount") val favoriteCount: Long?,
    @SerializedName("songCount") val songCount: Int,
    @SerializedName("description") val description: String?,
)

/**
 * 歌单分类标签（对标项目的「标签筛选」）。
 *
 * [group] 是标签所属的分类名（如「场景」「曲风流派」），仅用于浮窗分组展示；
 * [id] 原样透传给平台数据层，跨平台不通用。
 */
data class PlaylistTag(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("group") val group: String? = null,
)

/**
 * 搜索联想词。
 *
 * [keyword] 是点击后真正拿去搜索的文本（通常是「歌名」或「歌名 歌手」）；
 * [hint] 是展示给用户的补充说明（如分类、歌手名），为空时只展示 [keyword]。
 * 各平台联想接口结构差异大，统一收敛成「关键词 + 可选说明」两栏。
 */
data class SearchSuggestion(
    @SerializedName("keyword") val keyword: String,
    @SerializedName("hint") val hint: String? = null,
)

data class Board(
    @SerializedName("platform") val platform: Platform,
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("cover") val cover: String?,
    @SerializedName("updateNote") val updateNote: String?,
    @SerializedName("group") val group: String?,
)

data class PageResult<T>(
    @SerializedName("items") val items: List<T>,
    @SerializedName("nextPage") val nextPage: Int?,
)
