package top.cyixlq.cymusic.ui

import androidx.compose.runtime.staticCompositionLocalOf
import org.jetbrains.compose.resources.StringResource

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
    /**
     * 是否由宿主自己提供全局播放条。
     *
     * 桌面端只有一个全局播放条（`DesktopPlayerBar`，常驻窗口底部，带完整控件），
     * 因此页面里**不能**再各自渲染迷你播放卡片——否则每进一个页面就多一个，
     * 验收时看到的就是「两个迷你卡片」。
     *
     * Android 没有全局播放条，仍由各页面自带 `PlayerCard`，保持 false。
     */
    val hostProvidesPlayerBar: Boolean = false,
)

/**
 * 轻提示。
 *
 * 两个入口：[show] 直接给成品文案；[showRes] 给 Compose Resources 的
 * [StringResource]——ViewModel 里读不到 `@Composable` 的 `stringResource`，
 * 只能把资源引用交给平台侧解析。
 *
 * [StringResource] 只是资源 id + 参数项的普通对象，ViewModel 持有它不违反分层；
 * 平台侧解析出的才是本地化文案。
 */
interface Toaster {
    fun show(message: String)
    fun showRes(res: StringResource, vararg args: Any)
}

/** 构造 ViewModel 时可用的非依赖类服务。 */
data class UiServices(
    val toaster: Toaster,
    val playback: PlaybackUi = EmptyPlaybackUiForServices,
)

val LocalCapabilities = staticCompositionLocalOf { AppCapabilities() }

val LocalToaster = staticCompositionLocalOf<Toaster> { NoopToaster }

/** 空实现：测试与预览默认用它，不产生任何副作用。 */
object NoopToaster : Toaster {
    override fun show(message: String) = Unit
    override fun showRes(res: StringResource, vararg args: Any) = Unit
}
