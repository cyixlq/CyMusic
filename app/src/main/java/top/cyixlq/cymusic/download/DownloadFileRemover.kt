package top.cyixlq.cymusic.download

import android.content.Context
import android.net.Uri
import java.io.File

/** 删除已下载到公共音乐目录的文件；返回是否确实删除（或本就不存在）。 */
object DownloadFileRemover {

    fun remove(context: Context, mediaUri: String): Boolean {
        val uri = Uri.parse(mediaUri)
        return when (uri.scheme) {
            "content" -> runCatching { context.contentResolver.delete(uri, null, null) >= 0 }
                .getOrDefault(false)
            "file" -> uri.path?.let { path -> File(path).let { !it.exists() || it.delete() } } ?: false
            else -> false
        }
    }
}
