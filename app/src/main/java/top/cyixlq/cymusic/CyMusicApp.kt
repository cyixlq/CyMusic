package top.cyixlq.cymusic

import android.app.Application
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.DesktopLyricSettings
import top.cyixlq.cymusic.ui.res.UiStringsProvider
import top.cyixlq.cymusic.utils.CLog
import top.cyixlq.cymusic.utils.PlaybackRepository

class CyMusicApp : Application() {

    companion object {
        lateinit var instance: CyMusicApp
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        installSharedPlatformWiring()
        AppContainer.initialize(this)
        PlaybackRepository.initialize(this)
        restoreDesktopLyricIfEnabled()
    }

    /**
     * 把共享层需要的平台实现接进来。
     *
     * `:shared` 不依赖 Android，日志与偏好存储都由 App 层注入。
     * 必须在任何 Repository 初始化之前完成。
     */
    private fun installSharedPlatformWiring() {
        CLog.sink = AndroidLogSink
        CLog.isEnabled = BuildConfig.DEBUG
        PreferenceStringStore.install(
            SharedPreferencesStringStore(getSharedPreferences("cy_music_shared", MODE_PRIVATE))
        )
        // 共享 UI 组件的文案/图标来源（:shared 不认识 Android 的 R）。
        UiStringsProvider.install(AndroidStringTable, AndroidIconTable)
    }

    /**
     * 重启后恢复桌面歌词（需求变更 2026-11-03）。
     *
     * 悬浮窗随进程消失，但设置项仍是开启状态；这里重新拉起，避免开关与实际不一致。
     * 权限被撤销时 [DesktopLyricCoordinator.start] 返回 false，此时把开关同步为关闭。
     */
    private fun restoreDesktopLyricIfEnabled() {
        if (!DesktopLyricSettings.enabled.value) return
        val started = AppContainer.desktopLyric(this).start()
        // 走共享状态源，界面订阅者才会看到被回滚后的「已关闭」。
        if (!started) DesktopLyricSettings.setEnabled(false)
    }

}