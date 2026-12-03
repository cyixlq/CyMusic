package top.cyixlq.cymusic.desktop.download

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import top.cyixlq.cymusic.data.DownloadStoreApi
import top.cyixlq.cymusic.data.toSong
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.download.DownloadCore
import top.cyixlq.cymusic.download.DownloadFileNames
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.source.PlayUrlResult
import top.cyixlq.cymusic.source.SourceEngine
import top.cyixlq.cymusic.source.buildMusicInfo
import top.cyixlq.cymusic.ui.DownloadPlatform
import top.cyixlq.cymusic.utils.CLog
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 桌面端下载：直写文件系统。
 *
 * 与 Android 的区别只在最后落盘那一步——Android 走 MediaStore 让系统索引，
 * 桌面直接把文件写进 `~/Music/CyMusic/`，没有「媒体库」这个概念。
 *
 * 去掉 WorkManager 是刻意的：桌面端不需要进程被杀后由系统重新调度；
 * 应用级协程作用域够用，且能直接观察进度。
 */
class DesktopDownloader(
    private val store: DownloadStoreApi,
    private val engine: SourceEngine,
    private val scope: CoroutineScope,
) : DownloadPlatform {

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** 下载目录：`~/Music/CyMusic`，不存在时创建。 */
    private val outputDir: File
        get() = File(System.getProperty("user.home"), "Music/CyMusic").apply { mkdirs() }

    override fun enqueue(song: Song, quality: Quality) {
        scope.launch { download(song, quality) }
    }

    private suspend fun download(song: Song, quality: Quality) = withContext(Dispatchers.IO) {
        val platform = song.platform.id
        store.enqueue(song, quality, DownloadFileNames.fileName(song, quality), System.currentTimeMillis())
        store.updateProgress(song, quality, DownloadStatus.RUNNING, 0)

        val request = buildMusicInfo(song, platform)
        val resolved = when (val result = engine.resolve(platform, quality.id, request, URL_TIMEOUT_MS)) {
            is PlayUrlResult.Success -> result.url
            PlayUrlResult.Timeout -> return@withContext store.fail(song, quality, "解析超时")
            is PlayUrlResult.Failed -> return@withContext store.fail(song, quality, result.reason)
        }

        val fileName = DownloadFileNames.fileName(song, quality)
        val target = File(outputDir, fileName)
        val temp = File(outputDir, "$fileName.part")

        val failure = runCatching {
            val httpRequest = Request.Builder()
                .url(resolved)
                // 与播放链路同一套头：多数 CDN 会校验，缺了直接 reset。
                .apply { DownloadCore.requestHeaders().forEach { (k, v) -> header(k, v) } }
                .get()
                .build()
            http.newCall(httpRequest).execute().use { response ->
                if (!response.isSuccessful) return@withContext store.fail(song, quality, "HTTP ${response.code}")
                val contentType = response.header("Content-Type").orEmpty()
                if (!DownloadCore.isAcceptableContentType(contentType)) {
                    return@withContext store.fail(song, quality, "not audio: $contentType")
                }
                val body = response.body ?: return@withContext store.fail(song, quality, "响应为空")
                body.byteStream().use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = 0L
                        val total = body.contentLength()
                        var lastPercent = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            if (total > 0) {
                                val percent = (copied * 100 / total).toInt().coerceIn(0, 99)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    store.updateProgress(song, quality, DownloadStatus.RUNNING, percent)
                                }
                            }
                        }
                    }
                }
            }
            null
        }.getOrElse { it.message ?: it::class.simpleName ?: "下载失败" }

        if (failure != null) {
            temp.delete()
            store.fail(song, quality, failure)
            return@withContext
        }
        if (!temp.exists() || temp.length() <= 0L) {
            temp.delete()
            return@withContext store.fail(song, quality, "下载内容为空")
        }
        // 用文件 URI 作为 mediaUri，与 Android 的 content:// 同一语义：
        // 播放层见到它就直读本地文件，不再走插件解析。
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            temp.delete()
            return@withContext store.fail(song, quality, "写入目标文件失败")
        }
        store.complete(song, quality, target.toURI().toString(), target.length())
        CLog.i(TAG, "downloaded: ${target.absolutePath}")
    }

    override suspend fun deleteFile(song: Song): Boolean = withContext(Dispatchers.IO) {
        val fileName = DownloadFileNames.fileName(song, Quality.K320)
        File(outputDir, fileName).delete()
    }

    override suspend fun retry(task: top.cyixlq.cymusic.data.DownloadTask) {
        val quality = Quality.entries.firstOrNull { it.id == task.quality } ?: return
        enqueue(task.toSong(), quality)
    }

    override suspend fun isTaskAlive(task: top.cyixlq.cymusic.data.DownloadTask): Boolean = true

    override suspend fun removeDownloadedFile(mediaUri: String?): Boolean = withContext(Dispatchers.IO) {
        if (mediaUri.isNullOrBlank()) return@withContext true
        runCatching { File(java.net.URI(mediaUri)).delete() }.getOrDefault(true)
    }

    private companion object {
        const val TAG = "DesktopDownloader"
        const val URL_TIMEOUT_MS = 20_000L
    }
}
