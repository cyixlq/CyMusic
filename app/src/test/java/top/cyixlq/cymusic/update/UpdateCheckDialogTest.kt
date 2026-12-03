package top.cyixlq.cymusic.update

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * 检查更新弹框（[UpdateCheckDialog]）。
 *
 * 覆盖三种形态：
 * - 有更新且 must=false：显示「取消」+「加群更新」，点取消消失。
 * - 有更新且 must=true：不显示「取消」，点空白（backdrop）不消失。
 * - 请求失败：显示「否」+「是」，点「是」用固定 QQ 群链接跳转。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class UpdateCheckDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun show(
        result: UpdateCheckResult,
        onDismiss: () -> Unit,
        onUpdate: (String) -> Unit,
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    UpdateCheckDialog(result, onDismiss, onUpdate)
                }
            }
        }
    }

    private val available = UpdateCheckResult.UpdateAvailable(
        version = "2.0.0.1",
        desc = "1. 测试",
        url = "mqqopensdkapi://bizAgent/qm/qr?url=x",
        must = false,
    )

    /** 有更新（must=false）：标题带版本号，显示取消与加群更新。 */
    @Test
    fun updateAvailableShowsVersionAndButtons() {
        show(available, onDismiss = {}, onUpdate = {})

        composeTestRule.onNodeWithText("发现新版本 2.0.0.1").assertIsDisplayed()
        composeTestRule.onNodeWithText("1. 测试").assertIsDisplayed()
        composeTestRule.onNodeWithText("取消").assertIsDisplayed()
        composeTestRule.onNodeWithText("加群更新").assertIsDisplayed()
    }

    /** 点「加群更新」用 json 的 url 跳转。 */
    @Test
    fun joinGroupUsesJsonUrl() {
        var clickedUrl: String? = null
        show(available, onDismiss = {}, onUpdate = { clickedUrl = it })

        composeTestRule.onNodeWithText("加群更新").performClick()

        assertEquals("mqqopensdkapi://bizAgent/qm/qr?url=x", clickedUrl)
    }

    /** must=false 时点「取消」消失。 */
    @Test
    fun cancelDismissesWhenNotMust() {
        var dismissed = false
        show(available, onDismiss = { dismissed = true }, onUpdate = {})

        composeTestRule.onNodeWithText("取消").performClick()

        assertTrue("取消应触发 onDismiss", dismissed)
    }

    /** must=true 时不显示「取消」按钮。 */
    @Test
    fun mustHidesCancelButton() {
        val must = available.copy(must = true)
        show(must, onDismiss = {}, onUpdate = {})

        assertEquals(
            "must=true 不应显示取消按钮",
            0,
            composeTestRule.onAllNodesWithText("取消").fetchSemanticsNodes().size,
        )
        composeTestRule.onNodeWithText("加群更新").assertIsDisplayed()
    }

    /** 请求失败：标题与文案正确，显示「否」+「是」。 */
    @Test
    fun checkFailedShowsTitleAndButtons() {
        show(UpdateCheckResult.CheckFailed, onDismiss = {}, onUpdate = {})

        composeTestRule.onNodeWithText("自动检测更新失败").assertIsDisplayed()
        composeTestRule.onNodeWithText("是否加群查看是否有新版本？").assertIsDisplayed()
        composeTestRule.onNodeWithText("否").assertIsDisplayed()
        composeTestRule.onNodeWithText("是").assertIsDisplayed()
    }

    /** 失败时点「是」用固定 QQ 群链接跳转。 */
    @Test
    fun checkFailedYesUsesFallbackGroupUrl() {
        var clickedUrl: String? = null
        show(UpdateCheckResult.CheckFailed, onDismiss = {}, onUpdate = { clickedUrl = it })

        composeTestRule.onNodeWithText("是").performClick()

        assertEquals(top.cyixlq.cymusic.update.FALLBACK_GROUP_URL, clickedUrl)
    }

    /** 失败时点「否」消失。 */
    @Test
    fun checkFailedNoDismisses() {
        var dismissed = false
        show(UpdateCheckResult.CheckFailed, onDismiss = { dismissed = true }, onUpdate = {})

        composeTestRule.onNodeWithText("否").performClick()

        assertTrue("否应触发 onDismiss", dismissed)
    }
}
