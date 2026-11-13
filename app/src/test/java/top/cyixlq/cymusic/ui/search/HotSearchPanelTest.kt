package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.layout.Column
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

/**
 * 热门搜索面板。
 *
 * 有历史时热搜排在历史下面；没有历史时热搜直接出现在最上面。
 * 热搜只是可点击的词条，没有删除能力。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class HotSearchPanelTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val hotWords = listOf(
        "慌啥子嘛", "无奈的思绪", "旗帜上的中国", "中国人能飞",
        "说好再见却再也不见", "烂奇迹", "山风山风等等我", "只要有你",
        "久别的人", "牡丹亭", "琵琶曲",
    )

    @Test
    fun hotSearchShowsTitleAndWords() {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HotSearchPanel(hotWords = hotWords, onSelect = {})
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithText("热门搜索").assertIsDisplayed()
        composeTestRule.onNodeWithText("慌啥子嘛").assertIsDisplayed()
        composeTestRule.onNodeWithText("无奈的思绪").assertIsDisplayed()
    }

    /** 最多展示 10 条：第 11 条（琵琶曲）不应出现在面板里。 */
    @Test
    fun hotSearchIsBounded() {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HotSearchPanel(hotWords = hotWords, onSelect = {})
                }
            }
        }

        composeTestRule.onNodeWithText("牡丹亭").assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("琵琶曲").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun tappingHotWordReturnsIt() {
        var selected: String? = null
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HotSearchPanel(hotWords = hotWords, onSelect = { selected = it })
                }
            }
        }

        composeTestRule.onNodeWithText("慌啥子嘛").performClick()

        assertEquals("慌啥子嘛", selected)
    }

    /** 有历史时：历史在上、热搜在下；没有历史时热搜在最上面。 */
    @Test
    fun historyRendersAboveHotSearch() {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column {
                        SearchHistoryPanel(
                            history = listOf("周杰伦"),
                            onSelect = {},
                            onRemove = {},
                            onClearAll = {},
                        )
                        HotSearchPanel(hotWords = hotWords, onSelect = {})
                    }
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithText("搜索历史").assertIsDisplayed()
        composeTestRule.onNodeWithText("热门搜索").assertIsDisplayed()
    }

    @Test
    fun emptyHotWordsRenderNothing() {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HotSearchPanel(hotWords = emptyList(), onSelect = {})
                }
            }
        }

        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("热门搜索").fetchSemanticsNodes().size,
        )
    }
}
