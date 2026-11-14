package top.cyixlq.cymusic.ui.playlists

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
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
 * 歌单页的分类页签交互。
 *
 * 分类是独立页签：页签文字默认是「全部」+ 向下的三角，点开浮窗后三角翻转朝上；
 * 再点一次页签、点空白处、或选中一个标签都会收起浮窗。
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

    /** 默认态：分类页签显示「全部」，浮窗未展开。 */
    @Test
    fun tagsTabDefaultsToAllWithoutSheet() {
        setPage()
        composeTestRule.onNodeWithText("全部").assertIsDisplayed()
        assertEquals(
            "浮窗未展开时不该有标签可点",
            0,
            composeTestRule.onAllNodesWithText("运动").fetchSemanticsNodes().size,
        )
    }

    /** 点分类页签展开浮窗，标签按分组显示。 */
    @Test
    fun tappingTagsTabOpensSheet() {
        setPage()
        composeTestRule.onNodeWithText("全部").performClick()
        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithText("运动").assertIsDisplayed()
        composeTestRule.onNodeWithText("场景").assertIsDisplayed()
        composeTestRule.onNodeWithText("曲风流派").assertIsDisplayed()
        composeTestRule.onNodeWithText("流行").assertIsDisplayed()
    }

    /** 再点一次分类页签收起浮窗。 */
    @Test
    fun tappingTagsTabAgainCollapsesSheet() {
        setPage()
        composeTestRule.onNodeWithText("全部").performClick()
        composeTestRule.onNodeWithText("运动").assertIsDisplayed()

        // 浮窗里的「全部」和页签的「全部」同名，页签是树里的第一个。
        composeTestRule.onAllNodesWithText("全部").onFirst().performClick()

        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("运动").fetchSemanticsNodes().size,
        )
    }

    /** 选中标签后页签文字变成该分类，浮窗收起。 */
    @Test
    fun selectingTagRenamesTabAndClosesSheet() {
        setPage()
        composeTestRule.onNodeWithText("全部").performClick()
        composeTestRule.onNodeWithText("运动").performClick()

        composeTestRule.onNodeWithText("运动").assertIsDisplayed()
        // 浮窗里的「睡眠」应已随浮窗收起。
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("睡眠").fetchSemanticsNodes().size,
        )
        composeTestRule.onRoot().captureRoboImage()
    }

    /** 切到排序页签会把浮窗一并收起。 */
    @Test
    fun switchingToSortTabClosesSheet() {
        setPage()
        composeTestRule.onNodeWithText("全部").performClick()
        composeTestRule.onNodeWithText("最新").performClick()

        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("曲风流派").fetchSemanticsNodes().size,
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
