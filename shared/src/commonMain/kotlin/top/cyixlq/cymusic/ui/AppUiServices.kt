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
     * **已由全局卡片取代，恒为 false，字段保留一个版本后删除。**
     *
     * 历史：桌面端曾经在窗口底部固定渲染一条 `DesktopPlayerBar`（完整控件 + 可拖动进度条），
     * 页面里因此不能再画迷你卡片，否则一次验收会看到两个。现在卡片上移成了 `AppNav`
     * 壳层里的唯一组件——两端走同一条路径，这个开关没有存在的理由了。
     * 保留字段只是为了让 `:app` / `:desktop` 两个入口的构造调用不必在同一提交里同时改，
     * 下个版本连同默认值一起删掉。
     */
    val hostProvidesPlayerBar: Boolean = false,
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
