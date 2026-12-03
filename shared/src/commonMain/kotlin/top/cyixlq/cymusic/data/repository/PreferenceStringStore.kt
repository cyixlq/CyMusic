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
 *
 * **改 [StringStore] 接口时注意**：本类是纯装饰器，每个方法都要手动转发到 delegate，
 * 漏一个就会**静默**退化成接口默认实现——编译通过、测试多半也通过，只有那个方法的
 * 特殊语义（典型是 `putStringSync` 的同步落盘）在生产环境失效。加方法时对照检查这里。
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

    /**
     * 必须显式转发：`StringStore` 的默认实现会退化成 [putString]，
     * 而 Android 的 `putString` 是异步 `apply()`——不转发的话「进程即将消失时同步落盘」
     * 这条语义被静默吃掉，快照在服务销毁时丢。
     */
    override fun putStringSync(key: String, value: String) {
        val target = delegate
        if (target != null) target.putStringSync(key, value) else memory[key] = value
    }
}
