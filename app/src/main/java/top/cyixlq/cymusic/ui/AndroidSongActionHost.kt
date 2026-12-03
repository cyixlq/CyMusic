package top.cyixlq.cymusic.ui

import androidx.compose.runtime.Composable
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.download.DownloadQualitySheet
import top.cyixlq.cymusic.ui.switchsource.SwitchSourceSheet

/** [SongActionHost] 的 Android 实现：转给现有的三个功能页。 */
object AndroidSongActionHost : SongActionHost {
    // 用全限定名调用：成员函数同名，简单名会解析到自身造成无限递归。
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
        val library = top.cyixlq.cymusic.data.AppContainer.library()
        songs.forEach { library.removeSong(playlistId, it) }
    }
}
