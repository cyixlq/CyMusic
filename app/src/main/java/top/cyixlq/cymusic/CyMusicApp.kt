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

        /** 共享层偏好（`PreferenceStringStore` 的后端）。 */
        internal const val SHARED_PREFS_NAME = "cy_music_shared"

        /** 阶段 5 之前的偏好文件，只剩播放快照需要迁移。 */
        internal const val LEGACY_PREFS_NAME = "cy_music_uu"

        /** 与 `PlaybackSnapshotStore.DEFAULT_KEY` 一致；迁移只认这一个键。 */
        internal const val PLAYBACK_SNAPSHOT_KEY = "playback_snapshot_v2"

        /**
         * 一次性迁移：把播放快照从旧偏好文件搬到共享偏好文件。
         *
         * 背景：阶段 5 之前快照写在 `PreferenceManager` 的 `cy_music_uu` 里；统一到 shared
         * 的偏好存储后落在 `cy_music_shared`。**键名相同但文件不同**，不迁就等于清空
         * 老用户的播放进度——升级后第一次启动播放页是空的，第二次起才恢复正常。
         *
         * 只在「新文件还没有这个键」时搬：正常升级下第二次启动就命中这个守卫，
         * 成本是一条 `contains()`。旧文件不做删除，留给用户回退旧版本时仍能读到。
         *
         * 后续版本可以删掉整段——所有用户都升级过一次之后它就是死代码。
         */
        internal fun migratePlaybackSnapshot(
            legacy: android.content.SharedPreferences,
            current: android.content.SharedPreferences,
        ) {
            // 新文件已有值就不覆盖：可能是迁移过、也可能是本版本正常写入的。
            if (current.contains(PLAYBACK_SNAPSHOT_KEY)) return
            val oldValue = legacy.getString(PLAYBACK_SNAPSHOT_KEY, null) ?: return
            current.edit().putString(PLAYBACK_SNAPSHOT_KEY, oldValue).apply()
        }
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
        // 必须在 install 之前：迁移把值写进新文件，之后 PreferenceStringStore 才读得到。
        migratePlaybackSnapshotIfNeeded()
        PreferenceStringStore.install(
            SharedPreferencesStringStore(getSharedPreferences(SHARED_PREFS_NAME, MODE_PRIVATE))
        )
        // 共享 UI 组件的文案/图标来源（:shared 不认识 Android 的 R）。
        UiStringsProvider.install(AndroidStringTable, AndroidIconTable)
    }

    private fun migratePlaybackSnapshotIfNeeded() {
        migratePlaybackSnapshot(
            legacy = getSharedPreferences(LEGACY_PREFS_NAME, MODE_PRIVATE),
            current = getSharedPreferences(SHARED_PREFS_NAME, MODE_PRIVATE),
        )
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