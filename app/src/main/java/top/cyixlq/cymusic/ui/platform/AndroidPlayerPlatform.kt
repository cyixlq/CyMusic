package top.cyixlq.cymusic.ui.platform

import android.app.Activity
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import top.cyixlq.cymusic.ui.PlayerPlatform

/**
 * 播放页的 Android 实现。
 *
 * 只剩两件事：横屏判定（`LocalConfiguration` 是 Android 专有）与沉浸式系统栏。
 * 封面取色已经收回共享层——`kmpalette` 提供了跨平台的 Palette 实现。
 */
object AndroidPlayerPlatform : PlayerPlatform {

    @Composable
    override fun isLandscape(): Boolean =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    @Composable
    override fun ImmersiveEffect(landscape: Boolean) {
        val view = LocalView.current
        val window = (view.context as? Activity)?.window
        DisposableEffect(window, landscape) {
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            val previousBehavior = controller?.systemBarsBehavior
            val previousLightStatus = controller?.isAppearanceLightStatusBars
            val previousLightNav = controller?.isAppearanceLightNavigationBars
            if (controller != null) {
                // 播放页是深色背景，状态栏/导航栏图标固定用亮色。
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
                if (landscape) {
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                }
            }
            onDispose {
                if (landscape && controller != null) {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                    previousBehavior?.let { controller.systemBarsBehavior = it }
                }
                if (controller != null) {
                    previousLightStatus?.let { controller.isAppearanceLightStatusBars = it }
                    previousLightNav?.let { controller.isAppearanceLightNavigationBars = it }
                }
            }
        }
    }
}
