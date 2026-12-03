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
 */
fun openBatchSongs(
    songs: List<Song>,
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
    LocalNavController.get()?.add(Route.BatchSongs(removeFromPlaylistId))
}
