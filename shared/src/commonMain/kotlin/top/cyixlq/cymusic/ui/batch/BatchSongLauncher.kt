package top.cyixlq.cymusic.ui.batch

import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route

object BatchSongSnapshot {
    var songs: List<Song> = emptyList()

    /** 是否来自本地/下载页（决定底部条是否提供下载入口）。 */
    var localLibrary: Boolean = false

    /** 进入多选页的入口上下文：决定是否提供「批量换源」。 */
    var entry: BatchEntry = BatchEntry.Online
}

/**
 * 多选页的来源入口。
 *
 * 「批量换源」只对**本地歌单**（自建歌单、导入的在线歌单副本）有意义：
 * 那里才有可改写的本地记录。在线歌单、榜单、搜索结果都是服务端只读数据，
 * 换了源无处落地；本地/下载页的文件只有一份音频，同样没有可换的对象。
 */
enum class BatchEntry {
    /** 在线歌单 / 榜单 / 搜索结果：只读。 */
    Online,

    /** 本地歌单（自建或导入副本）：可换源、可移除。 */
    LocalPlaylist,

    /** 本地 / 下载页：文件已在设备上，没有其它音源可换。 */
    LocalLibrary,
}

/**
 * 打开多选页。
 *
 * [localLibrary] 表示这批歌来自「本地 / 下载」页：底部条只提供
 * 「添加到歌单」「加入播放队列」，不再出现下载（文件已在设备上）。
 * 显隐必须由入口决定而不是由勾选状态推导——未勾选时选中集合为空，
 * 用 `none { it.isLocalFile }` 判断会得到 true，导致按钮忽隐忽现。
 *
 * [asChild] 表示**入口在哪一层**（spec §4.5）：
 * - `true`：从第三栏的详情页进多选 → 多选页在第三栏内**入栈**，返回能回到那个详情。
 *   这是**当前全部 6 个调用方**的形态。
 * - `false`：从内容页的操作行进多选 → 多选页**替换第三栏**。
 *   暂无生产调用方，由 `BatchSongEntryPaneTest.contentPageEntryReplacesThirdPane` 守住行为。
 *
 * 参数**没有默认值**：哪种语义正确取决于调用方所在的层级，给一个默认值只会让
 * 另一个分支在没有真实调用方的情况下长期存在。传错的表现是返回到错误的层级
 * （要么第三栏详情被弹掉，要么多选页退出后落到一个已无意义的中间页）。
 */
fun openBatchSongs(
    songs: List<Song>,
    /**
     * 是否在第三栏内入栈。
     *
     * **没有默认值**：现有 6 个调用方全在第三栏页面里（歌单/榜单/自建歌单详情、本地、
     * 搜索），因此都是 `true`。留一个 `false` 默认值等于留一个没有被任何生产代码
     * 走过、也没有测试覆盖的分支。将来若出现内容页入口（例如首页列表直接多选），
     * 再加参数或拆函数，届时这个分支会有真实调用方。
     */
    asChild: Boolean,
    removeFromPlaylistId: Long? = null,
    localLibrary: Boolean = false,
) {
    BatchSongSnapshot.songs = songs
    BatchSongSnapshot.localLibrary = localLibrary
    BatchSongSnapshot.entry = when {
        localLibrary -> BatchEntry.LocalLibrary
        removeFromPlaylistId != null -> BatchEntry.LocalPlaylist
        else -> BatchEntry.Online
    }
    val route = Route.BatchSongs(removeFromPlaylistId)
    if (asChild) LocalNavController.openAsChild(route) else LocalNavController.openAsDetail(route)
}
