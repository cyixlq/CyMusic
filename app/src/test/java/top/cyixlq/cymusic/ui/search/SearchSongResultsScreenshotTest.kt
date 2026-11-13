package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SearchSongResultsScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun searchResultsUseHomeStyleRowsAndHideUnavailableDownloadActions() {
        val songs = listOf(
            song("result-1", "搜索结果歌曲", "示例歌手"),
            song("result-2", "列表歌曲", "另一位歌手")
        )

        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SearchSongResults(
                        modifier = Modifier.fillMaxSize(),
                        isRefreshing = false,
                        songs = songs,
                        hasError = false,
                        onRefresh = {}
                    )
                }
            }
        }

        composeTestRule.onRoot().captureRoboImage()
        composeTestRule.onNodeWithText("搜索结果歌曲").assertIsDisplayed()
        composeTestRule.onNodeWithText("列表歌曲").assertIsDisplayed()
        assertEquals(
            1,
            composeTestRule.onAllNodesWithText("搜索结果歌曲", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )

        composeTestRule.onNodeWithContentDescription("搜索结果歌曲 的更多操作").performClick()

        composeTestRule.onNodeWithText("播放", substring = false).assertIsDisplayed()
        composeTestRule.onNodeWithText("下一首播放", substring = false).assertIsDisplayed()
        composeTestRule.onNodeWithText("加入播放队列", substring = false).assertIsDisplayed()
        composeTestRule.onNodeWithText("添加到歌单", substring = false).assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("FLAC下载", substring = false)
                .fetchSemanticsNodes().size
        )
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("MP3下载", substring = false)
                .fetchSemanticsNodes().size
        )
    }

    private fun song(id: String, name: String, artist: String) = Song(
        platform = Platform.KW,
        id = id,
        name = name,
        artist = artist,
        album = null,
        duration = 0L,
        cover = null,
        availableQualities = emptyList(),
    )
}
