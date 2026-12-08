package top.cyixlq.cymusic.desktop

import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.utils.CLog
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import java.nio.charset.Charset
import java.util.Properties
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 桌面端日志：写到标准错误，格式与 Android 的 `Log.println` 近似便于对照。 */
internal object DesktopLogSink : CLog.Sink {

    private val levelNames = mapOf(
        CLog.VERBOSE to "V",
        CLog.DEBUG to "D",
        CLog.INFO to "I",
        CLog.WARN to "W",
        CLog.ERROR to "E",
        CLog.ASSERT to "A",
    )

    /**
     * UTF-8 输出流，与 `System.err` 分开持有。
     *
     * `System.err` 用 JVM 默认编码（中文 Windows 上是 GBK），而控制台/IDE 常按 UTF-8
     * 解释，于是中文日志会变成 `锟斤拷` 这类乱码。显式包一层 UTF-8 的
     * `PrintStream`，两端编码一致就不会花。
     *
     * 不在这里 `dispose`：它是进程级输出流，进程退出时由 JVM 回收。
     */
    private val out = run {
        // JDK 17+ 自动检测标准错误的真实终端编码（IDE 为 UTF-8，Win 终端为 GBK）
        val encoding = System.getProperty("stderr.encoding")
            ?: System.getProperty("native.encoding")
            ?: Charset.defaultCharset().name()
        PrintStream(
            FileOutputStream(FileDescriptor.err),
            true,
            encoding,
        )
    }

    override fun write(priority: Int, tag: String, line: String) {
        out.println("${levelNames[priority] ?: "?"}/$tag: $line")
    }

    override fun stackTrace(throwable: Throwable): String =
        throwable.stackTraceToString()
}

/**
 * 桌面端偏好存储：以 `Properties` 文件持久化到用户主目录。
 *
 * - Windows：`%USERPROFILE%\.cymusic\preferences.properties`
 * - macOS：`~/.cymusic/preferences.properties`
 *
 * 写入立即落盘（`apply` 语义在桌面端没有意义，且设置项本就低频）。
 */
internal class DesktopPreferencesStore(
    private val file: File = defaultFile(),
) : StringStore {

    private val lock = ReentrantLock()
    private val props: Properties = lock.withLock {
        Properties().apply {
            if (file.isFile) runCatching { file.inputStream().use { load(it) } }
        }
    }

    override fun getString(key: String): String? = lock.withLock { props.getProperty(key) }

    override fun putString(key: String, value: String) {
        lock.withLock {
            props.setProperty(key, value)
            runCatching {
                file.parentFile?.mkdirs()
                file.outputStream().use { props.store(it, null) }
            }
        }
    }

    companion object {
        fun defaultFile(): File =
            File(System.getProperty("user.home"), ".cymusic/preferences.properties")
    }
}
