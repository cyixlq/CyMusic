package top.cyixlq.cymusic.ui.localmusic

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

/**
 * 本地歌曲的删除入口。
 *
 * 本地歌没有下载与收藏入口（文件已在设备上、歌单表不存 localUri），
 * 但必须提供「删除」，且删除走确认框而不是点一下就删。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LocalSongDeleteMenuTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun localSong(id: String, name: String) = Song(
        platform = Platform.LOCAL,
        id = id,
        name = name,
        artist = "歌手",
        album = null,
        duration = 180_000L,
        cover = null,
        availableQualities = emptyList(),
        localUri = "content://media/external/audio/media/$id",
    )

    private fun setList(onDelete: (Song) -> Unit) {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LocalSongsTab(
                        allSongs = listOf(localSong("1", "甜甜的")),
                        songs = listOf(localSong("1", "甜甜的")),
                        query = "",
                        onQueryChange = {},
                        scanning = false,
                        onScan = {},
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(),
                        onDelete = onDelete,
                    )
                }
            }
        }
    }

    @Test
    fun menuOffersDelete() {
        setList {}

        composeTestRule.onNodeWithContentDescription("甜甜的 的更多操作").performClick()

        composeTestRule.onNodeWithText("删除").assertIsDisplayed()
        assertEquals(
            "本地歌不应有下载入口",
            0,
            composeTestRule.onAllNodesWithText("下载", substring = false).fetchSemanticsNodes().size,
        )
        assertEquals(
            "本地歌不应有收藏入口",
            0,
            composeTestRule.onAllNodesWithText("添加到歌单", substring = false).fetchSemanticsNodes().size,
        )
    }

    @Test
    fun tappingDeletePassesSongToCallback() {
        var deleted: Song? = null
        setList { deleted = it }

        composeTestRule.onNodeWithContentDescription("甜甜的 的更多操作").performClick()
        composeTestRule.onNodeWithText("删除").performClick()

        assertEquals("甜甜的", deleted?.name)
        assertTrue("删除对象应是本地歌", deleted!!.platform == Platform.LOCAL)
    }
}
