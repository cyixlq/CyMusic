package top.cyixlq.cymusic.data.repository

import android.content.Context
import java.io.File
import top.cyixlq.cymusic.utils.CLog

/**
 * 内嵌封面落地。
 *
 * `Song.cover` 是字符串地址，图片加载库只认 URI；内嵌封面是原始字节，
 * 因此写到应用缓存目录再返回 `file://` 地址。缓存目录可被系统回收，
 * 丢了下次扫描会重新写一遍，不影响正确性。
 */
class LocalCoverStore(private val context: Context) {

    private val dir: File
        get() = File(context.cacheDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    /** @return 可被图片加载库直接使用的本地地址；写入失败返回 null。 */
    fun save(key: String, bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        val file = File(dir, "${sanitize(key)}.img")
        if (file.exists() && file.length() == bytes.size.toLong()) {
            return "file://${file.absolutePath}"
        }
        return runCatching {
            file.writeBytes(bytes)
            "file://${file.absolutePath}"
        }.getOrElse { error ->
            CLog.w(TAG, "save embedded cover failed for $key: ${error.javaClass.simpleName}")
            null
        }
    }

    /** 只允许字母数字与少数符号，避免歌曲 ID 里出现路径分隔符。 */
    private fun sanitize(key: String): String =
        key.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")

    private companion object {
        const val TAG = "LocalCoverStore"
        const val DIR_NAME = "local_cover"
    }
}
