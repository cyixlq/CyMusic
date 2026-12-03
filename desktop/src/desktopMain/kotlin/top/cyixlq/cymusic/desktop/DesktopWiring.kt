package top.cyixlq.cymusic.desktop

import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.utils.CLog
import java.io.File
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

    override fun write(priority: Int, tag: String, line: String) {
        System.err.println("${levelNames[priority] ?: "?"}/$tag: $line")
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
