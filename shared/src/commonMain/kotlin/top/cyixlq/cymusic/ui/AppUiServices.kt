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
     * `HorizontalPager` 是否接受手势滑动。
     *
     * **Android 保持可滑**（触摸左右滑是自然交互），**桌面端为 false**：鼠标与
     * 触控板的横向拖拽很容易误切页签，而页签本来就有导航区入口可点。
     * 只影响 pager 自身的横向拖动，各页内部的竖向列表滚动不受影响。
     *
     * 默认 true，桌面壳层在提供 [LocalCapabilities] 时显式关掉。
     */
    val pagerSwipeEnabled: Boolean = true,
)

/**
 * 轻提示。
 *
 * 两个入口：[show] 直接给成品文案；[showRes] 给 Compose Resources 的
 * [StringResource]——`@Composable` 之外的代码读不到 `stringResource`，
 * 只能把资源引用交给宿主解析。
 *
 * [StringResource] 只是资源 id + 参数项的普通对象，可以安全地跨层传递；
 * 宿主解析出的才是本地化文案。
 *
 * **唯一的生产实现是壳层的 Sonner 适配器，由 `SonnerToasterProvider` 注入**
 * （见 `SonnerToaster.kt`）。第二批之后 ViewModel 不再拿到 [Toaster]
 * （`MineViewModel` 改为暴露 `UiMessage` 流），本接口只剩 UI 层使用——
 * `SongListItem`、下载页这些「点一下就地提示」的地方。
 */
interface Toaster {
    fun show(message: String)
    fun showRes(res: StringResource, vararg args: Any)
}

val LocalCapabilities = staticCompositionLocalOf { AppCapabilities() }

val LocalToaster = staticCompositionLocalOf<Toaster> { NoopToaster }

/** 空实现：测试与预览默认用它，不产生任何副作用。 */
object NoopToaster : Toaster {
    override fun show(message: String) = Unit
    override fun showRes(res: StringResource, vararg args: Any) = Unit
}
