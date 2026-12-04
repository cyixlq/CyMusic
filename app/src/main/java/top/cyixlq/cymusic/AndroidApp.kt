package top.cyixlq.cymusic

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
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
    val toaster = remember(context) {
        object : Toaster {
            override fun show(message: String) {
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }

            override fun showResource(name: String) {
                show(context.getString(AndroidStringTable.androidStringId(name)))
            }

            override fun showResource(name: String, vararg args: Any) {
                show(context.getString(AndroidStringTable.androidStringId(name), *args))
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
