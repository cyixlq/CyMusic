package top.cyixlq.cymusic.data

import kotlinx.coroutines.flow.Flow
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * 下载任务的读写契约。
 *
 * 与 [LibraryStore] 同理：`DownloadStore` 持有 Room 的 `DownloadTaskDao` 与
 * `DownloadTaskEntity`，接口层统一换成共享 DTO `DownloadTask`。
 *
 * 下载列表与其它歌曲列表同构，`List<DownloadTask>` 经 `toSong()` 即可渲染与播放，
 * 播放地址用 `mediaUri`（本地），不需要再经过插件解析。
 */
interface DownloadStoreApi {

    /** 全部下载任务，按入队时间倒序。 */
    fun observeAll(): Flow<List<DownloadTask>>

    /** 某首歌的各音质任务。 */
    fun observeBySong(song: Song): Flow<List<DownloadTask>>

    suspend fun find(song: Song, quality: Quality): DownloadTask?

    suspend fun isDownloaded(song: Song, quality: Quality): Boolean

    /** 某首歌是否有任一音质下载完成。 */
    suspend fun isDownloadedAnyQuality(song: Song): Boolean

    /** 入队：覆盖同键的旧任务（重新下载同一音质时重置进度）。 */
    suspend fun enqueue(song: Song, quality: Quality, fileName: String, createdAt: Long)

    suspend fun updateProgress(song: Song, quality: Quality, status: String, progress: Int, error: String? = null)

    suspend fun complete(song: Song, quality: Quality, mediaUri: String, sizeBytes: Long)

    suspend fun fail(song: Song, quality: Quality, reason: String)

    suspend fun delete(song: Song, quality: Quality)

    suspend fun deleteBySong(song: Song)
}
