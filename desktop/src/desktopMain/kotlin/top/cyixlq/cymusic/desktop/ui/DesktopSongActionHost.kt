package top.cyixlq.cymusic.desktop.ui

import androidx.compose.runtime.Composable
import top.cyixlq.cymusic.data.LibraryStore
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.SongActionHost
import top.cyixlq.cymusic.ui.download.DownloadQualitySheet
import top.cyixlq.cymusic.ui.switchsource.SwitchSourceSheet

/**
 * 桌面端的 [SongActionHost]。
 *
 * 三个弹层（加入歌单 / 下载音质 / 换源）与 Android 完全共用 —— 它们已经迁进
 * `:shared`，不依赖任何 Android API。差别只在「从自建歌单移除」要拿到库实现：
 * Android 侧走 `AppContainer.library()` 全局单例，桌面没有那个容器，由构造参数注入。
 */
class DesktopSongActionHost(private val library: LibraryStore) : SongActionHost {

    // 用全限定名：成员函数与顶层函数同名，简单名会解析到自己造成无限递归
    // （AndroidSongActionHost 里踩过同一个坑）。
    override fun openAddToPlaylist(songs: List<Song>) =
        top.cyixlq.cymusic.ui.mylist.openAddToPlaylist(songs)

    @Composable
    override fun DownloadSheet(song: Song, onDismiss: () -> Unit) {
        DownloadQualitySheet(song = song, onDismiss = onDismiss)
    }

    @Composable
    override fun SwitchSourceSheet(song: Song, playlistId: Long?, onDismiss: () -> Unit) {
        SwitchSourceSheet(song = song, playlistId = playlistId, onDismiss = onDismiss)
    }

    override suspend fun removeFromPlaylist(playlistId: Long, songs: List<Song>) {
        songs.forEach { library.removeSong(playlistId, it) }
    }
}
