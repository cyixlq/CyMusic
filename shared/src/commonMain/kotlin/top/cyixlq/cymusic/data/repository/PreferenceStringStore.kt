package top.cyixlq.cymusic.data.repository

/**
 * 共享层访问偏好存储的入口。
 *
 * 共享模块不能直接引用 Android 的 `SharedPreferences`（桌面端没有），
 * 因此由平台入口在启动时注入具体实现：
 * - Android：`CyMusicApp.onCreate` 注入基于 `SharedPreferences` 的实现。
 * - Desktop：`main` 注入基于 `java.util.Properties` 文件或 `Preferences` 的实现。
 *
 * 未注入时所有读写退化为内存态（进程内有效，退出即丢），
 * 这样单元测试和「忘记注入」都不会崩，只是不持久化。
 */
object PreferenceStringStore : StringStore {

    @Volatile
    private var delegate: StringStore? = null

    private val memory = HashMap<String, String>()

    /** 在平台入口调用一次。重复调用以最后一次为准。 */
    fun install(store: StringStore) {
        delegate = store
    }

    override fun getString(key: String): String? = delegate?.getString(key) ?: memory[key]

    override fun putString(key: String, value: String) {
        val target = delegate
        if (target != null) target.putString(key, value) else memory[key] = value
    }
}
