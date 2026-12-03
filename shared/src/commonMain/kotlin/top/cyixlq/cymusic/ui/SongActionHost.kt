package top.cyixlq.cymusic.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import top.cyixlq.cymusic.model.bean.Song

/**
 * 歌曲菜单里三个「跳出去」的动作。
 *
 * 它们各自是一整个功能页（下载音质选择、换源、加入歌单），迁移顺序上排在
 * 列表组件之后。先用这层接口把调用点解耦，等那些页也进了 shared 再收回默认实现。
 */
interface SongActionHost {
    /** 打开「加入歌单」页。 */
    fun openAddToPlaylist(songs: List<Song>)

    /** 下载音质选择弹层。 */
    @Composable
    fun DownloadSheet(song: Song, onDismiss: () -> Unit)

    /** 换源弹层。 */
    @Composable
    fun SwitchSourceSheet(song: Song, playlistId: Long?, onDismiss: () -> Unit)

    /** 从自建歌单里移除若干首（批量页用）。 */
    suspend fun removeFromPlaylist(playlistId: Long, songs: List<Song>)
}

/** 默认实现什么都不做：只有平台注入后才真正可用。 */
private object NoopSongActionHost : SongActionHost {
    override fun openAddToPlaylist(songs: List<Song>) = Unit

    @Composable
    override fun DownloadSheet(song: Song, onDismiss: () -> Unit) = Unit

    @Composable
    override fun SwitchSourceSheet(song: Song, playlistId: Long?, onDismiss: () -> Unit) = Unit

    override suspend fun removeFromPlaylist(playlistId: Long, songs: List<Song>) = Unit
}

val LocalSongActionHost = staticCompositionLocalOf<SongActionHost> { NoopSongActionHost }
