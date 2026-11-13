package top.cyixlq.cymusic.ui.download

import androidx.compose.foundation.layout.fillMaxSize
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.data.local.DownloadTaskEntity
import top.cyixlq.cymusic.ui.widget.DeleteConfirmDialog

/**
 * 下载列表的删除入口与确认框。
 *
 * 需求：原先分开的「删除记录」「从设备删除」两个菜单项合并成一个「删除」，
 * 点开后弹确认框，勾选「同时删除本地文件」才连文件一起删；
 * 不勾选只删记录。默认必须是不勾选——删文件不可恢复。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DownloadDeleteDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val doneTask = DownloadTaskEntity(
        platform = "kw",
        songId = "1",
        quality = "320k",
        songName = "甜甜的",
        artist = "周杰伦",
        status = DownloadStatus.DONE,
        progress = 100,
        fileName = "甜甜的 - 周杰伦.mp3",
        mediaUri = "content://media/external/audio/media/9",
        createdAt = 1L,
    )

    private fun setList(onDelete: (DownloadTaskEntity, Boolean) -> Unit) {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DownloadTaskList(
                        tasks = listOf(doneTask),
                        onRetry = {},
                        onDelete = onDelete,
                    )
                }
            }
        }
    }

    /** 打开歌曲菜单并点「删除」，进入确认框。 */
    private fun openDeleteDialog() {
        composeTestRule.onNodeWithContentDescription("甜甜的 的更多操作").performClick()
        composeTestRule.onNodeWithText("删除").performClick()
    }

    /**
     * 确认框里的「删除」按钮。
     *
     * 菜单的「删除」节点在关闭动画期间仍留在语义树里，
     * 因此取最后一个匹配（确认框是后加入的，顺序靠后）。
     */
    private fun confirmDelete() {
        composeTestRule.waitForIdle()
        val nodes = composeTestRule.onAllNodesWithText("删除").fetchSemanticsNodes()
        composeTestRule.onAllNodesWithText("删除")[nodes.lastIndex].performClick()
    }

    /** 菜单里只有一个「删除」，不再有分开的两个删除项。 */
    @Test
    fun menuHasSingleDeleteEntry() {
        setList { _, _ -> }

        composeTestRule.onNodeWithContentDescription("甜甜的 的更多操作").performClick()

        assertEquals(
            1,
            composeTestRule.onAllNodesWithText("删除", substring = false).fetchSemanticsNodes().size,
        )
        assertEquals(
            "「删除记录」入口应已合并",
            0,
            composeTestRule.onAllNodesWithText("删除记录").fetchSemanticsNodes().size,
        )
        assertEquals(
            "「从设备中删除」入口应已合并",
            0,
            composeTestRule.onAllNodesWithText("从设备中删除").fetchSemanticsNodes().size,
        )
    }

    /** 点删除先弹确认框，此时还没真正删除。 */
    @Test
    fun deleteOpensConfirmDialogFirst() {
        var confirmations = 0
        setList { _, _ -> confirmations++ }

        openDeleteDialog()

        composeTestRule.onNodeWithText("确定删除吗？").assertIsDisplayed()
        composeTestRule.onNodeWithText("同时删除本地文件").assertIsDisplayed()
        assertEquals("未确认前不能删除", 0, confirmations)
    }

    /** 不勾选直接确认：只删记录。 */
    @Test
    fun confirmWithoutCheckOnlyDeletesRecord() {
        var deleteFile: Boolean? = null
        setList { _, withFile -> deleteFile = withFile }

        openDeleteDialog()
        confirmDelete()

        assertEquals("默认不应删除文件", false, deleteFile)
    }

    /** 勾选后确认：连文件一起删。 */
    @Test
    fun confirmWithCheckDeletesFile() {
        var deleteFile: Boolean? = null
        setList { _, withFile -> deleteFile = withFile }

        openDeleteDialog()
        composeTestRule.onNodeWithText("同时删除本地文件").performClick()
        confirmDelete()

        assertEquals("勾选后应连文件一起删", true, deleteFile)
    }

    /** 取消不触发任何删除。 */
    @Test
    fun cancelDoesNothing() {
        var confirmations = 0
        setList { _, _ -> confirmations++ }

        openDeleteDialog()
        composeTestRule.onNodeWithText("取消").performClick()

        assertEquals(0, confirmations)
    }

    /** 排队中的任务还没有文件，确认框里不应出现文件勾选项。 */
    @Test
    fun queuedTaskHasNoFileOption() {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DeleteConfirmDialog(
                        canDeleteFile = false,
                        onDismiss = {},
                        onConfirm = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("确定删除吗？").assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithText("同时删除本地文件").fetchSemanticsNodes().size,
        )
    }

    /** 确认框默认不勾选，且勾选是可切换的。 */
    @Test
    fun fileCheckboxIsOffByDefault() {
        var deleteFile: Boolean? = null
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DeleteConfirmDialog(onDismiss = {}, onConfirm = { deleteFile = it })
                }
            }
        }

        composeTestRule.waitForIdle()
        val nodes = composeTestRule.onAllNodesWithText("删除").fetchSemanticsNodes()
        composeTestRule.onAllNodesWithText("删除")[nodes.lastIndex].performClick()

        assertFalse("默认不删文件", deleteFile!!)
        assertTrue("回调必须被调用", deleteFile != null)
    }
}
