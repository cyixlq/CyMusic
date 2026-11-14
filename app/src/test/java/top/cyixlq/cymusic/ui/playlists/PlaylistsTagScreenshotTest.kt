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
 * 歌单页的分类页签交互。
 *
 * 分类是独立页签：页签文字是当前分类 + 三角，点开浮窗后三角翻转朝上；
 * 再点一次页签、点空白处、或选中一个标签都会收起浮窗。
 * 分类页签不提供「全部」，默认选中第一个分类，所以进页签就有歌单可看。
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
        // 预置一个已选分类：分类页签不提供「全部」，进页签就该有歌单列表。
        val memory = object : StringStore {
            private val map = mutableMapOf(
                "playlist_tag_v1" to
                    """{"kw":{"id":"366-10000","name":"运动","group":"场景"}}""",
            )
            override fun getString(key: String): String? = map[key]
            override fun putString(key: String, value: String) { map[key] = value }
        }
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PlaylistsPage(
                        onOpenPlaylist = {},
                        bottomContentPadding = androidx.compose.ui.unit.Dp.Hairline,
                        viewModel = PlaylistsViewModel(
                            fixedPlatform = Platform.KW,
                            // 歌单名不要取分类名：断言「睡眠」时页签与卡片会撞名。
                            playlistsProvider = { _, _, _, _ ->
                                PageResult(listOf(playlist("p1", "示例歌单")), null)
                            },
                            tagsProvider = { _, _ -> tags },
                            sortsProvider = { listOf(PlaylistSort.NEW, PlaylistSort.HOT) },
                            tagStore = PlaylistTagStore(memory),
                        ),
                    )
                }
            }
        }
    }

    /** 页签左对齐、按内容取宽，且分类页签显示当前分类名。 */
    @Test
    fun tabsAreLeftAlignedAndContentSized() {
        setPage()
        composeTestRule.onNodeWithText("最新").assertIsDisplayed()
        composeTestRule.onNodeWithText("最热").assertIsDisplayed()
        composeTestRule.onNodeWithText("运动").assertIsDisplayed()
        composeTestRule.onRoot().captureRoboImage()
    }

    /** 切到分类页签直接看列表；再点一次才展开浮窗。 */
    @Test
    fun tappingTagsTabOpensSheet() {
        setPage()
        // 第一次点：切到分类页签，不弹浮窗挡列表。
        clickTagsTab()
        assertEquals(
            "切页签时不该展开浮窗",
            0,
            composeTestRule.onAllNodesWithText("睡眠").fetchSemanticsNodes().size,
        )

        // 第二次点：展开浮窗。
        clickTagsTab()
        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithText("睡眠").assertIsDisplayed()
        composeTestRule.onNodeWithText("场景").assertIsDisplayed()
        composeTestRule.onNodeWithText("曲风流派").assertIsDisplayed()
        composeTestRule.onNodeWithText("流行").assertIsDisplayed()
    }

    /** 再点一次分类页签收起浮窗。 */
    @Test
    fun tappingTagsTabAgainCollapsesSheet() {
        setPage()
        clickTagsTab()
        clickTagsTab()
        composeTestRule.onNodeWithText("睡眠").assertIsDisplayed()

        clickTagsTab()

        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("睡眠").fetchSemanticsNodes().size,
        )
    }

    /** 选中标签后页签文字变成该分类，浮窗收起。 */
    @Test
    fun selectingTagRenamesTabAndClosesSheet() {
        setPage()
        clickTagsTab()
        clickTagsTab()
        composeTestRule.onNodeWithText("睡眠").performClick()

        composeTestRule.onNodeWithText("睡眠").assertIsDisplayed()
        assertEquals(
            "浮窗里的「流行」应已随浮窗收起",
            0,
            composeTestRule.onAllNodesWithText("流行").fetchSemanticsNodes().size,
        )
        composeTestRule.onRoot().captureRoboImage()
    }

    /** 切到排序页签会把浮窗一并收起。 */
    @Test
    fun switchingToSortTabClosesSheet() {
        setPage()
        clickTagsTab()
        clickTagsTab()
        composeTestRule.onNodeWithText("最新").performClick()

        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("曲风流派").fetchSemanticsNodes().size,
        )
    }

    /**
     * 点分类页签。
     *
     * 浮窗展开后 chip 与页签同名（比如「运动」），页签恒在树里更靠前的位置。
     */
    private fun clickTagsTab() {
        composeTestRule.onAllNodesWithText("运动")[0].performClick()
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
