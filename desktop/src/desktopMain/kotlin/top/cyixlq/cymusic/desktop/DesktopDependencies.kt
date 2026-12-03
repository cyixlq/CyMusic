package top.cyixlq.cymusic.desktop

import top.cyixlq.cymusic.data.AppDependencies
import top.cyixlq.cymusic.data.repository.DownloadStore
import top.cyixlq.cymusic.data.repository.LibraryRepository
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.LocalMusicStore
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PlaylistImporter
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.repository.SongSourceSwitcher
import top.cyixlq.cymusic.model.bean.Song

/**
 * 桌面端的依赖组装。
 *
 * 三个本地存储先用内存实现——阶段 7 会把 Room 换成 KMP 版（`BundledSQLiteDriver`），
 * 届时这里的实现直接替换，界面层不用动。接口本来就是为这一刻准备的。
 */
fun desktopDependencies(): AppDependencies {
    val platform = PlatformRepository(cache = ListCache(PreferenceStringStore))
    // 阶段 7：改用真库。实体/DAO/迁移都在 :shared 的 commonMain，
    // 桌面侧只提供 BundledSQLiteDriver 建的实例。
    val database = top.cyixlq.cymusic.desktop.data.DesktopDatabase.get()
    return AppDependencies(
        platform = platform,
        playlistImporter = PlaylistImporter(platform),
        sourceSwitcher = SongSourceSwitcher(platform),
        library = LibraryRepository(database.playlistDao()),
        download = DownloadStore(database.downloadTaskDao()),
        localMusic = LocalMusicStore(database.localSongDao()),
    )
}

/** `平台:ID` 相等即同一首歌；歌单内去重与替换都按这个判定。 */
private fun Song.sameAs(other: Song): Boolean =
    platform == other.platform && id == other.id
