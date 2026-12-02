package top.cyixlq.cymusic.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.model.PLATFORM
import top.cyixlq.cymusic.model.UA
import top.cyixlq.cymusic.model.USER_AGENT
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.source.PlayUrlResult
import top.cyixlq.cymusic.source.AndroidSourcePlatform
import top.cyixlq.cymusic.source.SourceEngine
import top.cyixlq.cymusic.source.buildMusicInfo
import top.cyixlq.cymusic.utils.CLog
import top.cyixlq.cymusic.utils.GsonUtil
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 单曲下载任务（技术方案 9.1）。
 *
 * 注意：Worker 无法访问 `MusicPlayerService` 内的引擎实例，因此每次任务自建一个
 * `SourceEngine`。下载是低频操作，这一取舍可接受；若后续出现批量下载需求，
 * 应改为复用应用级引擎单例。
 *
 * 状态与进度写入 `download_task`（v3），下载管理页据此展示排队/下载中/失败。
 * [KEY_ALLOW_DOWNGRADE] 为真时按“优先音质 → 更低音质”逐级尝试（批量下载与播放页下载）。
 */
class DownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val platform = inputData.getString(KEY_PLATFORM) ?: return@withContext Result.failure()
        val songId = inputData.getString(KEY_SONG_ID) ?: return@withContext Result.failure()
        val qualityId = inputData.getString(KEY_QUALITY) ?: return@withContext Result.failure()
        val songJson = inputData.getString(KEY_SONG) ?: return@withContext Result.failure()
        val allowDowngrade = inputData.getBoolean(KEY_ALLOW_DOWNGRADE, false)
        val song = GsonUtil.fromJson<Song>(songJson) ?: return@withContext Result.failure()
        val preferred = qualityOf(qualityId) ?: return@withContext Result.failure()

        val store = AppContainer.download()
        val tempDir = File(applicationContext.cacheDir, "download").apply { mkdirs() }

        store.updateProgress(song, preferred, DownloadStatus.RUNNING, 0)

        val engine = SourceEngine(AndroidSourcePlatform(applicationContext))
        try {
            if (!engine.start()) {
                // 插件引擎启动失败：用 runAttemptCount 限次重试，超限后标记失败。
                // 无限制的 Result.retry() 会让任务永远停在“排队中”，用户看不到任何提示。
                if (runAttemptCount < MAX_ENGINE_RETRIES) {
                    CLog.w(TAG, "engine not ready, retry #${runAttemptCount + 1}")
                    store.updateProgress(song, preferred, DownloadStatus.QUEUED, 0)
                    return@withContext Result.retry()
                }
                val reason = "音源插件启动超时"
                CLog.w(TAG, "engine not ready after $MAX_ENGINE_RETRIES retries, marking failed")
                store.fail(song, preferred, reason)
                return@withContext Result.failure(errorData(reason))
            }
            val request = buildMusicInfo(song, platform)

            // 候选音质：批量下载允许降级（优先 → 更低），单曲下载只试首选。
            val candidates = candidatesFor(song, preferred, allowDowngrade)
            var resolved: Pair<Quality, String>? = null
            var lastReason = "无有效音源"
            for (candidate in candidates) {
                when (val result = engine.resolve(platform, candidate.id, request, URL_TIMEOUT_MS)) {
                    is PlayUrlResult.Success -> {
                        resolved = candidate to result.url
                        break
                    }
                    PlayUrlResult.Timeout -> lastReason = "解析超时"
                    is PlayUrlResult.Failed -> lastReason = result.reason
                }
            }
            if (resolved == null) {
                // 全部候选都失败：标记失败并带上原因，不再重试（降级已试完）。
                CLog.w(TAG, "download url failed: $platform:$songId reason=$lastReason")
                store.fail(song, preferred, if (allowDowngrade) "无有效音源" else lastReason)
                return@withContext Result.failure(errorData(lastReason))
            }

            val (actualQuality, url) = resolved
            CLog.i(TAG, "download resolved: $platform:$songId $qualityId -> ${actualQuality.id}")

            val fileName = DownloadFileNames.fileName(song, actualQuality)
            val tempFile = File(tempDir, "$platform-$songId-${actualQuality.id}.part")
            // 实际音质可能与首选不同，先按实际音质建一条任务，避免进度落在错误的主键上。
            if (actualQuality != preferred) {
                store.enqueue(song, actualQuality, fileName, System.currentTimeMillis())
            }
            store.updateProgress(song, actualQuality, DownloadStatus.RUNNING, 0)

            // 进度按 5% 节流写库（本地 SQLite，开销可忽略）；完成时由 store.complete 写 100。
            var lastPersisted = -5
            val download = fetchToFile(url, tempFile) { percent ->
                setProgressAsync(workDataOf(KEY_PROGRESS to percent))
                if (percent - lastPersisted >= 5) {
                    lastPersisted = percent
                    // fetchToFile 在 IO 线程同步执行，这里同步写库保持调用点简单。
                    kotlinx.coroutines.runBlocking {
                        store.updateProgress(song, actualQuality, DownloadStatus.RUNNING, percent)
                    }
                }
            }
            if (download != null) {
                CLog.w(TAG, "download fetch failed: $download")
                tempFile.delete()
                store.fail(song, actualQuality, download)
                return@withContext Result.failure(errorData(download))
            }

            if (!tempFile.exists() || tempFile.length() <= 0L) {
                tempFile.delete()
                store.fail(song, actualQuality, "下载内容为空")
                return@withContext Result.failure(errorData("empty file"))
            }

            val written = MediaStoreWriter.write(
                context = applicationContext,
                tempFile = tempFile,
                fileName = fileName,
                mimeType = mimeTypeOf(actualQuality.id),
            )
            when (written) {
                is MediaStoreWriter.Result.Failure -> {
                    CLog.w(TAG, "MediaStore write failed: ${written.reason}")
                    tempFile.delete()
                    store.fail(song, actualQuality, written.reason)
                    return@withContext Result.failure(errorData(written.reason))
                }
                is MediaStoreWriter.Result.Success -> {
                    store.complete(song, actualQuality, written.uri, tempFile.length())
                    tempFile.delete()
                    Result.success(
                        workDataOf(
                            KEY_OUTPUT_URI to written.uri,
                            KEY_OUTPUT_QUALITY to actualQuality.id,
                        ),
                    )
                }
            }
        } finally {
            engine.shutdown()
        }
    }

    /**
     * 候选音质列表。
     *
     * 不降级时只返回首选；允许降级时先按“首选及其更低档”排序，
     * 若一个都没有（如首选已是最低档且不可用）再按 D5 向上取一档。
     * 候选只保留歌曲声明可用的音质，避免明知不可用还发请求。
     */
    private fun candidatesFor(song: Song, preferred: Quality, allowDowngrade: Boolean): List<Quality> {
        if (!allowDowngrade) return listOf(preferred)
        val declared = song.availableQualities.toSet()
        val ladder = Quality.entries
        val index = ladder.indexOf(preferred)
        val downward = ladder.drop(index).filter { it in declared }
        if (downward.isNotEmpty()) return downward
        // D5：无更低可用时向上回退一级
        return listOfNotNull(ladder.getOrNull(index - 1)?.takeIf { it in declared })
            .ifEmpty { listOf(preferred) }
    }

    /** @return null 表示成功，否则为错误原因。 */
    private fun fetchToFile(
        url: String,
        target: File,
        onProgress: ((Int) -> Unit)? = null,
    ): String? {
        // 与播放链路的 DefaultHttpDataSource 保持一致：多数 CDN 会校验 UA 与来源页，
        // 只带 OkHttp 默认 UA 会被直接 reset（实测 car-lw.kuwo.cn）。
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Sec-Ch-Ua", UA)
            .header("Sec-Ch-Ua-Platform", PLATFORM)
            .get()
            .build()
        return runCatching {
            HTTP_CLIENT.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return "HTTP ${response.code}"
                val contentType = response.header("Content-Type").orEmpty()
                if (contentType.isNotBlank() && !contentType.startsWith("audio/")) {
                    // 部分 CDN 返回 octet-stream；仅在明确非音频时拒绝。
                    if (!contentType.contains("octet-stream", ignoreCase = true)) {
                        return "not audio: $contentType"
                    }
                }
                val body = response.body ?: return "empty body"
                val total = body.contentLength()
                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = 0L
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
                                    onProgress?.invoke(percent)
                                }
                            }
                        }
                    }
                }
            }
            null
        }.getOrElse { error ->
            target.delete()
            error.javaClass.simpleName + ": " + (error.message ?: "")
        }
    }

    private fun errorData(reason: String) = workDataOf(KEY_OUTPUT_ERROR to reason)

    private fun qualityOf(id: String): Quality? = Quality.entries.firstOrNull { it.id == id }

    private fun mimeTypeOf(quality: String): String =
        if (quality == "flac" || quality == "flac24bit") "audio/flac" else "audio/mpeg"

    companion object {
        private const val TAG = "DownloadWorker"
        private const val URL_TIMEOUT_MS = 20_000L
        /** 插件引擎启动失败的最大重试次数；超过后任务直接置为失败。 */
        private const val MAX_ENGINE_RETRIES = 3
        private const val KEY_OUTPUT_ERROR = "output_error"
        private const val KEY_OUTPUT_URI = "output_uri"
        private const val KEY_OUTPUT_QUALITY = "output_quality"
        private const val KEY_PROGRESS = "progress"

        const val KEY_PLATFORM = "platform"
        const val KEY_SONG_ID = "song_id"
        const val KEY_QUALITY = "quality"
        const val KEY_SONG = "song"
        const val KEY_ALLOW_DOWNGRADE = "allow_downgrade"

        private val HTTP_CLIENT = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
