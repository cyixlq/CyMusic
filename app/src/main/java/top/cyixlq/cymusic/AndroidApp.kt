package top.cyixlq.cymusic

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.LocalAppDependencies
import top.cyixlq.cymusic.navgation.AppNav
import top.cyixlq.cymusic.navgation.AppNavPlatformHooks
import top.cyixlq.cymusic.playback.AndroidPlaybackUi
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.play_all_songs
import top.cyixlq.cymusic.ui.AndroidSongActionHost
import top.cyixlq.cymusic.ui.AppCapabilities
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.ui.LocalDownloadPlatform
import top.cyixlq.cymusic.ui.LocalLocalMusicPlatform
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.LocalPlayerPlatform
import top.cyixlq.cymusic.ui.LocalSettingsPlatform
import top.cyixlq.cymusic.ui.LocalSongActionHost
import top.cyixlq.cymusic.ui.LocalToaster
import top.cyixlq.cymusic.ui.Toaster
import top.cyixlq.cymusic.ui.platform.AndroidDownloadPlatform
import top.cyixlq.cymusic.ui.platform.AndroidLocalMusicPlatform
import top.cyixlq.cymusic.ui.platform.AndroidPlayerPlatform
import top.cyixlq.cymusic.ui.platform.AndroidSettingsPlatform
import top.cyixlq.cymusic.ui.res.LocalIconTable
import top.cyixlq.cymusic.ui.res.LocalStringTable
import top.cyixlq.cymusic.ui.theme.CyMusicTheme

// 探针：验证 :app 能在编译期引用 :shared 生成的 Res（Task 10 删除）
private val resourceProbe = Res.string.play_all_songs

/**
 * 提示（Toast）专用的进程级作用域。
 *
 * 不能用 `rememberCoroutineScope()`：那个作用域随组合销毁而取消，而 `Toaster` 会被
 * ViewModel 长期持有（`MineViewModel` 在 Activity 的 ViewModelStore 里，转屏后仍存活）。
 * 转屏后旧 toaster 的 scope 已取消，`getString` 永远不会执行，提示静默消失。
 *
 * 作为 `object` 的单例字段，它在进程内只创建一次，不随任何组合或 Activity 销毁；
 * `SupervisorJob` 保证一次失败的 `getString` 不会连坐取消后续的提示。
 */
private object ToastScope {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}

/**
 * Android 端的 UI 入口：把共享 `AppNav` 需要的平台实现铺好。
 *
 * 这些注入原先写在 `AppNav` 里。`AppNav` 搬到 `:shared` 后必须由各端自己提供——
 * 两端注入的内容本来就不同（Android 有 Toast、渠道开关、液态玻璃，
 * 桌面端目前没有），继续留在共享层就只能写成 `expect/actual`，那比这里多一层
 * 显式的组装更绕。
 */
@Composable
fun AndroidApp(hooks: AppNavPlatformHooks) {
    val context = LocalContext.current
    val appContext = context.applicationContext

    val settingsPlatform = remember(appContext) { AndroidSettingsPlatform(appContext) }
    val downloadPlatform = remember(appContext) { AndroidDownloadPlatform(appContext) }
    val localMusicPlatform = remember(appContext) { AndroidLocalMusicPlatform(appContext) }
    // 用 appContext 而不是 Activity context：`Toaster` 会被 ViewModel 长期持有
    // （`MineViewModel` 在 Activity 的 ViewModelStore 里），持有 Activity context 会
    // 让旧 Activity 在转屏后无法回收。Toast 用 application context 完全可用。
    val toaster = remember(appContext) {
        object : Toaster {
            override fun show(message: String) {
                Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
            }

            override fun showRes(res: StringResource, vararg args: Any) {
                // `getString` 是挂起函数（首次读 .cvr 要走 IO），
                // 所以先在协程里解析成成品文案，再交给 [show] 弹 Toast。
                // 作用域必须是进程级的：toaster 可能被 ViewModel 带过转屏。
                ToastScope.scope.launch { show(getString(res, *args)) }
            }
        }
    }

    CyMusicTheme {
        CompositionLocalProvider(
            LocalStringTable provides AndroidStringTable,
            LocalIconTable provides AndroidIconTable,
            LocalAppDependencies provides AppContainer.dependencies(),
            LocalPlaybackUi provides AndroidPlaybackUi,
            LocalToaster provides toaster,
            LocalCapabilities provides AppCapabilities(
                downloadsEnabled = ChannelConfig.downloadsEnabled,
                versionName = BuildConfig.VERSION_NAME,
            ),
            LocalSongActionHost provides AndroidSongActionHost,
            LocalPlayerPlatform provides AndroidPlayerPlatform,
            LocalSettingsPlatform provides settingsPlatform,
            LocalDownloadPlatform provides downloadPlatform,
            LocalLocalMusicPlatform provides localMusicPlatform,
        ) {
            AppNav(hooks)
        }
    }
}
