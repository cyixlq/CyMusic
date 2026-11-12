package top.cyixlq.cymusic.ui.playlists

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import top.cyixlq.cymusic.data.repository.PlaylistTagStore
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag

/**
 * 歌单页的标签筛选交互。
 *
 * 页签文字在选中标签后要变成「最新-运动」；再次点击当前页签弹出标签浮窗；
 * 点击非当前页签只切页，不弹浮窗。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PlaylistsTagScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val tags = listOf(
        PlaylistTag("366-10000", "运动", "场景"),
        PlaylistTag("354-10000", "睡眠", "场景"),
        PlaylistTag("393-10000", "流行", "曲风流派"),
    )

    private fun setPage() {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PlaylistsPage(
                        onOpenPlaylist = {},
                        bottomContentPadding = androidx.compose.ui.unit.Dp.Hairline,
                        viewModel = PlaylistsViewModel(
                            fixedPlatform = Platform.KW,
                            playlistsProvider = { _, _, _, _ ->
                                PageResult(listOf(playlist("p1", "示例歌单")), null)
                            },
                            tagsProvider = { _, _ -> tags },
                            sortsProvider = { listOf(PlaylistSort.NEW, PlaylistSort.HOT) },
                            // 用内存存储，避免把标签选择写进真实的 SharedPreferences。
                            tagStore = PlaylistTagStore(object : StringStore {
                                private val map = mutableMapOf<String, String>()
                                override fun getString(key: String): String? = map[key]
                                override fun putString(key: String, value: String) { map[key] = value }
                            }),
                        ),
                    )
                }
            }
        }
    }

    @Test
    fun tappingSelectedTabOpensTagSheetAndAppliesTag() {
        setPage()
        composeTestRule.onNodeWithText("最新", useUnmergedTree = true).performClick()
        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithText("运动").assertIsDisplayed()
        composeTestRule.onNodeWithText("全部").assertIsDisplayed()

        composeTestRule.onNodeWithText("运动").performClick()
        // 选中后页签文本要带上标签名。
        composeTestRule.onNodeWithText("最新-运动").assertIsDisplayed()
    }

    @Test
    fun tagSheetShowsGroupedTags() {
        setPage()
        composeTestRule.onNodeWithText("最新", useUnmergedTree = true).performClick()
        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithText("场景").assertIsDisplayed()
        composeTestRule.onNodeWithText("曲风流派").assertIsDisplayed()
        composeTestRule.onNodeWithText("流行").assertIsDisplayed()
    }

    @Test
    fun tappingOtherTabSwitchesPageWithoutOpeningSheet() {
        setPage()
        composeTestRule.onNodeWithText("最新", useUnmergedTree = true).performClick()
        composeTestRule.onNodeWithText("最热", useUnmergedTree = true).performClick()

        // 切页不应弹浮窗，浮窗里的「全部」不应出现。
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("全部").fetchSemanticsNodes().size,
        )
    }

    private fun playlist(id: String, name: String) = PlaylistSummary(
        platform = Platform.KW,
        id = id,
        name = name,
        cover = null,
        author = "",
        playCount = 0,
        favoriteCount = null,
        songCount = 0,
        description = null,
    )
}
