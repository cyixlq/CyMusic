package top.cyixlq.cymusic.playback

import android.content.Context
import androidx.core.net.toUri
import top.cyixlq.cymusic.data.repository.EmbeddedLyricReader

/**
 * Android 端读本地音频内嵌歌词。
 *
 * 本地歌曲的地址是 MediaStore 的 `content://`，必须经 `ContentResolver` 打开，
 * 不能直接 `File`。`runCatching` 把「文件被删 / 无权限 / 协议不认」统一收敛成 null，
 * 与 [LocalLyricReader] 的契约一致（读不到返回 null，不抛）。
 */
class AndroidLocalLyricReader(private val context: Context) : LocalLyricReader {
    override fun read(localUri: String): String? = runCatching {
        context.contentResolver.openInputStream(localUri.toUri())
            ?.use(EmbeddedLyricReader::read)
    }.getOrNull()
}
