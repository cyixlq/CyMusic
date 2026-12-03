package top.cyixlq.cymusic.desktop.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import top.cyixlq.cymusic.data.local.CyMusicDatabase
import java.io.File

/**
 * 桌面端的数据库入口。
 *
 * 用 `BundledSQLiteDriver` 而不是 JVM 自带的 JDBC 驱动：前者把 SQLite 编进依赖里，
 * 三端行为完全一致（`Room` 的 KMP 推荐用法），也不必要求用户机器上装了某个特定版本的
 * SQLite。
 *
 * 数据落在 `~/.cymusic/cymusic.db`，与偏好文件同目录——用户备份或迁移时
 * 整个目录拷走即可。
 */
object DesktopDatabase {

    private const val DB_NAME = "cymusic.db"

    @Volatile
    private var instance: CyMusicDatabase? = null

    fun get(): CyMusicDatabase =
        instance ?: synchronized(this) {
            instance ?: build().also { instance = it }
        }

    private fun build(): CyMusicDatabase {
        // Room 的 KMP 重载只认「数据库名」，所以先确保父目录存在，
        // 再用绝对路径作名字——这样无论从哪个工作目录启动，库都落在同一处。
        val dir = File(System.getProperty("user.home"), ".cymusic").apply { mkdirs() }
        val file = File(dir, DB_NAME)
        return Room.databaseBuilder<CyMusicDatabase>(name = file.absolutePath) {
            // KSP 生成的 _Impl；KMP 的 builder 要的是工厂而不是 Class。
            Class.forName(CyMusicDatabase::class.java.name + "_Impl")
                .getDeclaredConstructor()
                .newInstance() as CyMusicDatabase
        }
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .addMigrations(*CyMusicDatabase.ALL_MIGRATIONS)
            .build()
    }
}
