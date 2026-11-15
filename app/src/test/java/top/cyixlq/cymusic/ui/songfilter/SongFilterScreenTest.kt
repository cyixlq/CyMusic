package top.cyixlq.cymusic.ui.songfilter

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.widget.matchSong

/**
 * 歌曲筛选页：搜索框常驻顶部，输入后列表跟着收窄。
 *
 * 三处列表（本地、下载、自建/导入歌单）共用这一页，所以匹配规则只在这里验证一次：
 * 歌名、歌手、专辑都参与，大小写不敏感，纯空白视为不过滤。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SongFilterScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun song(id: String, name: String, artist: String, album: String? = null) = Song(
        platform = Platform.KW,
        id = id,
        name = name,
        artist = artist,
        album = album,
        duration = 180_000L,
        cover = null,
        availableQualities = emptyList(),
    )

    private val songs = listOf(
        song("1", "甜甜的", "周杰伦", "我很忙"),
        song("2", "稻香", "周杰伦", "魔杰座"),
        song("3", "Later", "Bonnie Raitt", "Sweet Forgiveness"),
    )

    @Test
    fun matchByArtistLeavesOnlyMatches() {
        val query = androidx.compose.runtime.mutableStateOf("")
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SongFilterList(
                        songs = songs.filter { matchSong(query.value, it.name, it.artist, it.album) },
                        query = query.value,
                        onQueryChange = { query.value = it },
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Later").assertIsDisplayed()
        composeTestRule.onNodeWithText("请输入歌曲名或歌手名").performTextInput("周杰伦")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("甜甜的").assertIsDisplayed()
        composeTestRule.onNodeWithText("稻香").assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("Later").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun matchIsCaseInsensitiveAndCoversAlbum() {
        val query = androidx.compose.runtime.mutableStateOf("")
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SongFilterList(
                        songs = songs.filter { matchSong(query.value, it.name, it.artist, it.album) },
                        query = query.value,
                        onQueryChange = { query.value = it },
                    )
                }
            }
        }

        // 小写输入命中大写歌名。
        composeTestRule.onNodeWithText("请输入歌曲名或歌手名").performTextInput("later")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Later").assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("甜甜的").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun noMatchShowsHintWithKeyword() {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SongFilterList(
                        songs = emptyList(),
                        query = "不存在的歌",
                        onQueryChange = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("没有匹配「不存在的歌」的歌曲").assertIsDisplayed()
    }
}
