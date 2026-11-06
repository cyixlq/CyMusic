package top.cyixlq.cymusic.source

import org.json.JSONObject

interface PlayUrlSource {
    fun resolve(platform: String, quality: String, musicInfo: JSONObject, timeoutMillis: Long): PlayUrlResult
}

sealed interface PlayUrlResult {
    data class Success(val url: String) : PlayUrlResult
    data object Timeout : PlayUrlResult
    data class Failed(val reason: String) : PlayUrlResult
}

internal fun validatePlayUrl(url: String?): PlayUrlResult {
    if (url.isNullOrBlank()) return PlayUrlResult.Failed("empty url")
    if (url.length > MAX_PLAY_URL_LENGTH) return PlayUrlResult.Failed("url too long")
    val lower = url.lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
        return PlayUrlResult.Failed("non-http url")
    }
    return PlayUrlResult.Success(url)
}

private const val MAX_PLAY_URL_LENGTH = 2048
