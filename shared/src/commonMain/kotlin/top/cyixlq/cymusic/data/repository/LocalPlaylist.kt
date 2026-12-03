package top.cyixlq.cymusic.data.repository

import top.cyixlq.cymusic.model.bean.Platform

/**
 * 本地歌单（自建，或从在线歌单导入的副本）。
 *
 * 阶段 6 从 `LibraryRepository.kt` 搬入共享层：原定义写在仓储实现旁边，
 * 但它不含任何 Android/Room 依赖，界面（我的、收藏弹窗、批量多选）都要用。
 *
 * 与 Room 实体 `PlaylistEntity` 的分工：实体只留在 Android 侧做持久化，
 * 仓储接口对外一律暴露这个类型，桌面端才不需要知道 Room 的存在。
 */
data class LocalPlaylist(
    val id: Long,
    val name: String,
    val songCount: Int,
    val cover: String?,
    /** 导入歌单的来源平台；手动新建为 null。 */
    val sourcePlatform: Platform? = null,
    /** 来源平台上的歌单 ID，同步时用它重新拉列表。 */
    val sourcePlaylistId: String? = null,
) {
    /** 是否为导入的在线歌单副本（详情页菜单与列表标识据此区分）。 */
    val isImported: Boolean get() = sourcePlatform != null && !sourcePlaylistId.isNullOrBlank()
}
