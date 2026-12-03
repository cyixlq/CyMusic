package top.cyixlq.cymusic.data

import kotlinx.coroutines.flow.Flow
import top.cyixlq.cymusic.data.repository.LocalPlaylist
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

/**
 * 本地歌单（自建 + 导入的在线歌单副本）的读写契约。
 *
 * 存在的理由：`LibraryRepository` 直接持有 Room 的 `PlaylistDao`、`PlaylistEntity`，
 * 不能进 `:shared` 的 commonMain；而阶段 6 之后界面层整体搬进 shared，界面只能通过
 * 接口访问它。实体 ↔ 共享类型的转换留在 Android 实现里。
 *
 * **改这个接口时注意**：接口是两端共用的一份形状，Android 实现与后续桌面端的内存实现
 * 必须同时满足；方法签名与既有 `LibraryRepository` 保持一致（只是返回类型换成共享类型），
 * 这样实现类只是多一行 `: LibraryStore`，调用方一行不用改。
 */
interface LibraryStore {

    /** 全部本地歌单，按最近更新倒序。 */
    fun observePlaylists(): Flow<List<LocalPlaylist>>

    /** 单个歌单的名字；歌单被删掉时发 null。 */
    fun observePlaylistName(playlistId: Long): Flow<String?>

    /** 单个歌单的封面；没有封面时为 null。 */
    fun observePlaylistCover(playlistId: Long): Flow<String?>

    /** 歌单内歌曲，按用户排定的顺序。 */
    fun observeSongs(playlistId: Long): Flow<List<Song>>

    /** 这首歌被哪些本地歌单收录（「收藏到歌单」弹窗回显用）。 */
    fun observeMembership(song: Song): Flow<Set<Long>>

    /** @return 新歌单 ID。 */
    suspend fun createPlaylist(name: String): Long

    /** @return true 表示新增，false 表示该歌单已包含这首歌。 */
    suspend fun addSong(playlistId: Long, song: Song): Boolean

    suspend fun removeSong(playlistId: Long, song: Song)

    /**
     * 换源：把歌单里的 [origin] 换成 [target]，保持原来的位置。
     *
     * @return false 表示这首歌不在该歌单里。
     */
    suspend fun replaceSong(playlistId: Long, origin: Song, target: Song): Boolean

    /**
     * 批量换源，一次事务写库。
     *
     * @return 实际替换成功的首数。
     */
    suspend fun replaceSongs(playlistId: Long, pairs: List<Pair<Song, Song>>): Int

    suspend fun renamePlaylist(playlistId: Long, name: String)

    suspend fun deletePlaylist(playlistId: Long)

    /**
     * 单个歌单的元信息（判断是否为导入歌单、拿同步参数）。
     *
     * 返回共享的 [LocalPlaylist] 而不是 Room 实体：调用方只需要 `sourcePlatform` /
     * `sourcePlaylistId`，而实体带着 `@Entity` 注解不能进 shared。
     */
    suspend fun findPlaylist(playlistId: Long): LocalPlaylist?

    /**
     * 导入在线歌单：新建一个本地歌单并把在线歌曲存进去。
     *
     * 同一平台同一在线歌单只导入一次，重复导入时返回已存在的歌单 ID 并追加缺的歌曲。
     * @return 本地歌单 ID。
     */
    suspend fun importPlaylist(
        name: String,
        cover: String?,
        platform: Platform,
        sourcePlaylistId: String,
        songs: List<Song>,
    ): Long

    /**
     * 增量同步：只补在线有、本地没有的歌，不删除本地多出来的。
     *
     * @return 本次新增的歌曲数。
     */
    suspend fun syncPlaylist(playlistId: Long, onlineSongs: List<Song>): Int
}
