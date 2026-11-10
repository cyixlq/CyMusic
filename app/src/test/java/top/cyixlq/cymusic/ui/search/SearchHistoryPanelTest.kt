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

/**
 * 搜索历史面板的两种形态。
 *
 * 浏览态只显示前 4 条并提供展开按钮；点垃圾桶进入编辑态后必须展示全部词条，
 * 右侧按钮换成「全部删除 / 完成」。截图基线同时覆盖两种形态。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SearchHistoryPanelTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val words = listOf("情人不甘恋人不愿", "琵琶曲", "太阳之子", "周杰伦", "电话里的秘密", "甜甜的")

    private fun setPanel(onClearAll: () -> Unit = {}) {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SearchHistoryPanel(
                        history = words,
                        onSelect = {},
                        onRemove = {},
                        onClearAll = onClearAll,
                    )
                }
            }
        }
    }

    @Test
    fun browsingShowsCollapsedHistoryWithExpandButton() {
        setPanel()
        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithText("搜索历史").assertIsDisplayed()
        composeTestRule.onNodeWithText("周杰伦").assertIsDisplayed()
        // 折叠态只显示 4 条，第 5 条不应出现。
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("电话里的秘密").fetchSemanticsNodes().size
        )
        composeTestRule.onNodeWithContentDescription("展开更多搜索历史").assertIsDisplayed()
    }

    @Test
    fun expandButtonRevealsRemainingWords() {
        setPanel()
        composeTestRule.onNodeWithContentDescription("展开更多搜索历史").performClick()

        composeTestRule.onNodeWithText("电话里的秘密").assertIsDisplayed()
        composeTestRule.onNodeWithText("甜甜的").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("收起搜索历史").assertIsDisplayed()
    }

    @Test
    fun trashIconEntersEditModeAndShowsAllWords() {
        setPanel()
        composeTestRule.onNodeWithContentDescription("删除搜索历史").performClick()

        // 编辑态强制展开：全部 6 条都要出现，供用户逐条删除。
        words.forEach { composeTestRule.onNodeWithText(it).assertIsDisplayed() }
        composeTestRule.onNodeWithText("全部删除").assertIsDisplayed()
        composeTestRule.onNodeWithText("完成").assertIsDisplayed()
    }

    @Test
    fun editModeShowsPerWordRemoveIcon() {
        setPanel()
        composeTestRule.onNodeWithContentDescription("删除搜索历史").performClick()
        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithContentDescription("删除「周杰伦」").assertIsDisplayed()
    }

    @Test
    fun clearAllClearsEveryWord() {
        var cleared = false
        setPanel(onClearAll = { cleared = true })
        composeTestRule.onNodeWithContentDescription("删除搜索历史").performClick()
        composeTestRule.onNodeWithText("全部删除").performClick()

        assertEquals(true, cleared)
        // 清空后自动退出编辑态。
        composeTestRule.onNodeWithContentDescription("删除搜索历史").assertIsDisplayed()
    }

    @Test
    fun doneButtonLeavesEditMode() {
        setPanel()
        composeTestRule.onNodeWithContentDescription("删除搜索历史").performClick()
        composeTestRule.onNodeWithText("完成").performClick()

        composeTestRule.onNodeWithContentDescription("删除搜索历史").assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("全部删除").fetchSemanticsNodes().size
        )
    }
}
