package top.cyixlq.cymusic.ui

import androidx.compose.runtime.staticCompositionLocalOf
import top.cyixlq.cymusic.model.bean.Song

/**
 * 平台能力开关。Android 侧由 `ChannelConfig.downloadsEnabled` 决定（Std/Pro），
 * 桌面端恒为 true。
 */
data class AppCapabilities(val downloadsEnabled: Boolean = true)

/** 轻提示。Android 是 Toast，桌面端可以换成自绘的 Snackbar/托盘气泡。 */
fun interface Toaster {
    fun show(message: String)
}

/** 批量下载入队：音质选择与调度器都在平台侧。 */
fun interface DownloadEnqueuer {
    suspend fun enqueue(songs: List<Song>)
}

val LocalCapabilities = staticCompositionLocalOf { AppCapabilities() }

val LocalToaster = staticCompositionLocalOf<Toaster> { NoopToaster }

val LocalDownloadEnqueuer = staticCompositionLocalOf<DownloadEnqueuer?> { null }

private val NoopToaster = Toaster { }
