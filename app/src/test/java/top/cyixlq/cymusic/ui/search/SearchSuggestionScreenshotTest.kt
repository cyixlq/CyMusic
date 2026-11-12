package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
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
import top.cyixlq.cymusic.model.bean.SearchSuggestion

/**
 * 搜索联想面板：输入后搜索框下方弹出的候选列表。
 *
 * 首位是「先搜原词」入口，其后是平台返回的候选；点击任一行都要回传对应的搜索词。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SearchSuggestionScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val suggestions = listOf(
        SearchSuggestion("七里香 周杰伦", "周杰伦"),
        SearchSuggestion("七里香 (Live)", "周杰伦"),
        SearchSuggestion("七里香 (钢琴版)", null),
        SearchSuggestion("七里坝组合", "歌手"),
    )

    private fun setPanel(
        onSearchRaw: () -> Unit = {},
        onSelect: (SearchSuggestion) -> Unit = {},
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SearchSuggestionSheet(
                        query = "七里",
                        suggestions = suggestions,
                        onSearchRaw = onSearchRaw,
                        onSelect = onSelect,
                    )
                }
            }
        }
    }

    @Test
    fun typingShowsSuggestionList() {
        setPanel()
        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithText("七里").assertIsDisplayed()
        composeTestRule.onNodeWithText("七里香 周杰伦").assertIsDisplayed()
        composeTestRule.onNodeWithText("七里香 (Live)").assertIsDisplayed()
        composeTestRule.onNodeWithText("七里坝组合").assertIsDisplayed()
    }

    @Test
    fun tappingSuggestionReturnsItsKeyword() {
        var selected: String? = null
        setPanel(onSelect = { selected = it.keyword })

        composeTestRule.onNodeWithText("七里香 周杰伦").performClick()

        assertEquals("七里香 周杰伦", selected)
    }

    @Test
    fun tappingRawQuerySearchesTypedText() {
        var rawSearched = false
        setPanel(onSearchRaw = { rawSearched = true })

        composeTestRule.onNodeWithText("七里").performClick()

        assertEquals(true, rawSearched)
    }
}
