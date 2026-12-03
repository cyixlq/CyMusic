package top.cyixlq.cymusic.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle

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

    /** 重试一个下载任务。 */
    suspend fun retry(task: top.cyixlq.cymusic.data.DownloadTask)

    /** 后台任务是否还活着（进程被杀后记录会停在「排队中」，需要核对）。 */
    suspend fun isTaskAlive(task: top.cyixlq.cymusic.data.DownloadTask): Boolean

    /** 下载任务的本地文件是否需删除；[mediaUri] 为空表示只剩记录。返回是否删掉了文件。 */
    suspend fun removeDownloadedFile(mediaUri: String?): Boolean
}

val LocalDownloadPlatform = staticCompositionLocalOf<DownloadPlatform?> { null }

/** 空实现：预览与测试用。不真的下载、不真的删文件。 */
object NoopDownloadPlatform : DownloadPlatform {
    override fun enqueue(song: top.cyixlq.cymusic.model.bean.Song, quality: top.cyixlq.cymusic.model.bean.Quality) = Unit
    override suspend fun deleteFile(song: top.cyixlq.cymusic.model.bean.Song): Boolean = false
    override suspend fun retry(task: top.cyixlq.cymusic.data.DownloadTask) = Unit
    override suspend fun isTaskAlive(task: top.cyixlq.cymusic.data.DownloadTask): Boolean = true
    override suspend fun removeDownloadedFile(mediaUri: String?): Boolean = false
}

/**
 * 设置页的平台能力：缓存额度、桌面歌词悬浮窗。
 *
 * 全部依赖文件系统 / 窗口管理器，共享层只能声明「要做什么」，不能自己实现。
 * [applyCacheLimit] 之所以放在这里：调低上限要立刻淘汰，而淘汰器属于 Media3 的
 * 缓存实例——那是 Android 侧的对象。
 */
interface SettingsPlatform {
    /** 自动缓存是否开启。 */
    fun cacheEnabled(): Boolean
    fun setCacheEnabled(enabled: Boolean)

    /** 当前自动缓存占用的字节数。 */
    suspend fun cacheSizeBytes(): Long

    /** 清空自动缓存（下载文件不受影响）。 */
    suspend fun clearCache()

    /** 把上限应用到缓存实例，立即触发淘汰。 */
    fun applyCacheLimit(bytes: Long)

    /** 悬浮窗权限是否已授予。 */
    fun hasOverlayPermission(): Boolean

    /** 跳转到悬浮窗权限设置页。 */
    fun requestOverlayPermission()

    /** 启动 / 停止桌面歌词悬浮窗；启动失败返回 false。 */
    fun setDesktopLyricEnabled(enabled: Boolean): Boolean

    /** 把外观改动即时应用到悬浮窗。 */
    fun applyLyricStyle(style: DesktopLyricStyle)

    /** 进入二级页时让悬浮窗显示预览（仅当歌词已开启）。 */
    fun enterLyricPreview(style: DesktopLyricStyle)

    /** 离开二级页时关掉预览。 */
    fun exitLyricPreview()

    /** 拖动滑块时短暂亮起背景，用于看颜色效果。 */
    fun flashLyricPreviewBackground()

    /** 跳转到悬浮窗权限设置页（拒绝授权时引导用户去开）。 */
    fun openOverlayPermissionSettings()
}

val LocalSettingsPlatform = staticCompositionLocalOf<SettingsPlatform?> { null }

/**
 * 空实现：预览与测试用。缓存恒为 0、权限恒无、悬浮窗启动恒失败。
 *
 * 悬浮窗返回 false 是有意的——它让「开启失败就回滚开关」这条分支在测试里
 * 可复现，而不是假装成功。
 */
object NoopSettingsPlatform : SettingsPlatform {
    override fun cacheEnabled(): Boolean = true
    override fun setCacheEnabled(enabled: Boolean) = Unit
    override suspend fun cacheSizeBytes(): Long = 0L
    override suspend fun clearCache() = Unit
    override fun applyCacheLimit(bytes: Long) = Unit
    override fun hasOverlayPermission(): Boolean = false
    override fun requestOverlayPermission() = Unit
    override fun setDesktopLyricEnabled(enabled: Boolean): Boolean = false
    override fun applyLyricStyle(style: DesktopLyricStyle) = Unit
    override fun enterLyricPreview(style: DesktopLyricStyle) = Unit
    override fun exitLyricPreview() = Unit
    override fun flashLyricPreviewBackground() = Unit
    override fun openOverlayPermissionSettings() = Unit
}

/** 本地音乐：媒体库扫描、运行时权限、本地文件删除。 */
interface LocalMusicPlatform {
    /** 是否已获得读取音频文件的权限。 */
    fun hasReadPermission(): Boolean

    /** 请求权限；返回一个「发起请求」的 lambda。 */
    @Composable
    fun rememberPermissionRequester(): (onResult: (Boolean) -> Unit) -> Unit

    /** 扫描媒体库，返回扫到的歌曲（由调用方写入本地库）。 */
    suspend fun scan(): List<top.cyixlq.cymusic.model.bean.Song>

    /** 从设备删除一条本地歌曲；[deleteFile] 为 false 时只删记录。返回是否删掉了文件。 */
    suspend fun deleteFromDevice(song: top.cyixlq.cymusic.model.bean.Song, deleteFile: Boolean): Boolean
}

val LocalLocalMusicPlatform = staticCompositionLocalOf<LocalMusicPlatform?> { null }

/** 空实现：无权限、扫不到歌、删不掉文件。 */
object NoopLocalMusicPlatform : LocalMusicPlatform {
    override fun hasReadPermission(): Boolean = false

    @Composable
    override fun rememberPermissionRequester(): (onResult: (Boolean) -> Unit) -> Unit =
        { onResult -> onResult(false) }

    override suspend fun scan(): List<top.cyixlq.cymusic.model.bean.Song> = emptyList()

    override suspend fun deleteFromDevice(
        song: top.cyixlq.cymusic.model.bean.Song,
        deleteFile: Boolean,
    ): Boolean = false
}
