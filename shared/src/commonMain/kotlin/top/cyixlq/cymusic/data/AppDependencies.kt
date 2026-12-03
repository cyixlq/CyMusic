package top.cyixlq.cymusic.data

import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PlaylistImporter
import top.cyixlq.cymusic.data.repository.SongSourceSwitcher

/**
 * 应用级依赖容器，构造注入。
 *
 * 替代原先的 `AppContainer` 全局单例：那个对象在 `initialize(context)` 里
 * 直接 `new` 出所有 repository，导致 ViewModel 必须读全局状态、无法跨端复用。
 *
 * 现在由平台入口（Android 的 `CyMusicApp`、桌面的 `main`）各自组装一份，
 * ViewModel 从构造参数拿依赖。
 *
 * 六个字段分两类：
 * - 平台数据（[platform] / [playlistImporter] / [sourceSwitcher]）已经在 commonMain，
 *   两端实现完全共用；
 * - 本地持久化（[library] / [download] / [localMusic]）在 Android 侧背后是 Room，
 *   桌面端用内存实现，接口定义在这里是为了让界面层不区分平台。
 */
class AppDependencies(
    val platform: PlatformRepository,
    val playlistImporter: PlaylistImporter,
    val sourceSwitcher: SongSourceSwitcher,
    val library: LibraryStore,
    val download: DownloadStoreApi,
    val localMusic: LocalMusicStoreApi,
)
