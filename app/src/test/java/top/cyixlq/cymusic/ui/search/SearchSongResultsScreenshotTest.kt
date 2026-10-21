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
import top.cyixlq.cymusic.model.bean.SongInfo

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SearchSongResultsScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun searchResultsUseHomeStyleRowsAndHideUnavailableDownloadActions() {
        val songs = listOf(
            SongInfo("result-1", "搜索结果歌曲", "示例歌手", "", "", emptyList()),
            SongInfo(
                "result-2",
                "列表歌曲",
                "另一位歌手",
                "",
                "",
                listOf(
                    "FLAC下载\$\$https://example.com/song.flac",
                    "MP3下载\$\$https://example.com/song.mp3"
                )
            )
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
        assertEquals(
            2,
            composeTestRule.onAllNodesWithText("添加到播放列表", substring = false)
                .fetchSemanticsNodes().size
        )
        composeTestRule.onNodeWithText("下一首播放", substring = false).assertIsDisplayed()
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

    @Test
    fun searchResultsOnlyShowDownloadFormatsWithLinks() {
        val song = SongInfo(
            "flac-only",
            "仅FLAC歌曲",
            "示例歌手",
            "",
            "",
            listOf("FLAC下载\$\$https://example.com/song.flac")
        )

        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SearchSongResults(
                        modifier = Modifier.fillMaxSize(),
                        isRefreshing = false,
                        songs = listOf(song),
                        hasError = false,
                        onRefresh = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("仅FLAC歌曲 的更多操作").performClick()

        composeTestRule.onNodeWithText("FLAC下载", substring = false).assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("MP3下载", substring = false)
                .fetchSemanticsNodes().size
        )
    }

    @Test
    fun searchResultsShowMp3DownloadActionWithoutFlacLink() {
        val song = SongInfo(
            "mp3-only",
            "仅MP3歌曲",
            "示例歌手",
            "",
            "",
            listOf("MP3下载\$\$https://example.com/song.mp3")
        )

        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SearchSongResults(
                        modifier = Modifier.fillMaxSize(),
                        isRefreshing = false,
                        songs = listOf(song),
                        hasError = false,
                        onRefresh = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("仅MP3歌曲 的更多操作").performClick()

        composeTestRule.onNodeWithText("MP3下载", substring = false).assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("FLAC下载", substring = false)
                .fetchSemanticsNodes().size
        )
    }
}
