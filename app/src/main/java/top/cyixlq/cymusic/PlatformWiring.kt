package top.cyixlq.cymusic

import android.util.Log
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.utils.CLog

/** 把共享层的 [CLog] 接到 Android 日志系统。 */
internal object AndroidLogSink : CLog.Sink {
    override fun write(priority: Int, tag: String, line: String) {
        Log.println(priority, tag, line)
    }

    override fun stackTrace(throwable: Throwable): String = Log.getStackTraceString(throwable)
}

/**
 * 基于 `SharedPreferences` 的 [StringStore]。
 *
 * 共享模块（`:shared`）不认识 Android，偏好读写的具体实现在这里注入。
 */
internal class SharedPreferencesStringStore(
    private val prefs: android.content.SharedPreferences,
) : StringStore {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    /**
     * 用 `commit()` 而不是 `apply()`：`apply()` 只是把写排进主线程队列，
     * 在 `MusicPlayerService.onDestroy()` / 进程被系统回收这类时机，排队的写会丢。
     * 只有播放快照这种「必须落盘」的键走这里，常规偏好仍然用异步的 `apply()`。
     *
     * 失败必须留下痕迹：`commit()` 返回 false 说明这次写入没进磁盘，
     * 而调用点（服务销毁）之后没有任何机会重试——静默吞掉只会表现为
     * 「用户反馈重启后回到上一首」，日志里却什么都查不到。
     */
    override fun putStringSync(key: String, value: String) {
        if (prefs.edit().putString(key, value).commit()) return
        CLog.e("SharedPreferencesStringStore", "commit failed for key=$key, bytes=${value.length}")
    }
}
