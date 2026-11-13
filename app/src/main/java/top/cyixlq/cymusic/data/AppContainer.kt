package top.cyixlq.cymusic.data

import android.annotation.SuppressLint
import android.content.Context
import top.cyixlq.cymusic.data.local.CyMusicDatabase
import top.cyixlq.cymusic.data.repository.DownloadStore
import top.cyixlq.cymusic.data.repository.LibraryRepository
import top.cyixlq.cymusic.data.repository.LocalMusicStore
import top.cyixlq.cymusic.data.repository.PlaylistImporter
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.repository.SongSourceSwitcher
import top.cyixlq.cymusic.data.repository.ListCache

object AppContainer {

    @Volatile
    private var library: LibraryRepository? = null

    @Volatile
    private var platform: PlatformRepository? = null

    @Volatile
    private var download: DownloadStore? = null

    @Volatile
    private var localMusic: LocalMusicStore? = null

    @Volatile
    private var playlistImporter: PlaylistImporter? = null

    @Volatile
    private var sourceSwitcher: SongSourceSwitcher? = null

    fun initialize(context: Context) {
        val database = CyMusicDatabase.get(context)
        library = LibraryRepository(database.playlistDao())
        download = DownloadStore(database.downloadTaskDao())
        localMusic = LocalMusicStore(database.localSongDao())
        platform = PlatformRepository(cache = ListCache(PreferenceStringStore))
        playlistImporter = PlaylistImporter(platform!!)
        sourceSwitcher = SongSourceSwitcher(platform!!)
    }

    fun library(): LibraryRepository =
        library ?: error("AppContainer not initialized")

    fun platform(): PlatformRepository =
        platform ?: error("AppContainer not initialized")

    fun download(): DownloadStore =
        download ?: error("AppContainer not initialized")

    fun localMusic(): LocalMusicStore =
        localMusic ?: error("AppContainer not initialized")

    fun playlistImporter(): PlaylistImporter =
        playlistImporter ?: error("AppContainer not initialized")

    fun sourceSwitcher(): SongSourceSwitcher =
        sourceSwitcher ?: error("AppContainer not initialized")

    @SuppressLint("StaticFieldLeak")
    @Volatile
    private var desktopLyric: top.cyixlq.cymusic.desktoplyric.DesktopLyricCoordinator? = null

    /** 桌面歌词悬浮窗协调器（技术方案 13，应用级单例）。 */
    fun desktopLyric(context: Context): top.cyixlq.cymusic.desktoplyric.DesktopLyricCoordinator =
        desktopLyric ?: synchronized(this) {
            desktopLyric ?: top.cyixlq.cymusic.desktoplyric.DesktopLyricCoordinator(context.applicationContext)
                .also { desktopLyric = it }
        }
}
