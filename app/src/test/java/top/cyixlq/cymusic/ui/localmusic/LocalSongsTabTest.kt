package top.cyixlq.cymusic.ui.localmusic

import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

/**
 * 本地歌曲页签的空态与列表态。
 *
 * 空态必须给出「扫描本地歌曲」入口，否则用户没有任何办法主动触发扫描；
 * 列表态要提供播放全部与批量操作的目标列表。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class LocalSongsTabTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun localSong(id: String, name: String, artist: String) = Song(
        platform = Platform.LOCAL,
        id = id,
        name = name,
        artist = artist,
        album = null,
        duration = 180_000L,
        cover = null,
        availableQualities = emptyList(),
        localUri = "content://media/external/audio/media/$id",
    )

    /** 空列表时展示「扫描本地歌曲」按钮，点击触发扫描。 */
    @Test
    fun emptyStateShowsScanButton() {
        var scanCalls = 0
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LocalSongsTab(
                        songs = emptyList(),
                        scanning = false,
                        onScan = { scanCalls++ },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(),
                    )
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithText("还没有扫描到本地歌曲").assertIsDisplayed()
        composeTestRule.onNodeWithText("扫描本地歌曲").performClick()

        assertEquals(1, scanCalls)
    }

    /** 扫描中且尚无结果时展示进度，不显示扫描按钮。 */
    @Test
    fun scanningShowsProgress() {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LocalSongsTab(
                        songs = emptyList(),
                        scanning = true,
                        onScan = {},
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(),
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("正在扫描本地歌曲…").assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("扫描本地歌曲").fetchSemanticsNodes().size,
        )
    }

    /** 有歌曲时展示列表、曲目数与播放全部；本地歌不应出现下载入口。 */
    @Test
    fun songsShowListAndCount() {
        val songs = listOf(
            localSong("1", "甜甜的", "周杰伦"),
            localSong("2", "稻香", "周杰伦"),
        )
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LocalSongsTab(
                        songs = songs,
                        scanning = false,
                        onScan = {},
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(),
                    )
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithText("甜甜的").assertIsDisplayed()
        composeTestRule.onNodeWithText("稻香").assertIsDisplayed()
        composeTestRule.onNodeWithText("共 2 首").assertIsDisplayed()
        composeTestRule.onNodeWithText("播放全部").assertIsDisplayed()
    }

    /**
     * 列表头部只有搜索图标与「多选」，不再常驻输入框。
     *
     * 输入框挪到独立搜索页后，列表滚动时不该再被一整行输入框占掉高度。
     */
    @Test
    fun headerShowsSearchIconAndBatchEntry() {
        var searchCalls = 0
        val songs = listOf(localSong("1", "甜甜的", "周杰伦"))
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LocalSongsTab(
                        songs = songs,
                        scanning = false,
                        onScan = {},
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(),
                        onSearch = { searchCalls++ },
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("搜索").performClick()
        assertEquals(1, searchCalls)
        composeTestRule.onNodeWithText("多选").assertIsDisplayed()
        assertEquals(
            "列表里不该再常驻输入框",
            0,
            composeTestRule.onAllNodesWithText("请输入歌曲名或歌手名").fetchSemanticsNodes().size,
        )
    }

    /** 本地歌的更多菜单里不应出现「下载」：文件已在设备上。 */
    @Test
    fun localSongHasNoDownloadEntry() {
        val songs = listOf(localSong("1", "甜甜的", "周杰伦"))
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LocalSongsTab(
                        songs = songs,
                        scanning = false,
                        onScan = {},
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(),
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("甜甜的 的更多操作").performClick()

        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("下载", substring = false).fetchSemanticsNodes().size,
        )
        assertEquals(
            "本地歌收藏进歌单后会丢 localUri，不能提供该入口",
            0,
            composeTestRule.onAllNodesWithText("添加到歌单", substring = false).fetchSemanticsNodes().size,
        )
    }
}
