package top.cyixlq.cymusic.cache

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * 媒体缓存单例（技术方案 8.1）。
 *
 * 同一目录只允许一个 [SimpleCache] 实例，因此必须是应用级单例；
 * 索引库为 Media3 的 `exoplayer_internal.db`，与 Room 的 `cymusic.db` 分离。
 */
@UnstableApi
object MediaCache {

    private const val CACHE_DIR_NAME = "media"

    @Volatile
    private var instance: SimpleCache? = null

    @Volatile
    var evictor: SongLruEvictor? = null
        private set

    fun get(context: Context, maxBytes: Long): SimpleCache =
        instance ?: synchronized(this) {
            instance ?: create(context.applicationContext, maxBytes).also { instance = it }
        }

    private fun create(context: Context, maxBytes: Long): SimpleCache {
        val songEvictor = SongLruEvictor(maxBytes)
        evictor = songEvictor
        return SimpleCache(
            File(context.cacheDir, CACHE_DIR_NAME),
            songEvictor,
            StandaloneDatabaseProvider(context),
        )
    }

    /** 设置页调低上限后立即生效（技术方案 8.3）。 */
    fun updateMaxBytes(bytes: Long) {
        evictor?.updateMaxBytes(bytes)
    }

    /** 播放层在切歌时告知当前歌曲键，淘汰时跳过。 */
    fun protectCurrentSong(key: String?) {
        evictor?.protect(key)
    }

    /** 清除全部缓存；返回清除前的字节总量（技术方案 8.4）。 */
    fun clear(context: Context, maxBytes: Long): Long {
        val cache = get(context, maxBytes)
        val cleared = cache.cacheSpace
        cache.keys.toList().forEach { key -> cache.removeResource(key) }
        return cleared
    }

    fun sizeBytes(context: Context, maxBytes: Long): Long = get(context, maxBytes).cacheSpace

    /** 仅供测试与重启场景使用；正常流程不调用。 */
    fun release() {
        synchronized(this) {
            instance?.release()
            instance = null
            evictor = null
        }
    }
}
