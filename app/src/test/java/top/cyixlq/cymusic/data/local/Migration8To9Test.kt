package top.cyixlq.cymusic.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v8 → v9 迁移：`playlist_song` 增加 `origin_keys`（换源身份全集）。
 *
 * 老库只有单锚点两列。迁移必须把已有的单锚点搬进全集，
 * 否则升级后「一行多身份」对历史数据不生效。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration8To9Test {

    private lateinit var context: Context
    private val dbName = "migration-8-9.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    private fun createV8Database() {
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `playlist` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `cover_url` TEXT,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `source_platform` TEXT,
                    `source_playlist_id` TEXT,
                    `anchors_ported` INTEGER NOT NULL DEFAULT 0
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
                    `local_uri` TEXT,
                    `origin_platform` TEXT,
                    `origin_song_id` TEXT,
                    PRIMARY KEY(`playlist_id`, `platform`, `song_id`),
                    FOREIGN KEY(`playlist_id`) REFERENCES `playlist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `download_task` (
                    `platform` TEXT NOT NULL, `song_id` TEXT NOT NULL, `quality` TEXT NOT NULL,
                    `song_name` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT, `cover` TEXT,
                    `duration` INTEGER NOT NULL, `status` TEXT NOT NULL, `progress` INTEGER NOT NULL,
                    `file_name` TEXT NOT NULL, `media_uri` TEXT, `size_bytes` INTEGER NOT NULL,
                    `error` TEXT, `created_at` INTEGER NOT NULL, `extra` TEXT,
                    PRIMARY KEY(`platform`, `song_id`, `quality`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `local_song` (
                    `song_id` TEXT NOT NULL, `name` TEXT NOT NULL, `artist` TEXT NOT NULL,
                    `album` TEXT, `duration` INTEGER NOT NULL, `cover` TEXT,
                    `local_uri` TEXT NOT NULL, `scanned_at` INTEGER NOT NULL,
                    PRIMARY KEY(`song_id`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, 'v8-placeholder')")
            db.execSQL(
                "INSERT INTO playlist (name, cover_url, created_at, updated_at, source_platform, source_playlist_id, anchors_ported) " +
                    "VALUES ('导入的歌单', NULL, 1, 1, 'tx', '7417527229', 1)",
            )
            // 一行换过源（带单锚点）、一行没换过（锚点为空）。
            db.execSQL(
                "INSERT INTO playlist_song VALUES " +
                    "(1, 'kg', '999', '外婆', '周杰伦', NULL, 244, NULL, '320k', '{}', 1, 0, NULL, 'tx', '003yFlNg1qTXf7')",
            )
            db.execSQL(
                "INSERT INTO playlist_song VALUES " +
                    "(1, 'tx', '0027gHes1HjRNe', '外婆', '周杰伦', NULL, 244, NULL, '320k', '{}', 1, 1, NULL, NULL, NULL)",
            )
            db.version = 8
        }
    }

    private fun openMigrated(): CyMusicDatabase =
        Room.databaseBuilder(context, CyMusicDatabase::class.java, dbName)
            .addMigrations(
                MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
                MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
            )
            .build()

    /** 老单锚点必须搬进全集，升级后立刻就能按多身份匹配。 */
    @Test
    fun migrationCopiesSingleAnchorIntoFullSet() = runBlocking {
        createV8Database()

        val db = openMigrated()
        try {
            val rows = db.playlistDao().songsOf(1)
            assertEquals(2, rows.size)

            val switched = rows.first { it.songId == "999" }
            assertEquals(setOf("tx:003yFlNg1qTXf7"), switched.originIdentities())

            val untouched = rows.first { it.songId == "0027gHes1HjRNe" }
            assertNull("没换过源的行不该凭空有身份", untouched.originKeys)
            assertEquals(emptySet<String>(), untouched.originIdentities())
        } finally {
            db.close()
        }
    }

    /** 新列可写可读：写全集后三列一致。 */
    @Test
    fun newColumnIsWritable() = runBlocking {
        createV8Database()

        val db = openMigrated()
        try {
            val dao = db.playlistDao()
            dao.setOriginKeys(1, "kg", "999", "tx", "003yFlNg1qTXf7", "tx:003yFlNg1qTXf7\ntx:0027gHes1HjRNe")

            val row = dao.findSong(1, "kg", "999")!!
            assertEquals("tx", row.originPlatform)
            assertEquals("003yFlNg1qTXf7", row.originSongId)
            assertEquals(setOf("tx:003yFlNg1qTXf7", "tx:0027gHes1HjRNe"), row.originIdentities())
        } finally {
            db.close()
        }
    }
}
