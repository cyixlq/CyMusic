package top.cyixlq.cymusic.ui.batch

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.ChannelConfig
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.AppCapabilities
import top.cyixlq.cymusic.ui.LocalCapabilities

/**
 * 批量操作底部条的按钮显隐。
 *
 * 回归点：曾经用「当前勾选项」推导显隐（`batch.songs.none { it.isLocalFile }`），
 * 未勾选时集合为空 → `none` 为 true → 全部显示；勾选后又全部隐藏，
 * 表现为底部条按钮忽隐忽现。正确语义是**由进入页面的入口决定**，与勾选无关。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BatchBottomBarVisibilityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun localSong(id: String) = Song(
        platform = Platform.LOCAL,
        id = id,
        name = "本地歌$id",
        artist = "歌手",
        album = null,
        duration = 1000L,
        cover = null,
        availableQualities = emptyList(),
        localUri = "content://media/external/audio/media/$id",
    )

    private fun onlineSong(id: String) = Song(
        platform = Platform.KW,
        id = id,
        name = "在线歌$id",
        artist = "歌手",
        album = null,
        duration = 1000L,
        cover = null,
        availableQualities = emptyList(),
    )

    private fun openBatch(localLibrary: Boolean) {
        // 先设置快照再渲染页面，避免依赖导航。
        openBatchSongs(listOf(localSong("1"), localSong("2")), asChild = true, localLibrary = localLibrary)
        composeTestRule.setContent {
            MaterialTheme {
                // 必须显式 provide 渠道能力：BatchSongsScreen 读 LocalCapabilities，
                // 缺省值 downloadsEnabled=true 是 Pro 的行为，Std 变体下会误判。
                CompositionLocalProvider(
                    LocalCapabilities provides AppCapabilities(
                        downloadsEnabled = ChannelConfig.downloadsEnabled,
                    ),
                ) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        BatchSongsScreen(removeFromPlaylistId = null, onBack = {})
                    }
                }
            }
        }
    }

    /** 从本地歌单（自建 / 导入副本）进入多选页。 */
    private fun openFromLocalPlaylist() {
        openBatchSongs(listOf(onlineSong("1"), onlineSong("2")), asChild = true, removeFromPlaylistId = 7L)
        composeTestRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalCapabilities provides AppCapabilities(
                        downloadsEnabled = ChannelConfig.downloadsEnabled,
                    ),
                ) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        BatchSongsScreen(removeFromPlaylistId = 7L, onBack = {})
                    }
                }
            }
        }
    }

    private fun count(text: String) =
        composeTestRule.onAllNodesWithText(text).fetchSemanticsNodes().size

    /** 本地/下载入口：无论是否勾选，都只有「添加到歌单」和「加入播放队列」。 */
    @Test
    fun localLibraryShowsOnlyPlaylistAndQueueWithoutSelection() {
        openBatch(localLibrary = true)

        assertEquals("未勾选也应有添加到歌单", 1, count("添加到歌单"))
        assertEquals("未勾选也应有加入播放队列", 1, count("加入播放队列"))
        assertEquals("分享本地文件所在位置，不应出现下载", 0, count("下载"))
    }

    /** 勾选之后按钮不能消失——这是本次的 bug 现象。 */
    @Test
    fun localLibraryKeepsButtonsAfterSelection() {
        openBatch(localLibrary = true)

        composeTestRule.onNodeWithText("本地歌1").performClick()

        assertEquals("勾选后添加到歌单必须还在", 1, count("添加到歌单"))
        assertEquals("勾选后加入播放队列必须还在", 1, count("加入播放队列"))
        assertEquals(0, count("下载"))
    }

    /**
     * 在线歌单入口的下载按钮跟随渠道：Pro 提供下载，Std 整体关闭下载。
     *
     * 本地/下载入口本来就从不显示下载（见上面的用例），这里的差异只体现在在线歌单上。
     */
    @Test
    fun onlinePlaylistDownloadFollowsChannel() {
        openBatch(localLibrary = false)

        assertEquals(1, count("添加到歌单"))
        assertEquals(
            "Pro 应保留下载入口，Std 应隐藏",
            if (ChannelConfig.downloadsEnabled) 1 else 0,
            count("下载"),
        )
        assertEquals(1, count("加入播放队列"))
    }

    /**
     * 批量换源只对本地歌单开放：在线歌单/榜单/搜索结果是服务端只读数据，
     * 换了源无处落地，下次点进去还是原来那首。
     */
    @Test
    fun onlinePlaylistDoesNotOfferBatchSwitch() {
        openBatch(localLibrary = false)

        assertEquals("在线歌单不该出现批量换源", 0, count("批量换源"))
    }

    /** 本地歌单（自建或导入的副本）才有可改写的记录，要提供批量换源。 */
    @Test
    fun localPlaylistOffersBatchSwitch() {
        openFromLocalPlaylist()

        assertEquals(1, count("批量换源"))
    }

    /** 全选后再取消，按钮组合保持不变。 */
    @Test
    fun togglingSelectionDoesNotChangeButtons() {
        openBatch(localLibrary = true)

        composeTestRule.onNodeWithText("全选").performClick()
        val afterSelectAll = count("添加到歌单")
        composeTestRule.onNodeWithText("取消全选").performClick()

        assertEquals(1, afterSelectAll)
        assertEquals(1, count("添加到歌单"))
        assertEquals(1, count("加入播放队列"))
    }
}
