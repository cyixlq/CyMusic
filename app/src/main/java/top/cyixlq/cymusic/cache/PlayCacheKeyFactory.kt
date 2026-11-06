package top.cyixlq.cymusic.cache

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheKeyFactory
import top.cyixlq.cymusic.source.PlayCacheKeys

/**
 * 缓存键使用稳定标识（技术方案 7.3）：`平台:ID:音质`，不使用临时播放地址。
 * 这样同一首歌在不同时间解析出的不同地址共用同一份缓存。
 */
@UnstableApi
object PlayCacheKeyFactory : CacheKeyFactory {

    private const val PLAY_URI_SCHEME = "cymusic"
    private const val PLAY_URI_QUALITY_PARAM = "q"

    override fun buildCacheKey(dataSpec: DataSpec): String {
        val uri: Uri = dataSpec.uri
        if (uri.scheme == PLAY_URI_SCHEME) {
            val platform = uri.host
            val songId = uri.lastPathSegment
            val quality = uri.getQueryParameter(PLAY_URI_QUALITY_PARAM)
            if (platform != null && songId != null && quality != null) {
                return PlayCacheKeys.format(platform, songId, quality)
            }
        }
        return dataSpec.key ?: uri.toString()
    }
}
