package top.cyixlq.cymusic.utils

import android.util.Log
import top.cyixlq.cymusic.BuildConfig

object CLog {
    private const val MAX_LOG_LENGTH = 1_000

    @Volatile
    private var enabled = BuildConfig.CLOG_ENABLED

    val isEnabled: Boolean
        get() = BuildConfig.CLOG_ENABLED && enabled

    fun setEnabled(enabled: Boolean) {
        this.enabled = BuildConfig.CLOG_ENABLED && enabled
    }

    fun v(tag: String, message: String, throwable: Throwable? = null) {
        log(Log.VERBOSE, tag, message, throwable)
    }

    fun d(tag: String, message: String, throwable: Throwable? = null) {
        log(Log.DEBUG, tag, message, throwable)
    }

    fun i(tag: String, message: String, throwable: Throwable? = null) {
        log(Log.INFO, tag, message, throwable)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        log(Log.WARN, tag, message, throwable)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        log(Log.ERROR, tag, message, throwable)
    }

    fun wtf(tag: String, message: String, throwable: Throwable? = null) {
        log(Log.ASSERT, tag, message, throwable)
    }

    private fun log(priority: Int, tag: String, message: String, throwable: Throwable?) {
        if (!isEnabled) return

        val output = if (throwable == null) {
            message
        } else {
            "$message\n${Log.getStackTraceString(throwable)}"
        }
        output.split('\n').forEach { line ->
            if (line.isEmpty()) {
                Log.println(priority, tag, line)
            } else {
                line.chunked(MAX_LOG_LENGTH).forEach { chunk ->
                    Log.println(priority, tag, chunk)
                }
            }
        }
    }
}
