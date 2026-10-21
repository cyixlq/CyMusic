package top.cyixlq.cymusic.ui.home

import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.cyixlq.cymusic.model.bean.SongInfo

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class HomeSongFeedScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun toolbarTitleShowsNewAndHotTitlesAndSubtitles() {
        composeTestRule.setContent {
            MaterialTheme {
                Column {
                    HomeToolbarTitle(isNewSongsPage = true)
                    HomeToolbarTitle(isNewSongsPage = false)
                }
            }
        }

        composeTestRule.onNodeWithText("最新收录").assertIsDisplayed()
        composeTestRule.onNodeWithText("看看最近收录的歌曲").assertIsDisplayed()
        composeTestRule.onNodeWithText("热门歌曲").assertIsDisplayed()
        composeTestRule.onNodeWithText("按热度浏览歌曲").assertIsDisplayed()
    }

    @Test
    fun emptyHomeSongFeed_showsEmptyStateAndRetries() {
        var retryCount = 0

        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeSongFeed(
                        modifier = Modifier.fillMaxSize(),
                        songs = emptyList(),
                        isLoading = false,
                        error = null,
                        onRefresh = { retryCount++ }
                    )
                }
            }
        }

        composeTestRule.onRoot().captureRoboImage()
        composeTestRule.onNodeWithText("暂无歌曲").assertIsDisplayed()
        composeTestRule.onNodeWithText("重试").performClick()
        assertEquals(1, retryCount)
    }

    @Test
    fun emptyHomeSongFeed_showsInitialLoadingState() {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeSongFeed(
                        modifier = Modifier.fillMaxSize(),
                        songs = emptyList(),
                        isLoading = true,
                        error = null,
                        onRefresh = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("正在加载歌曲…").assertIsDisplayed()
    }

    @Test
    fun populatedHomeSongFeed_showsActionsBeforeFeaturedSongWithoutCountChip() {
        val songs = listOf(
            SongInfo("new-1", "焦点歌曲", "示例歌手", "", "", emptyList()),
            SongInfo("new-2", "列表歌曲", "另一位歌手", "", "", emptyList())
        )

        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeSongFeed(
                        modifier = Modifier.fillMaxSize(),
                        songs = songs,
                        isLoading = false,
                        error = null,
                        onRefresh = {}
                    )
                }
            }
        }

        composeTestRule.onRoot().captureRoboImage()
        composeTestRule.onNodeWithText("播放全部").assertIsDisplayed()
        composeTestRule.onNodeWithText("添加到播放列表").assertIsDisplayed()
        composeTestRule.onNodeWithText("焦点歌曲").assertIsDisplayed()
        assertEquals(
            1,
            composeTestRule.onAllNodesWithText("焦点歌曲", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("2 首歌曲").fetchSemanticsNodes().size
        )

        val actionsBounds = composeTestRule.onNodeWithText("播放全部")
            .fetchSemanticsNode().boundsInRoot
        val featuredBounds = composeTestRule.onNodeWithText("焦点歌曲")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(actionsBounds.bottom <= featuredBounds.top)
    }

    @Test
    fun songOverflowMenuShowsPlaybackQueueAndDownloadActions() {
        val songs = listOf(
            SongInfo("new-1", "焦点歌曲", "示例歌手", "", "", emptyList()),
            SongInfo(
                "new-2",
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
                    HomeSongFeed(
                        modifier = Modifier.fillMaxSize(),
                        songs = songs,
                        isLoading = false,
                        error = null,
                        onRefresh = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("列表歌曲").performScrollTo()
        composeTestRule.onNodeWithContentDescription("列表歌曲 的更多操作").performClick()

        composeTestRule.onNodeWithText("播放", substring = false).assertIsDisplayed()
        assertEquals(
            2,
            composeTestRule.onAllNodesWithText("添加到播放列表", substring = false)
                .fetchSemanticsNodes().size
        )
        composeTestRule.onNodeWithText("下一首播放", substring = false).assertIsDisplayed()
        composeTestRule.onNodeWithText("FLAC下载", substring = false).assertIsDisplayed()
        composeTestRule.onNodeWithText("MP3下载", substring = false).assertIsDisplayed()
    }

    @Test
    fun songOverflowMenuHidesDownloadActionsWithoutLinks() {
        val song = SongInfo("new-1", "无下载链接歌曲", "示例歌手", "", "", emptyList())

        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeSongFeed(
                        modifier = Modifier.fillMaxSize(),
                        songs = listOf(song),
                        isLoading = false,
                        error = null,
                        onRefresh = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("无下载链接歌曲 的更多操作")
            .performClick()

        composeTestRule.onNodeWithText("播放", substring = false).assertIsDisplayed()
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
}
