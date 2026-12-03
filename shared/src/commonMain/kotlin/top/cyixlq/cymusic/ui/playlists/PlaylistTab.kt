package top.cyixlq.cymusic.ui.playlists

import top.cyixlq.cymusic.model.bean.PlaylistSort

/**
 * 歌单页的页签。
 *
 * 分成两类而不是继续用「排序 + 可附标签」：
 * 标签筛选出来的是一份**独立的分类歌单**，不是该排序下的子集——
 * 酷我的 `getTagPlayList` 对排序参数完全不敏感（带 order=new/hot 返回同一份数据），
 * QQ 音乐的 `get_category_content` 里 `titleid` 就是分类或标签，两者互斥，
 * 只有酷狗的 `getSpecial?c=标签&t=6/7` 真的能在标签下再分最新最热。
 * 因此把标签做成末尾一个独立页签，页签文字表示当前分类，而不是挂在「最新」后面。
 */
sealed interface PlaylistTab {

    /** 平台的排序页签（最新 / 最热 / 推荐，取决于平台能力）。 */
    data class Sort(val sort: PlaylistSort) : PlaylistTab

    /** 分类标签页签：自己一份列表，与排序无关。 */
    data object Tags : PlaylistTab
}
