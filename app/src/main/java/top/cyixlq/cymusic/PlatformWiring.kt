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
}
