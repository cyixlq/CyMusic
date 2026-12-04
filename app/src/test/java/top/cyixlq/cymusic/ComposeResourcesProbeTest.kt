package top.cyixlq.cymusic

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.play_all

/**
 * 探针：Robolectric 能否从 APK assets 读到 Compose Resources 的 .cvr。
 *
 * 不经过 AndroidStringTable（那条路读的是 app 的 R，证明不了 .cvr 可用）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComposeResourcesProbeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun composeResourcesStringIsReadableUnderRobolectric() {
        composeTestRule.setContent {
            Text(stringResource(Res.string.play_all))
        }
        composeTestRule.onNodeWithText("播放全部").assertIsDisplayed()
    }
}
