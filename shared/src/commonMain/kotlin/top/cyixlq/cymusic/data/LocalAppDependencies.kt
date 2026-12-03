package top.cyixlq.cymusic.data

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 界面层取应用级依赖的唯一入口（阶段 6 Task 2 起）。
 *
 * ViewModel 一律从构造参数拿依赖，Screen 只负责在这一层把 [LocalAppDependencies] 里的
 * 具体实现交给 ViewModel 的构造函数——这样 ViewModel 文件里不再出现任何全局单例，
 * 阶段 6 把它们搬进 `:shared` 时一行都不用改。
 *
 * 用 `staticCompositionLocalOf`：依赖在进程生命周期内不会变化，
 * 静态本地省掉一次 CompositionLocal 的订阅开销。
 *
 * 未提供时直接 [error]：漏了 `CompositionLocalProvider` 应该立刻炸掉，
 * 而不是退化成「碰巧能跑」（例如 ViewModel 里 `deps` 为 null 后静默空转）。
 * 与 [top.cyixlq.cymusic.ui.res.LocalStringTable] 的「兜底键名」策略刻意不同——
 * 文案缺失只是显示难看，依赖缺失是功能性错误。
 */
val LocalAppDependencies = staticCompositionLocalOf<AppDependencies> {
    error("LocalAppDependencies not provided: wrap the UI in CompositionLocalProvider(LocalAppDependencies provides ...)")
}
