package top.cyixlq.cymusic.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * 把下载完成的临时文件写入公共音乐目录（技术方案 9.2）。
 *
 * - API 29+：MediaStore.Audio.Media + RELATIVE_PATH，先 IS_PENDING=1，写完置 0。
 * - API 24–28：直接写 Music/CyMusic/ 并触发 MediaScanner。
 */
object MediaStoreWriter {

    sealed interface Result {
        data class Success(val uri: String, val displayPath: String) : Result
        data class Failure(val reason: String) : Result
    }

    fun write(context: Context, tempFile: File, fileName: String, mimeType: String): Result {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            writeViaMediaStore(context, tempFile, fileName, mimeType)
        } else {
            writeLegacy(tempFile, fileName)
        }
    }

    private fun writeViaMediaStore(context: Context, tempFile: File, fileName: String, mimeType: String): Result {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, DownloadFileNames.RELATIVE_DIR)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri: Uri = runCatching { resolver.insert(collection, values) }.getOrNull()
            ?: return Result.Failure("无法创建媒体库条目")

        return runCatching {
            resolver.openOutputStream(uri)?.use { output ->
                tempFile.inputStream().use { input -> input.copyTo(output) }
            } ?: return Result.Failure("无法打开媒体库输出流")

            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            Result.Success(uri.toString(), "${DownloadFileNames.RELATIVE_DIR}/$fileName")
        }.getOrElse { error ->
            try {
                resolver.delete(uri, null, null)
            } catch (_: Throwable) {
                // 清理半成品失败时保留异常原文，不再覆盖原始错误。
            }
            Result.Failure(error.javaClass.simpleName + ": " + (error.message ?: ""))
        }
    }

    @Suppress("DEPRECATION")
    private fun writeLegacy(tempFile: File, fileName: String): Result {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "CyMusic")
        if (!dir.exists() && !dir.mkdirs()) return Result.Failure("无法创建音乐目录")
        val target = File(dir, fileName)
        return runCatching {
            tempFile.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            MediaScannerConnection.scanFile(
                top.cyixlq.cymusic.CyMusicApp.instance,
                arrayOf(target.absolutePath),
                null,
                null,
            )
            Result.Success(Uri.fromFile(target).toString(), target.absolutePath)
        }.getOrElse { error ->
            Result.Failure(error.javaClass.simpleName + ": " + (error.message ?: ""))
        }
    }
}
