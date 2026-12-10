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
import top.cyixlq.cymusic.source.PlayUrlResolver
import top.cyixlq.cymusic.source.buildMusicInfo
import top.cyixlq.cymusic.ui.DownloadPlatform
import top.cyixlq.cymusic.utils.CLog
import top.cyixlq.cymusic.desktop.toPlayableUri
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
 *
 * [engine] 是**独立于播放**的实例（见 `DesktopPlaybackHost.downloadEngine`），
 * 没有任何人替它启动，所以解析前必须自己调 [PlayUrlResolver.start]——
 * 漏掉这一步时 `resolve` 会干等满初始化超时再失败，表现为「进度恒 0」。
 */
class DesktopDownloader(
    private val store: DownloadStoreApi,
    private val engine: PlayUrlResolver,
    private val scope: CoroutineScope,
    /**
     * 下载落盘目录。默认 `~/Music/CyMusic`，不存在时创建。
     *
     * 做成参数只为单测：真实路径会在用户的 home 下建目录，测试不该有这种副作用。
     */
    private val outputDir: File = File(System.getProperty("user.home"), "Music/CyMusic"),
) : DownloadPlatform {

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** 下载目录（含 `mkdirs()`），首次使用时创建。 */
    private fun ensureOutputDir(): File = outputDir.apply { mkdirs() }

    override fun enqueue(song: Song, quality: Quality) {
        scope.launch { download(song, quality) }
    }

    /**
     * 真正的下载流程。
     *
     * 对测试暴露（`internal`）而不是只能经 [enqueue] 走协程：单测要能确定性地
     * 等它跑完、再断言 `store` 收到的调用序列。
     */
    internal suspend fun download(song: Song, quality: Quality) = withContext(Dispatchers.IO) {
        val platform = song.platform.id
        store.enqueue(song, quality, DownloadFileNames.fileName(song, quality), System.currentTimeMillis())
        // 先把任务置为「下载中」：UI 立刻能看到这一条，即使马上失败也有明确的失败态，
        // 而不是闪一下还在「排队中」。
        store.updateProgress(song, quality, DownloadStatus.RUNNING, 0)

        // 下载引擎与播放引擎是两个实例，播放那边只启动自己的那个。这里不启动的话
        // `resolve` 会在 initLatch 上等满整个初始化超时，进度永远停在 0。
        // `start()` 幂等（已启动直接返回既有状态），不需要自己再记一个「调过没」。
        if (!runCatching { engine.start() }.getOrDefault(false)) {
            return@withContext store.fail(song, quality, ENGINE_NOT_READY)
        }

        val request = buildMusicInfo(song, platform)
        // 三种失败分开写：引擎没起来、解析等满超时、插件明确拒绝。
        // 用户据此能判断是「重试一下就好」还是「这首就是没有音源」。
        val resolved = when (val result = engine.resolve(platform, quality.id, request, URL_TIMEOUT_MS)) {
            is PlayUrlResult.Success -> result.url
            PlayUrlResult.Timeout -> return@withContext store.fail(song, quality, "解析超时，下载失败")
            is PlayUrlResult.Failed -> return@withContext store.fail(song, quality, "解析失败：${result.reason}")
        }

        val fileName = DownloadFileNames.fileName(song, quality)
        val target = File(ensureOutputDir(), fileName)
        val temp = File(ensureOutputDir(), "$fileName.part")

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
                // OkHttp 5 起 `Response.body` 非空，原来的 `?: fail("响应为空")` 分支不可达。
                val body = response.body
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
        store.complete(song, quality, target.toPlayableUri(), target.length())
        CLog.i(TAG, "downloaded: ${target.absolutePath}")
    }

    override suspend fun deleteFile(song: Song): Boolean = withContext(Dispatchers.IO) {
        val fileName = DownloadFileNames.fileName(song, Quality.K320)
        File(ensureOutputDir(), fileName).delete()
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

        /** 引擎没起来（插件加载失败、初始化超时等）。与「解析失败」区分开。 */
        const val ENGINE_NOT_READY = "音源引擎未就绪，下载失败"
    }
}
