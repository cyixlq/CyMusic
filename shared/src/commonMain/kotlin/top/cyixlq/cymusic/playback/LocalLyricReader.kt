package top.cyixlq.cymusic.playback

/**
 * 读取本地音频文件的内嵌歌词（ID3 USLT / FLAC LYRICS）。
 *
 * 在线歌曲走平台歌词接口，本地文件没有接口，只能从文件本身读。
 * 读文件的 API 各端不同（Android 是 ContentResolver，桌面是直接读 File），所以抽成切口。
 */
fun interface LocalLyricReader {
    /** 读不到返回 null，不抛异常。 */
    fun read(localUri: String): String?
}
