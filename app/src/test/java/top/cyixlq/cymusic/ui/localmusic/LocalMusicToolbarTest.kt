package top.cyixlq.cymusic.ui.localmusic

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.R

/**
 * 本地/下载页的工具栏。
 *
 * 两个页签始终可见；「扫描歌曲」只属于本地页签，切到下载后必须从菜单里消失，
 * 否则用户会以为能扫描下载目录。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LocalMusicToolbarTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setToolbar(selected: LocalMusicTab, onScan: () -> Unit = {}) {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier) {
                    LocalMusicToolbar(
                        tabs = LocalMusicTab.entries,
                        selected = selected,
                        onSelect = {},
                        onBack = {},
                        showScan = selected == LocalMusicTab.LOCAL,
                        onScan = onScan,
                        batchEnabled = true,
                        onBatch = {},
                    )
                }
            }
        }
    }

    @Test
    fun bothTabsAreShownWithoutTitle() {
        setToolbar(LocalMusicTab.LOCAL)

        composeTestRule.onNodeWithText("本地").assertIsDisplayed()
        composeTestRule.onNodeWithText("下载").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("返回").assertIsDisplayed()
    }

    @Test
    fun localTabMenuShowsScan() {
        var scanCalls = 0
        setToolbar(LocalMusicTab.LOCAL) { scanCalls++ }

        composeTestRule.onNodeWithContentDescription("更多操作").performClick()
        composeTestRule.onNodeWithText("扫描歌曲").performClick()

        assertEquals(1, scanCalls)
    }

    @Test
    fun downloadTabMenuHidesScan() {
        setToolbar(LocalMusicTab.DOWNLOAD)

        composeTestRule.onNodeWithContentDescription("更多操作").performClick()

        assertEquals(
            "下载页签应保留批量操作",
            1,
            composeTestRule.onAllNodesWithText("批量操作").fetchSemanticsNodes().size,
        )
        assertEquals(
            "下载页签不应出现扫描入口",
            0,
            composeTestRule.onAllNodesWithText("扫描歌曲").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun scanStringMatchesResource() {
        // 文案来自资源文件，避免测试与实现各写一份中文。
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("扫描歌曲", context.getString(R.string.local_scan))
    }
}
