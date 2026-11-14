package top.cyixlq.cymusic.ui.localmusic

import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import top.cyixlq.cymusic.ui.widget.matchSong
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
                        allSongs = emptyList(),
                        songs = emptyList(),
                        query = "",
                        onQueryChange = {},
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
                        allSongs = emptyList(),
                        songs = emptyList(),
                        query = "",
                        onQueryChange = {},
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
                        allSongs = songs,
                        songs = songs,
                        query = "",
                        onQueryChange = {},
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

    /** 有歌曲时长筛框常驻；按歌手筛选后只剩匹配项。 */
    @Test
    fun filterNarrowsListByArtist() {
        val all = listOf(
            localSong("1", "甜甜的", "周杰伦"),
            localSong("2", "稻香", "周杰伦"),
            localSong("3", "后来", "刘若英"),
        )
        // 用 Compose 状态而不是普通 var：输入后需要触发重组，列表才会跟着筛。
        val query = mutableStateOf("")
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LocalSongsTab(
                        allSongs = all,
                        songs = all.filter { matchSong(query.value, it.name, it.artist, it.album) },
                        query = query.value,
                        onQueryChange = { query.value = it },
                        scanning = false,
                        onScan = {},
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(),
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("搜索歌名或歌手").assertIsDisplayed()
        composeTestRule.onNodeWithText("共 3 首").assertIsDisplayed()

        composeTestRule.onNodeWithText("搜索歌名或歌手").performTextInput("周杰伦")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("共 2 首").assertIsDisplayed()
        composeTestRule.onNodeWithText("后来").assertDoesNotExist()
    }

    /** 筛不到任何歌时给出明确提示，而不是一片空白。 */
    @Test
    fun filterWithNoMatchShowsHint() {
        val all = listOf(localSong("1", "甜甜的", "周杰伦"))
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LocalSongsTab(
                        allSongs = all,
                        songs = emptyList(),
                        query = "不存在的歌",
                        onQueryChange = {},
                        scanning = false,
                        onScan = {},
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(),
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("没有匹配「不存在的歌」的歌曲").assertIsDisplayed()
    }

    /** 本地歌的更多菜单里不应出现「下载」：文件已在设备上。 */
    @Test
    fun localSongHasNoDownloadEntry() {
        val songs = listOf(localSong("1", "甜甜的", "周杰伦"))
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LocalSongsTab(
                        allSongs = songs,
                        songs = songs,
                        query = "",
                        onQueryChange = {},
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
