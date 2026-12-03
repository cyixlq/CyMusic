package top.cyixlq.cymusic.data

import android.annotation.SuppressLint
import android.content.Context
import top.cyixlq.cymusic.data.local.AndroidDatabase
import top.cyixlq.cymusic.data.local.CyMusicDatabase
import top.cyixlq.cymusic.data.repository.DownloadStore
import top.cyixlq.cymusic.data.repository.LibraryRepository
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.LocalMusicStore
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PlaylistImporter
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.repository.SongSourceSwitcher

/**
 * Android 侧的应用级依赖容器。
 *
 * 阶段 6 起它不再是「什么都自己 new 的全局单例」，而只是 [AppDependencies] 的
 * Android 组装点：Room 的创建、平台仓库的缓存后端都在这里接上，容器本身在 `:shared`。
 *
 * **旧的访问器（[library] / [platform] / …）仍然保留**，作为过渡：
 * 12 个 ViewModel 现在还直接读它们，Task 2 改成构造注入后这些访问器才能删。
 * 它们一律转发到 [dependencies]，保证过渡期内「旧入口」与「新容器」拿到的是同一批实例
 * ——如果哪天两者各建一份，播放快照和列表缓存会各写各的。
 */
object AppContainer {

    @Volatile
    private var deps: AppDependencies? = null

    fun initialize(context: Context) {
        val database = AndroidDatabase.get(context)
        val platform = PlatformRepository(cache = ListCache(PreferenceStringStore))
        deps = AppDependencies(
            platform = platform,
            playlistImporter = PlaylistImporter(platform),
            sourceSwitcher = SongSourceSwitcher(platform),
            library = LibraryRepository(database.playlistDao()),
            download = DownloadStore(database.downloadTaskDao()),
            localMusic = LocalMusicStore(database.localSongDao()),
        )
    }

    fun dependencies(): AppDependencies = deps ?: error("AppContainer not initialized")

    // ---- 过渡期访问器：Task 2 把 ViewModel 改成构造注入后删除 ----

    fun library(): LibraryStore = dependencies().library

    fun platform(): PlatformRepository = dependencies().platform

    fun download(): DownloadStoreApi = dependencies().download

    fun localMusic(): LocalMusicStoreApi = dependencies().localMusic

    fun playlistImporter(): PlaylistImporter = dependencies().playlistImporter

    fun sourceSwitcher(): SongSourceSwitcher = dependencies().sourceSwitcher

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
