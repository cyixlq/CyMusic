package top.cyixlq.cymusic

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 播放快照的偏好文件迁移。
 *
 * 阶段 5 把快照从 `PreferenceManager` 的 `cy_music_uu` 挪到了 shared 的 `cy_music_shared`。
 * **键名相同、文件不同**，不迁移的话老用户升级后第一次启动播放页是空的
 * （第二次起才有数据，因为那时本版本已经写过一次）——这类「只在升级首启出现」的
 * 问题在开发机上永远复现不了，所以必须有测试钉住。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackSnapshotMigrationTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun legacy() = context.getSharedPreferences(CyMusicApp.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
    private fun current() = context.getSharedPreferences(CyMusicApp.SHARED_PREFS_NAME, Context.MODE_PRIVATE)

    private fun migrate() = CyMusicApp.migratePlaybackSnapshot(legacy(), current())

    @Test
    fun snapshotIsCopiedFromLegacyPrefs() {
        legacy().edit().putString(CyMusicApp.PLAYBACK_SNAPSHOT_KEY, """{"songs":[]}""").commit()

        migrate()

        assertEquals(
            "老用户的播放进度必须搬过来，否则升级首启播放页为空",
            """{"songs":[]}""",
            current().getString(CyMusicApp.PLAYBACK_SNAPSHOT_KEY, null),
        )
    }

    /** 新文件已经有值时不覆盖：那是本版本自己写的，更新。 */
    @Test
    fun existingCurrentValueIsNotOverwritten() {
        legacy().edit().putString(CyMusicApp.PLAYBACK_SNAPSHOT_KEY, "old").commit()
        current().edit().putString(CyMusicApp.PLAYBACK_SNAPSHOT_KEY, "new").commit()

        migrate()

        assertEquals("new", current().getString(CyMusicApp.PLAYBACK_SNAPSHOT_KEY, null))
    }

    /** 全新安装：两个文件都没有，迁移是空操作，不能凭空空写一个键出来。 */
    @Test
    fun freshInstallWritesNothing() {
        migrate()

        assertNull(current().getString(CyMusicApp.PLAYBACK_SNAPSHOT_KEY, null))
    }

    /** 幂等：重复启动调用多次，值保持不变。 */
    @Test
    fun migrationIsIdempotent() {
        legacy().edit().putString(CyMusicApp.PLAYBACK_SNAPSHOT_KEY, "v").commit()

        migrate()
        migrate()
        migrate()

        assertEquals("v", current().getString(CyMusicApp.PLAYBACK_SNAPSHOT_KEY, null))
    }

    /** 只搬快照这一个键，不把旧文件整体复制过来（旧文件里有阶段 3 之前的临时态数据）。 */
    @Test
    fun otherLegacyKeysAreNotCopied() {
        legacy().edit().putString("some_legacy_key", "x").commit()
        legacy().edit().putString(CyMusicApp.PLAYBACK_SNAPSHOT_KEY, "v").commit()

        migrate()

        assertNull(current().getString("some_legacy_key", null))
    }
}
