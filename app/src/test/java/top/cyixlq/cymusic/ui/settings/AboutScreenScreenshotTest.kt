package top.cyixlq.cymusic.ui.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 关于与使用声明页（Q17）的截图基线。
 *
 * 断言的是四个声明分区都存在：数据来源、音频来源、版权声明、开源许可。
 * 文案本身由法务最终确认，这里只保证结构与关键信息不丢失。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class AboutScreenScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun aboutShowsAllRequiredSections() {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AboutScreen(onBack = {}, modifier = Modifier.fillMaxSize())
                }
            }
        }

        composeTestRule.onRoot().captureRoboImage()

        composeTestRule.onNodeWithText("关于与使用声明").assertIsDisplayed()
        composeTestRule.onNodeWithText("数据来源").assertIsDisplayed()
        composeTestRule.onNodeWithText("音频来源").assertIsDisplayed()
        // LazyColumn 只组合可见项，后两个分区需要滚动才能断言到。
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("开源许可"))
        composeTestRule.onNodeWithText("版权声明").assertExists()
        composeTestRule.onNodeWithText("开源许可").assertExists()
    }
}
