package top.cyixlq.cymusic

import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.settings.DesktopLyricSettings
import top.cyixlq.cymusic.utils.PlaybackRepository

import android.app.Application

class CyMusicApp : Application() {

    companion object {
        lateinit var instance: CyMusicApp
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        AppContainer.initialize(this)
        PlaybackRepository.initialize(this)
        restoreDesktopLyricIfEnabled()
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