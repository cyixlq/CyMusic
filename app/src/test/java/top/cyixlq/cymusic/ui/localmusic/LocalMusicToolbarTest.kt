package top.cyixlq.cymusic.ui.localmusic

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule

import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.local_scan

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
    fun downloadTabHidesMenuButton() {
        setToolbar(LocalMusicTab.DOWNLOAD)

        // 下载页签没有任何菜单项，按钮本身也不该出现——否则点开是个空菜单。
        assertEquals(
            "下载页签不应有菜单按钮",
            0,
            composeTestRule.onAllNodesWithContentDescription("更多操作").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun scanStringMatchesResource() {
        // 文案来自 Compose Resources（`:app` 的 strings.xml 已不再有界面文案）。
        // 这条断言守住「资源里确实是这四个字」——改了文案就得同步改测试里的期望值。
        val text = runBlocking { getString(Res.string.local_scan) }
        assertEquals("扫描歌曲", text)
    }
}
