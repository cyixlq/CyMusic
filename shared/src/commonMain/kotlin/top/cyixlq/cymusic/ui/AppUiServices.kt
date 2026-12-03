package top.cyixlq.cymusic.ui

import androidx.compose.runtime.staticCompositionLocalOf
import top.cyixlq.cymusic.model.bean.Song

/**
 * 平台能力开关。Android 侧由 `ChannelConfig.downloadsEnabled` 决定（Std/Pro），
 * 桌面端恒为 true。
 *
 * [versionName] 来自平台构建配置（Android 是 `BuildConfig.VERSION_NAME`），
 * 共享层只负责展示，不去碰构建系统。
 */
data class AppCapabilities(
    val downloadsEnabled: Boolean = true,
    val versionName: String = "",
)

/**
 * 轻提示。
 *
 * 两个入口：[show] 直接给成品文案；[showResource] 给资源 key——ViewModel 里
 * 读不到 `@Composable` 的 `uiString`，只能把 key 交给平台侧解析。
 */
interface Toaster {
    fun show(message: String)
    fun showResource(name: String) {}
    fun showResource(name: String, vararg args: Any) {}
}

/** 批量下载入队：音质选择与调度器都在平台侧。 */
fun interface DownloadEnqueuer {
    suspend fun enqueue(songs: List<Song>)
}

/** 构造 ViewModel 时可用的非依赖类服务。 */
data class UiServices(
    val toaster: Toaster,
    val playback: PlaybackUi = EmptyPlaybackUiForServices,
)

val LocalCapabilities = staticCompositionLocalOf { AppCapabilities() }

val LocalToaster = staticCompositionLocalOf<Toaster> { NoopToaster }

val LocalDownloadEnqueuer = staticCompositionLocalOf<DownloadEnqueuer?> { null }

/** 空实现：测试与预览默认用它，不产生任何副作用。 */
object NoopToaster : Toaster {
    override fun show(message: String) = Unit
}
