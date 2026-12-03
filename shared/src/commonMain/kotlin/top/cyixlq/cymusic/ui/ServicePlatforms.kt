package top.cyixlq.cymusic.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 下载调度：`DownloadQualitySheet` / `DownloadTaskList` / 批量下载都经由它入队。
 *
 * Android 侧转发给 `DownloadScheduler`（WorkManager），桌面端在阶段 8 实现。
 */
interface DownloadPlatform {
    /** 按指定音质下载单曲。 */
    fun enqueue(song: top.cyixlq.cymusic.model.bean.Song, quality: top.cyixlq.cymusic.model.bean.Quality)

    /** 从设备删除已下载的文件。返回是否成功。 */
    suspend fun deleteFile(song: top.cyixlq.cymusic.model.bean.Song): Boolean
}

val LocalDownloadPlatform = staticCompositionLocalOf<DownloadPlatform?> { null }

/**
 * 设置页的平台能力：缓存统计与清理、桌面歌词悬浮窗权限。
 *
 * 这三件事都依赖文件系统 / 窗口管理器，不属于共享层能表达的数据依赖。
 */
interface SettingsPlatform {
    /** 当前自动缓存占用的字节数。 */
    suspend fun cacheSizeBytes(): Long

    /** 清空自动缓存（下载文件不受影响）。 */
    suspend fun clearCache()

    /** 是否已获得悬浮窗权限。 */
    fun hasOverlayPermission(): Boolean

    /** 跳转到悬浮窗权限设置。 */
    fun requestOverlayPermission()
}

val LocalSettingsPlatform = staticCompositionLocalOf<SettingsPlatform?> { null }

/**
 * 本地音乐：媒体库扫描、运行时权限、本地文件删除。
 */
interface LocalMusicPlatform {
    /** 是否已获得读取音频文件的权限。 */
    fun hasReadPermission(): Boolean

    /** 请求权限；结果通过 [onResult] 回调。 */
    @Composable
    fun rememberPermissionRequester(): (onResult: (Boolean) -> Unit) -> Unit

    /** 扫描媒体库并把结果写入本地库。 */
    suspend fun scanInto(store: top.cyixlq.cymusic.data.LocalMusicStoreApi)

    /** 删除设备上的本地音频文件。 */
    suspend fun deleteFile(song: top.cyixlq.cymusic.model.bean.Song): Boolean
}

val LocalLocalMusicPlatform = staticCompositionLocalOf<LocalMusicPlatform?> { null }
