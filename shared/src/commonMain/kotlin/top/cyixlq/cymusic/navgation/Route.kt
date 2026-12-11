package top.cyixlq.cymusic.navgation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

sealed class Route: NavKey {

    /**
     * 首页（歌单 / 榜单 / 搜索 / 我的 四个页签）。
     *
     * [tab] 携带当前页签序号，因为导航栏被提到了 `AppNav` 层：
     * 它要包住整个 `NavDisplay`，才能让侧栏贯穿整个窗口而不是只占列表窗格。
     * 页签是首页的状态，所以由路由参数承载，而不是藏在 `HomeScreen` 内部。
     *
     * 用 Int 而不是 enum，是为了让路由保持纯数据、旧默认值（0）行为不变。
     */
    @Serializable
    data class Home(val tab: Int = 0) : Route()

    @Serializable
    data object Player : Route()

    @Serializable
    data object Search : Route()

    /** 平台歌单详情；参数只携带平台与 ID（R3 需求 8）。 */
    @Serializable
    data class PlaylistDetail(val platform: String, val playlistId: String) : Route()

    /** 自建歌单详情；路由传参为字符串，入页转 Long（UI 规格 v1.3）。 */
    @Serializable
    data class MyPlaylistDetail(val playlistId: Long) : Route()

    @Serializable
    data object Settings : Route()

    /** 榜单详情；榜单名与更新说明一并带上，避免详情页再查列表（Q22 已解除暂缓）。 */
    @Serializable
    data class BoardDetail(
        val platform: String,
        val boardId: String,
        val boardName: String,
        val boardCover: String? = null,
        val boardUpdateNote: String? = null,
    ) : Route()

    /** 本地 / 下载（我的 → 本地）：两个页签共用一页。 */
    @Serializable
    data object LocalMusic : Route()

    /** 歌曲筛选页；列表数据经 SongFilterSnapshot 携带（内存里已有的列表，不进路由）。 */
    @Serializable
    data object SongFilter : Route()

    /** 「添加到歌单」页；歌曲经 AddToPlaylistSnapshot 携带。 */
    @Serializable
    data object AddToPlaylist : Route()

    /** 多选页；仅本地歌单（自建 / 导入副本）传入 removeFromPlaylistId。 */
    @Serializable
    data class BatchSongs(val removeFromPlaylistId: Long? = null) : Route()

    /**
     * 批量换源页：先搜索、再逐条复核、最后一次性写库。
     *
     * 只对本地歌单开放——换源要改写本地记录，在线歌单/榜单/搜索结果是只读的服务端数据。
     */
    @Serializable
    data class BatchSwitch(val playlistId: Long) : Route()

    /** 关于与使用声明（Q17）。 */
    @Serializable
    data object About : Route()

    /** 状态栏歌词二级设置页。 */
    @Serializable
    data object DesktopLyricSettings : Route()

    /**
     * 第三栏的空态哨兵。
     *
     * 宽屏下它常驻在首页之上，让第三栏有一个**真实的 NavEntry** 而不是靠
     * `ListDetailSceneStrategy.listPane(detailPlaceholder = …)` 的兜底。
     * 窄屏时由壳层移除（否则它会作为普通整页渲染成一片空白）。
     *
     * **为什么仍然要这个哨兵**：实测（adaptive 1.3.0，1280dp，栈只有 `[Home]`）
     * 兜底 `detailPlaceholder` 确实会渲染——策略在宽屏下给 Primary 也分了分区，
     * `paneCount == 2`，所以 `calculateScene` 不返回 null。也就是说计划里
     * 「宽屏必须靠哨兵否则占位不显示」的推断在当前版本上**不成立**。
     * 哨兵保留的理由有三条：
     * 1. 兜底不保证跨版本稳定，`paneCount` 的算法属于实现细节；
     * 2. 第三栏的返回语义需要一条留在栈里的条目，见 `maintainDetailSentinel`；
     * 3. Task 3 的 `openAsDetail` 约定「清空到 Home」，需要哨兵这个概念存在。
     *
     * 代价：宽屏下按一次后退会先弹掉哨兵（界面无可见变化，兜底立刻补位）。
     */
    @Serializable
    data object DetailPlaceholder : Route()

}