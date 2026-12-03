package top.cyixlq.cymusic.download

import top.cyixlq.cymusic.model.PLATFORM
import top.cyixlq.cymusic.model.UA
import top.cyixlq.cymusic.model.USER_AGENT
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * 下载流程里与平台无关的部分。
 *
 * Android 的 `DownloadWorker`（WorkManager）与桌面的下载协程共用这里：
 * 降级候选、HTTP 拉取、音频类型判定——各写一份必然在「降级顺序」和
 * 「哪些 CDN 要什么头」上分叉。
 */
object DownloadCore {

    /**
     * 候选音质列表。
     *
     * 不降级时只返回首选；允许降级时先按「首选及其更低档」排序，
     * 若一个都没有（首选已是最低档且不可用）再向上取一档。
     * 候选只保留歌曲声明可用的音质，避免明知不可用还发请求。
     */
    fun candidatesFor(song: Song, preferred: Quality, allowDowngrade: Boolean): List<Quality> {
        if (!allowDowngrade) return listOf(preferred)
        val declared = song.availableQualities.toSet()
        val ladder = Quality.entries
        val index = ladder.indexOf(preferred)
        val downward = ladder.drop(index).filter { it in declared }
        if (downward.isNotEmpty()) return downward
        // 无更低可用时向上回退一级。
        return listOfNotNull(ladder.getOrNull(index - 1)?.takeIf { it in declared })
            .ifEmpty { listOf(preferred) }
    }

    /** 音质 → MIME 类型。 */
    fun mimeTypeOf(quality: String): String =
        if (quality == "flac" || quality == "flac24bit") "audio/flac" else "audio/mpeg"

    /**
     * 构造下载请求头。
     *
     * 与播放链路的 `DefaultHttpDataSource` 保持一致：多数 CDN 会校验 UA 与来源页，
     * 只带 OkHttp 默认 UA 会被直接 reset（实测 `car-lw.kuwo.cn`）。
     */
    fun requestHeaders(): Map<String, String> = mapOf(
        "User-Agent" to USER_AGENT,
        "Sec-Ch-Ua" to UA,
        "Sec-Ch-Ua-Platform" to PLATFORM,
    )

    /**
     * 内容类型是否可接受：明确非音频且非 octet-stream 时拒绝。
     *
     * 部分 CDN 返回 `application/octet-stream`，那其实是正常的音频流；
     * 只有明确声明了别的类型（比如 `text/html` 的错误页）才该拒。
     */
    fun isAcceptableContentType(contentType: String): Boolean {
        if (contentType.isBlank()) return true
        if (contentType.startsWith("audio/")) return true
        return contentType.contains("octet-stream", ignoreCase = true)
    }
}
