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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v6 → v7 迁移：`playlist` 增加来源平台与在线歌单 ID。
 *
 * 老库里的歌单必须保留，且两列为空 —— 它们都是手动新建的，不该被当成导入歌单。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration6To7Test {

    private lateinit var context: Context
    private val dbName = "migration-6-7.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    private fun createV6Database() {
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
                `local_uri` TEXT,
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
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, 'v6-placeholder')")
        db.execSQL("INSERT INTO playlist (name, cover_url, created_at, updated_at) VALUES ('旧歌单', NULL, 1, 1)")
        db.version = 6
        db.close()
    }

    @Test
    fun migrationKeepsPlaylistsAndLeavesSourceColumnsEmpty() = runBlocking {
        createV6Database()

        val migrated = Room.databaseBuilder(context, CyMusicDatabase::class.java, dbName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .build()

        val playlist = migrated.playlistDao().observePlaylists().first().single()
        assertEquals("旧歌单", playlist.playlist.name)
        assertNull("老歌单不是导入的", playlist.playlist.sourcePlatform)
        assertNull(playlist.playlist.sourcePlaylistId)

        // 新列可写可读
        migrated.playlistDao().setSource(playlist.playlist.id, "kw", "2886046289", 2)
        val updated = migrated.playlistDao().find(playlist.playlist.id)!!
        assertEquals("kw", updated.sourcePlatform)
        assertEquals("2886046289", updated.sourcePlaylistId)
        migrated.close()
    }
}
