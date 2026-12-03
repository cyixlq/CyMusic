package top.cyixlq.cymusic.model.bean

data class PlayListItemInfo(
    val key: String,
    val song: Song,
    val quality: String? = null,
) {
    val songKey: String get() = "${song.platform.id}:${song.id}"

    /** 媒体缓存键（`平台:ID:音质`）；音质未知时为 null，不参与缓存保护。 */
    val cacheKey: String?
        get() = quality?.let { "${song.platform.id}:${song.id}:$it" }

    companion object {
        fun create(song: Song): PlayListItemInfo =
            PlayListItemInfo(key = "${System.currentTimeMillis()}_${song.platform.id}_${song.id}", song = song)
    }
}
