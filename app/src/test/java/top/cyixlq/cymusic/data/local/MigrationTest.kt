package top.cyixlq.cymusic.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 验证 v1 → v2 迁移（M6 新增 download_record 表）。
 *
 * 之前 schema 变了但版本号没升，导致 Room 校验失败、进入播放页崩溃。
 * 这里用纯 SQL 构造 v1 结构的数据文件（不依赖测试源集的 KSP 生成代码），
 * 验证迁移后旧数据保留且新表可用。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationTest {

    private lateinit var context: Context
    private val dbName = "migration-test.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    /** 用纯 SQL 建立 v1 结构并写入一条自建歌单及其歌曲。 */
    private fun createV1Database() {
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `playlist` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `cover_url` TEXT,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `playlist_song` (
                `playlist_id` INTEGER NOT NULL,
                `platform` TEXT NOT NULL,
                `song_id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `artist` TEXT NOT NULL,
                `album` TEXT,
                `duration_sec` INTEGER,
                `cover_url` TEXT,
                `qualities` TEXT NOT NULL,
                `extra_json` TEXT NOT NULL,
                `added_at` INTEGER NOT NULL,
                `position` INTEGER NOT NULL,
                PRIMARY KEY(`playlist_id`, `platform`, `song_id`),
                FOREIGN KEY(`playlist_id`) REFERENCES `playlist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        // Room 的 identity 表：标记该文件为 v1
        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, '$V1_IDENTITY_HASH')")
        db.execSQL("INSERT INTO playlist (name, cover_url, created_at, updated_at) VALUES ('旧歌单', NULL, 1, 1)")
        db.execSQL(
            "INSERT INTO playlist_song (playlist_id, platform, song_id, name, artist, album, " +
                "duration_sec, cover_url, qualities, extra_json, added_at, position) " +
                "VALUES (1, 'kw', '1', '旧歌', '歌手', NULL, 200, NULL, '320k', '{}', 1, 0)",
        )
        db.version = 1
        db.close()
    }

    @Test
    fun migrationPreservesPlaylistsAndAddsDownloadTable() = runBlocking {
        createV1Database()

        val migrated = Room.databaseBuilder(context, CyMusicDatabase::class.java, dbName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .build()

        val dao = migrated.playlistDao()
        assertEquals(1, dao.observePlaylists().first().size)
        assertEquals(1, dao.songCount(1))

        migrated.downloadTaskDao().upsert(
            DownloadTaskEntity(
                platform = "kw",
                songId = "1",
                quality = "320k",
                songName = "旧歌",
                artist = "歌手",
                fileName = "旧歌 - 歌手.mp3",
                mediaUri = "content://media/1",
                sizeBytes = 1024,
                status = DownloadStatus.DONE,
                progress = 100,
                createdAt = 2,
            ),
        )
        assertEquals(true, migrated.downloadTaskDao().existsDone("kw", "1", "320k"))
        migrated.close()
    }

    /**
     * v2 的 `download_record` 在 v3 迁移后必须全部保留为已完成任务。
     * 这是本次升级最需要守护的点：用户已下载的文件不能因为改表而丢失记录。
     */
    @Test
    fun migrationV2ToV3KeepsExistingDownloadRecords() = runBlocking {
        createV2DatabaseWithDownloadRecord()

        val migrated = Room.databaseBuilder(context, CyMusicDatabase::class.java, dbName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .build()

        val tasks = migrated.downloadTaskDao().observeAll().first()
        assertEquals(1, tasks.size)
        val task = tasks.first()
        assertEquals("kw", task.platform)
        assertEquals("1", task.songId)
        assertEquals("320k", task.quality)
        assertEquals(DownloadStatus.DONE, task.status)
        assertEquals(100, task.progress)
        assertEquals("content://media/1", task.mediaUri)
        assertEquals(1024L, task.sizeBytes)
        migrated.close()
    }

    /**
     * 造一个 v2 数据库：先按 v1 建库，再手工执行 MIGRATION_1_2，
     * 并写入一条已完成的下载记录，最后把 version 置为 2。
     */
    private fun createV2DatabaseWithDownloadRecord() {
        createV1Database()
        val file = context.getDatabasePath(dbName)
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `download_record` (
                `platform` TEXT NOT NULL,
                `song_id` TEXT NOT NULL,
                `quality` TEXT NOT NULL,
                `file_name` TEXT NOT NULL,
                `media_uri` TEXT NOT NULL,
                `size_bytes` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL,
                PRIMARY KEY(`platform`, `song_id`, `quality`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "INSERT INTO `download_record` " +
                "(platform, song_id, quality, file_name, media_uri, size_bytes, created_at) " +
                "VALUES ('kw', '1', '320k', '旧歌 - 歌手.mp3', 'content://media/1', 1024, 2)",
        )
        db.version = 2
        db.close()
    }

    /**
     * v3 → v4：下载任务新增 `extra` 列，旧记录保留且新列可读写。
     *
     * `extra` 承载歌词接口需要的平台字段（kg 的 hash），缺列会让旧库无法打开。
     */
    @Test
    fun migrationV3ToV4AddsExtraColumn() = runBlocking {
        createV2DatabaseWithDownloadRecord()
        // 先整链升级一次（MIGRATION_2_3 会把 download_record 转成 download_task）。
        // 这里必须带上全部迁移：Room 会一次性迁到当前版本，缺一段就会抛异常。
        run {
            val upgraded = Room.databaseBuilder(context, CyMusicDatabase::class.java, dbName)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
                .build()
            upgraded.close()
        }

        val migrated = Room.databaseBuilder(context, CyMusicDatabase::class.java, dbName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .build()

        val dao = migrated.downloadTaskDao()
        val tasks = dao.observeAll().first()
        assertEquals(1, tasks.size)
        assertEquals(DownloadStatus.DONE, tasks.first().status)
        // 旧记录 extra 为空，不影响本地播放
        assertNull(tasks.first().extraJson)

        // 新列可正常写入并读回
        migrated.close()
        val reopened = Room.databaseBuilder(context, CyMusicDatabase::class.java, dbName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .build()
        reopened.downloadTaskDao().upsert(
            DownloadTaskEntity(
                platform = "kg",
                songId = "9",
                quality = "128k",
                songName = "歌",
                artist = "手",
                fileName = "歌 - 手.mp3",
                mediaUri = "content://media/9",
                status = DownloadStatus.DONE,
                progress = 100,
                createdAt = 3,
                extraJson = """{"hash":"ABC"}""",
            ),
        )
        assertEquals("""{"hash":"ABC"}""", reopened.downloadTaskDao().find("kg", "9", "128k")!!.extraJson)
        reopened.close()
    }

    @Test
    fun openingV2DatabaseWithoutMigrationFailsForV1File() {
        createV1Database()
        // 不提供迁移时应抛异常，正是用户遇到的崩溃原因。
        assertThrows(IllegalStateException::class.java) {
            Room.databaseBuilder(context, CyMusicDatabase::class.java, dbName)
                .build()
                .openHelper
                .writableDatabase
        }
    }

    private companion object {
        /** v1 的 identity hash 只要与 v2 不同即可触发校验；这里用固定占位值。 */
        const val V1_IDENTITY_HASH = "v1-placeholder-identity"
    }
}
