package top.cyixlq.cymusic.utils

/**
 * 跨平台日志门面。
 *
 * Android 侧在 `CyMusicApp.onCreate` 注入 `AndroidLogSink`（委托 `android.util.Log`），
 * 桌面侧在 `main` 注入 `DesktopLogSink`（写标准错误）。
 *
 * 未注入时静默丢弃：单元测试里不会因为缺实现而崩，
 * 而 `isEnabled = false`（release / 测试默认）本来就该静默。
 */
object CLog {

    /** 平台日志接收端。`write` 收到单行文本，换行由调用方切好。 */
    interface Sink {
        fun write(priority: Int, tag: String, line: String)
        fun stackTrace(throwable: Throwable): String
    }

    const val VERBOSE = 2
    const val DEBUG = 3
    const val INFO = 4
    const val WARN = 5
    const val ERROR = 6
    const val ASSERT = 7

    private const val MAX_LOG_LENGTH = 1_000

    /** 由平台入口设置；为 null 时不输出。 */
    var sink: Sink? = null

    /** 是否输出日志。release 构建应设为 false。 */
    var isEnabled: Boolean = true

    fun v(tag: String, message: String, throwable: Throwable? = null) = log(VERBOSE, tag, message, throwable)
    fun d(tag: String, message: String, throwable: Throwable? = null) = log(DEBUG, tag, message, throwable)
    fun i(tag: String, message: String, throwable: Throwable? = null) = log(INFO, tag, message, throwable)
    fun w(tag: String, message: String, throwable: Throwable? = null) = log(WARN, tag, message, throwable)
    fun e(tag: String, message: String, throwable: Throwable? = null) = log(ERROR, tag, message, throwable)
    fun wtf(tag: String, message: String, throwable: Throwable? = null) = log(ASSERT, tag, message, throwable)

    private fun log(priority: Int, tag: String, message: String, throwable: Throwable?) {
        if (!isEnabled) return
        val target = sink ?: return
        val output = if (throwable == null) message else "$message\n${target.stackTrace(throwable)}"
        output.split('\n').forEach { line ->
            if (line.isEmpty()) {
                target.write(priority, tag, line)
            } else {
                line.chunked(MAX_LOG_LENGTH).forEach { chunk -> target.write(priority, tag, chunk) }
            }
        }
    }
}
