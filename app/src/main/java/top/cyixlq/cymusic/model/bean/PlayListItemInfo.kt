package top.cyixlq.cymusic.model.bean

data class PlayListItemInfo(
    val key: String,
    val rid: String,
    val songInfo: SongInfo
) {
    companion object {
        fun create(songInfo: SongInfo): PlayListItemInfo {
            return PlayListItemInfo(key = "${System.currentTimeMillis()}_${songInfo.rid}", rid = songInfo.rid, songInfo =  songInfo)
        }
    }
}
