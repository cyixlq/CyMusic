package top.cyixlq.cymusic.data

import kotlinx.coroutines.flow.Flow
import top.cyixlq.cymusic.model.bean.Song

/**
 * 本地音乐（媒体库扫描结果）的读写契约。
 *
 * 界面只读这张表，进程重启不重新扫描媒体库；只有用户点「扫描歌曲」才调 [replaceAll]。
 *
 * 三个 Room 仓储里唯一没有实体泄漏的一个：方法本来就只收发 [Song]，
 * 因此抽出接口对 Android 实现是纯粹的声明追加。
 */
interface LocalMusicStoreApi {

    fun observeAll(): Flow<List<Song>>

    suspend fun count(): Int

    /** 用本次扫描结果覆盖整张表；返回写入条数。 */
    suspend fun replaceAll(songs: List<Song>): Int

    suspend fun delete(song: Song)
}
