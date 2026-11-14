package top.cyixlq.cymusic.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v4 → v5 迁移：新增 `local_song` 表。
 *
 * 升级不能丢已有的歌单与下载记录；新表初始为空，等用户扫描才填充。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration4To5Test {

    private lateinit var context: Context
    private val dbName = "migration-4-5.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    private fun createV4Database() {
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
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `download_task` (
                `platform` TEXT NOT NULL,
                `song_id` TEXT NOT NULL,
                `quality` TEXT NOT NULL,
                `song_name` TEXT NOT NULL,
                `artist` TEXT NOT NULL,
                `album` TEXT,
                `cover` TEXT,
                `duration` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                `progress` INTEGER NOT NULL,
                `file_name` TEXT NOT NULL,
                `media_uri` TEXT,
                `size_bytes` INTEGER NOT NULL,
                `error` TEXT,
                `created_at` INTEGER NOT NULL,
                `extra` TEXT,
                PRIMARY KEY(`platform`, `song_id`, `quality`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, 'v4-placeholder')")
        db.execSQL("INSERT INTO playlist (name, cover_url, created_at, updated_at) VALUES ('旧歌单', NULL, 1, 1)")
        db.execSQL(
            "INSERT INTO download_task (platform, song_id, quality, song_name, artist, album, cover, " +
                "duration, status, progress, file_name, media_uri, size_bytes, error, created_at, extra) " +
                "VALUES ('kw', '1', '320k', '旧歌', '歌手', NULL, NULL, 0, 'done', 100, 'a.mp3', " +
                "'content://media/1', 1024, NULL, 2, NULL)",
        )
        db.version = 4
        db.close()
    }

    @Test
    fun migrationKeepsExistingDataAndAddsLocalSongTable() = runBlocking {
        createV4Database()

        val migrated = Room.databaseBuilder(context, CyMusicDatabase::class.java, dbName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .build()

        assertEquals(1, migrated.playlistDao().observePlaylists().first().size)
        assertEquals(1, migrated.downloadTaskDao().observeAll().first().size)
        assertEquals("新表初始为空", 0, migrated.localSongDao().count())

        migrated.localSongDao().upsertAll(
            listOf(
                LocalSongEntity(
                    songId = "9",
                    name = "本地歌",
                    artist = "歌手",
                    album = null,
                    duration = 1000L,
                    cover = null,
                    localUri = "content://media/external/audio/media/9",
                    scannedAt = 3,
                ),
            ),
        )
        assertEquals(1, migrated.localSongDao().count())
        migrated.close()
    }
}
