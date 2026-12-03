package top.cyixlq.cymusic.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import top.cyixlq.cymusic.data.LocalMusicStoreApi
import top.cyixlq.cymusic.data.local.LocalSongDao
import top.cyixlq.cymusic.data.local.LocalSongEntity
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

/**
 * 本地音乐存储（v5）。
 *
 * 界面只读这张表，进程重启不重新扫描媒体库；只有用户点「扫描歌曲」才写入新结果。
 *
 * 阶段 6 起实现共享接口 [LocalMusicStoreApi]：三个仓储里唯一没有实体泄漏的一个，
 * 方法本来就只收发 `Song`，抽接口对实现是纯粹的声明追加。
 */
class LocalMusicStore(
    private val dao: LocalSongDao,
    private val now: () -> Long = { System.currentTimeMillis() },
) : LocalMusicStoreApi {

    override fun observeAll(): Flow<List<Song>> =
        dao.observeAll().map { rows -> rows.map { it.toSong() } }

    override suspend fun count(): Int = dao.count()

    /** 用本次扫描结果覆盖整张表；返回写入条数。 */
    override suspend fun replaceAll(songs: List<Song>): Int {
        val timestamp = now()
        dao.replaceAll(songs.map { it.toEntity(timestamp) })
        return songs.size
    }

    override suspend fun delete(song: Song) = dao.delete(song.id)
}

/** 实体 → 公用歌曲实体；本地文件不带平台音质，`availableQualities` 留空。 */
internal fun LocalSongEntity.toSong(): Song = Song(
    platform = Platform.LOCAL,
    id = songId,
    name = name,
    artist = artist,
    album = album,
    duration = duration,
    cover = cover,
    availableQualities = emptyList(),
    localUri = localUri,
)

internal fun Song.toEntity(scannedAt: Long): LocalSongEntity = LocalSongEntity(
    songId = id,
    name = name,
    artist = artist,
    album = album,
    duration = duration,
    cover = cover,
    localUri = localUri.orEmpty(),
    scannedAt = scannedAt,
)
