package top.cyixlq.cymusic.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import top.cyixlq.cymusic.data.AppDependencies
import top.cyixlq.cymusic.data.LocalAppDependencies

/**
 * 用 [LocalAppDependencies] 里的依赖构造 ViewModel。
 *
 * 等价于在 Screen 里写 `viewModel { XxxViewModel(LocalAppDependencies.current.platform) }`，
 * 但 `LocalAppDependencies.current` 只能在可组合上下文里读，**不能**写在 `viewModel { }`
 * 的工厂 lambda 里（那个 lambda 不是可组合的）。所以先取值再建 VM 这件事要有个落脚点：
 *
 * - 作为参数默认值用：[BoardsPage] 这类组件的 `viewModel` 参数默认值就是它，
 *   调用方（含测试）不传时自动从当前组合取依赖；
 * - 在函数体里用：需要 key 的弹层（评论、换源）直接 `appViewModel(key = "…") { … }`。
 *
 * 测试传入了自己的 ViewModel 实例时，默认值根本不求值，因此这里不会读到未提供的
 * CompositionLocal。
 *
 * **只有一个形参**：曾经还有一个 `(AppDependencies, UiServices)` 的重载，把
 * `Toaster` 与 `PlaybackUi` 直接塞进 ViewModel。第二批删掉了它——ViewModel 不再弹提示
 * （改为暴露 `UiMessage` 流，由 UI 层交给 Sonner），需要播放能力的 ViewModel
 * （如 `SwitchSourceViewModel`）由调用点在组合里读 `LocalPlaybackUi` 显式传入。
 * 提示不该出现在 ViewModel 的构造参数里，这条是第二批的核心决定。
 */
@Composable
inline fun <reified VM : ViewModel> appViewModel(
    key: String? = null,
    crossinline factory: (AppDependencies) -> VM,
): VM {
    val dependencies = LocalAppDependencies.current
    return viewModel(key = key) { factory(dependencies) }
}
