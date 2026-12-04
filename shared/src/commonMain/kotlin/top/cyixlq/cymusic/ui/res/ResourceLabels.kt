package top.cyixlq.cymusic.ui.res

import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.resources.Res
// 访问器是 Res 的扩展属性，必须按名字 import 才能使用 Res.string.x
import top.cyixlq.cymusic.resources.quality_flac
import top.cyixlq.cymusic.resources.quality_320k
import top.cyixlq.cymusic.resources.quality_128k
import top.cyixlq.cymusic.resources.local_music
import top.cyixlq.cymusic.resources.platform_kw
import top.cyixlq.cymusic.resources.platform_kg
import top.cyixlq.cymusic.resources.platform_tx
import top.cyixlq.cymusic.resources.platform_wy
import top.cyixlq.cymusic.resources.platform_mg
import top.cyixlq.cymusic.resources.sort_latest
import top.cyixlq.cymusic.resources.sort_hot
import top.cyixlq.cymusic.resources.sort_recommend
import top.cyixlq.cymusic.resources.tab_boards
import top.cyixlq.cymusic.resources.tab_mine
import top.cyixlq.cymusic.resources.tab_playlists
import top.cyixlq.cymusic.resources.outline_reorder_24
import top.cyixlq.cymusic.resources.outline_repeat_24
import top.cyixlq.cymusic.resources.outline_repeat_one_24
import top.cyixlq.cymusic.resources.outline_shuffle_24
import top.cyixlq.cymusic.ui.home.HomeTab

/**
 * 可变的资源 key 收敛点。
 *
 * 以前这些函数返回 `String`（资源名），交给 `uiString(name)` 在运行期查表——
 * 漏一个 key 只在真机上炸。现在直接返回 [StringResource] / [DrawableResource]：
 * 资源是编译期常量，新增枚举值时 `when` 不穷尽会直接编译失败。
 *
 * `Res.string.x` / `Res.drawable.x` 是 Compose Resources 生成器按资源名产出的属性。
 */

fun qualityLabelOf(quality: Quality): StringResource = when (quality) {
    Quality.FLAC24, Quality.FLAC -> Res.string.quality_flac
    Quality.K320 -> Res.string.quality_320k
    Quality.K128 -> Res.string.quality_128k
}

fun platformLabelOf(platform: Platform): StringResource = when (platform) {
    // 本地不是可选音源，进不了设置页的可选项；这里仅为穷尽分支。
    Platform.LOCAL -> Res.string.local_music
    Platform.KW -> Res.string.platform_kw
    Platform.KG -> Res.string.platform_kg
    Platform.TX -> Res.string.platform_tx
    Platform.WY -> Res.string.platform_wy
    Platform.MG -> Res.string.platform_mg
}

fun playlistSortLabelOf(sort: PlaylistSort): StringResource = when (sort) {
    PlaylistSort.NEW -> Res.string.sort_latest
    PlaylistSort.HOT -> Res.string.sort_hot
    PlaylistSort.RECOMMEND -> Res.string.sort_recommend
}

fun homeTabTitleOf(tab: Int): StringResource = when (tab) {
    HomeTab.BOARDS -> Res.string.tab_boards
    HomeTab.MINE -> Res.string.tab_mine
    else -> Res.string.tab_playlists
}

fun playModeIconOf(mode: Int): DrawableResource = when (mode) {
    PlayMode.SEQUENTIAL_ORDER -> Res.drawable.outline_reorder_24
    PlayMode.REPEAT_ALL_ORDER -> Res.drawable.outline_repeat_24
    PlayMode.REPEAT_ONE_ORDER -> Res.drawable.outline_repeat_one_24
    PlayMode.SHUFFLE_ORDER -> Res.drawable.outline_shuffle_24
    else -> Res.drawable.outline_reorder_24
}
