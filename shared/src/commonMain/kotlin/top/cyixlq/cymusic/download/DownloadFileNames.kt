package top.cyixlq.cymusic.download

import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * 下载文件命名与扩展名（技术方案 9.3 / D6）。
 *
 * 命名规则为「歌名 - 歌手」，并替换文件系统非法字符。
 */
object DownloadFileNames {

    private const val MAX_NAME_LENGTH = 120
    private val ILLEGAL_CHARS = Regex("""[/\\:*?"<>|\u0000-\u001F]""")
    private val TRAILING_DOTS_AND_SPACES = Regex("""[. ]+$""")

    /** 不含扩展名的文件名。 */
    fun baseName(song: Song): String {
        // 各字段先清理首尾空白，避免拼接后出现连续空格。
        val raw = listOf(song.name, song.artist)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString(" - ")
            .ifBlank { song.id }
        val sanitized = ILLEGAL_CHARS.replace(raw, "_")
            .replace(TRAILING_DOTS_AND_SPACES, "")
            .trim()
            .ifBlank { song.id }
        return sanitized.take(MAX_NAME_LENGTH)
    }

    /** 完整文件名（含扩展名）。 */
    fun fileName(song: Song, quality: Quality): String = "${baseName(song)}.${extension(quality)}"

    /** 128k、320k 为 mp3；flac、flac24bit 为 flac（技术方案 9.3）。 */
    fun extension(quality: Quality): String = when (quality) {
        Quality.K128, Quality.K320 -> "mp3"
        Quality.FLAC, Quality.FLAC24 -> "flac"
    }

    /** 相对公共音乐目录的子路径（技术方案 9.2）。 */
    const val RELATIVE_DIR = "Music/CyMusic"
}
