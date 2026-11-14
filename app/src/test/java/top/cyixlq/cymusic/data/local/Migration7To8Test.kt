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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v7 → v8 迁移：`playlist_song` 增加换源锚点，`playlist` 增加回填标记。
 *
 * 老库里的歌单与歌曲必须原样保留；新列的初值要能表达「还没换过源」，
 * 否则升级后同步会拿脏锚点去匹配。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration7To8Test {

    private lateinit var context: Context
    private val dbName = "migration-7-8.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    private fun createV7Database() {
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
                `updated_at` INTEGER NOT NULL,
                `source_platform` TEXT,
                `source_playlist_id` TEXT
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
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, 'v7-placeholder')")
        db.execSQL(
            "INSERT INTO playlist (name, cover_url, created_at, updated_at, source_platform, source_playlist_id) " +
                "VALUES ('导入的歌单', NULL, 1, 1, 'kw', '2886046289')",
        )
        db.execSQL(
            "INSERT INTO playlist_song VALUES (1, 'kg', '456', '歌', '歌手', NULL, 180, NULL, '320k', '{}', 1, 0, NULL)",
        )
        db.version = 7
        db.close()
    }

    @Test
    fun migrationKeepsRowsAndLeavesAnchorsEmpty() = runBlocking {
        createV7Database()

        val migrated = Room.databaseBuilder(context, CyMusicDatabase::class.java, dbName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .build()

        val playlist = migrated.playlistDao().observePlaylists().first().single().playlist
        assertEquals("导入的歌单", playlist.name)
        assertEquals("kw", playlist.sourcePlatform)

        val songs = migrated.playlistDao().songsOf(playlist.id)
        assertEquals(1, songs.size)
        assertNull("老行没有锚点", songs.single().originPlatform)
        assertNull(songs.single().originSongId)

        // 新列可写可读
        migrated.playlistDao().setAnchor(playlist.id, "kg", "456", "kw", "123")
        val updated = migrated.playlistDao().findSong(playlist.id, "kg", "456")!!
        assertEquals("kw", updated.originPlatform)
        assertEquals("123", updated.originSongId)
        migrated.close()
    }

    /**
     * 老歌单的 `anchors_ported` 必须是 0：它们可能有升级前换过源、还没记录锚点的行，
     * 第一次同步要跑一次内容比对兜底。新导入的歌单才直接置 1。
     */
    @Test
    fun migratedPlaylistNeedsAnchorPorting() = runBlocking {
        createV7Database()

        val migrated = Room.databaseBuilder(context, CyMusicDatabase::class.java, dbName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
            .build()

        val playlist = migrated.playlistDao().observePlaylists().first().single().playlist
        assertTrue("默认应为未回填", !playlist.anchorsPorted)

        migrated.playlistDao().markAnchorsPorted(playlist.id, 2)
        assertTrue(migrated.playlistDao().find(playlist.id)!!.anchorsPorted)
        migrated.close()
    }
}
