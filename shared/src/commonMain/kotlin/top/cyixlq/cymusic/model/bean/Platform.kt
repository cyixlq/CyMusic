package top.cyixlq.cymusic.model.bean

import com.google.gson.annotations.SerializedName

/**
 * 平台与音质枚举。
 *
 * 枚举常量加 `@SerializedName`：Gson 默认按 `name()` 序列化，虽然 R8 不重命名枚举常量，
 * 但显式声明可以避免日后改名破坏已持久化的数据（播放快照、下载任务里都存字符串）。
 */
enum class Platform(val id: String) {
    @SerializedName("LOCAL") LOCAL("local"),
    @SerializedName("KW") KW("kw"),
    @SerializedName("KG") KG("kg"),
    @SerializedName("TX") TX("tx"),
    @SerializedName("WY") WY("wy"),
    @SerializedName("MG") MG("mg"),
}

enum class Quality(val id: String) {
    @SerializedName("FLAC24") FLAC24("flac24bit"),
    @SerializedName("FLAC") FLAC("flac"),
    @SerializedName("K320") K320("320k"),
    @SerializedName("K128") K128("128k"),
}

enum class PlaylistSort {
    @SerializedName("NEW") NEW,
    @SerializedName("HOT") HOT,
    @SerializedName("RECOMMEND") RECOMMEND,
}
