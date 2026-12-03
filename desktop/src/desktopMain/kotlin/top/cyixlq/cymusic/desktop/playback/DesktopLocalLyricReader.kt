package top.cyixlq.cymusic.desktop.playback

import java.io.File
import java.net.URI
import top.cyixlq.cymusic.data.repository.EmbeddedLyricReader
import top.cyixlq.cymusic.playback.LocalLyricReader

/**
 * 桌面端读本地音频内嵌歌词。
 *
 * 桌面的本地歌曲地址是 `file:///...`，没有 ContentResolver，直接开文件即可。
 * `runCatching` 把「文件不存在 / 路径非法 / URI 解析失败」统一收敛成 null，
 * 与 [LocalLyricReader] 的契约一致（读不到返回 null，不抛）。
 */
object DesktopLocalLyricReader : LocalLyricReader {
    override fun read(localUri: String): String? = runCatching {
        File(URI(localUri)).inputStream().use(EmbeddedLyricReader::read)
    }.getOrNull()
}
