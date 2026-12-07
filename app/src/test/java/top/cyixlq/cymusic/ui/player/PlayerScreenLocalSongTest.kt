package top.cyixlq.cymusic.ui.player

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.model.bean.PlayListItemInfo
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.playback.PlaybackQueueState
import top.cyixlq.cymusic.playback.PlaybackState
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.batch_add_to_playlist
import top.cyixlq.cymusic.resources.comments
import top.cyixlq.cymusic.resources.download
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.PlaybackUi

/**
 * 播放页的下载入口（§5.8）。
 *
 * 本地歌（扫描出来的 `Platform.LOCAL`，或已下载带 `localUri` 的）音频就在设备上，
 * 再给一个「下载」按钮既没意义也会误导用户。竖排顶栏与横排悬浮顶栏两处都要挡住。
 *
 * 反向用例同样重要：**在线歌必须仍然有下载按钮**，否则「隐藏」很容易做成「全隐藏」。
 *
 * 布局由宽度断点（600dp）决定，与平台是否横屏无关，所以这里用 Robolectric 的
 * `qualifiers` 直接把视口设成竖排 / 横排两种尺寸。
 */
@RunWith(AndroidJUnit4::class)
class PlayerScreenLocalSongTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /** 下载按钮的无障碍文案；从资源里读，测试里不硬编码中文。 */
    private val downloadText: String
        get() = runBlocking { getString(Res.string.download) }

    private fun localSong() = Song(
        platform = Platform.LOCAL,
        id = "local-1",
        name = "本地歌",
        artist = "本地歌手",
        album = null,
        duration = 180_000L,
        cover = null,
        availableQualities = emptyList(),
        localUri = "file:///sdcard/Music/local-1.mp3",
    )

    private fun onlineSong() = Song(
        platform = Platform.KW,
        id = "kw-1",
        name = "在线歌",
        artist = "在线歌手",
        album = null,
        duration = 180_000L,
        cover = null,
        availableQualities = emptyList(),
    )

    /** 只提供状态、动作全空：播放页不真的去播，也不依赖播放服务。 */
    private class FakePlaybackUi(song: Song) : PlaybackUi {
        override val state: StateFlow<PlaybackState> = MutableStateFlow(
            PlaybackState(
                currentPlayInfo = PlayListItemInfo(
                    key = "${song.platform.id}_${song.id}",
                    song = song,
                ),
                duration = song.duration,
            )
        )
        override val queueState: StateFlow<PlaybackQueueState> = MutableStateFlow(PlaybackQueueState())

        override fun playSong(song: Song) = Unit
        override fun playSongs(songs: List<Song>) = Unit
        override fun addSongs(songs: List<Song>) = Unit
        override fun playNext(song: Song) = Unit
        override fun replaceSong(index: Int) = Unit
        override fun removeSong(index: Int) = Unit
        override fun clearPlaylist() = Unit
        override fun togglePlayState() = Unit
        override fun seekTo(position: Long) = Unit
        override fun skipToPrevious() = Unit
        override fun skipToNext() = Unit
        override fun togglePlaybackMode() = Unit
        override fun switchSource(origin: Song, target: Song): Boolean = false
    }

    private fun setPlayerScreen(song: Song) {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalPlaybackUi provides FakePlaybackUi(song)) {
                MaterialTheme {
                    PlayerScreen()
                }
            }
        }
    }

    private fun downloadNodeCount() =
        composeTestRule.onAllNodesWithContentDescription(downloadText).fetchSemanticsNodes().size

    // ===== 竖排（紧凑，宽度 < 600dp）：TopAppBar actions =====

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp")
    fun compact_localSong_hidesDownload() {
        setPlayerScreen(localSong())

        assertEquals("本地歌不该有下载入口", 0, downloadNodeCount())
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp")
    fun compact_onlineSong_showsDownload() {
        setPlayerScreen(onlineSong())

        assertEquals("在线歌必须有下载入口", 1, downloadNodeCount())
    }

    // ===== 横排（展开，宽度 >= 600dp）：TransparentTopBar =====

    @Test
    @Config(sdk = [34], qualifiers = "w900dp-h600dp")
    fun expanded_localSong_hidesDownload() {
        setPlayerScreen(localSong())

        assertEquals("本地歌不该有下载入口", 0, downloadNodeCount())
    }

    @Test
    @Config(sdk = [34], qualifiers = "w900dp-h600dp")
    fun expanded_onlineSong_showsDownload() {
        setPlayerScreen(onlineSong())

        assertEquals("在线歌必须有下载入口", 1, downloadNodeCount())
    }

    /** §5.9：「加入歌单」「评论」从悬浮顶栏挪到进度条上方后仍然在，且各只有一个。 */
    @Test
    @Config(sdk = [34], qualifiers = "w900dp-h600dp")
    fun expanded_showsAddToPlaylistAndCommentOnce() {
        setPlayerScreen(onlineSong())

        assertEquals(
            "加入歌单按钮应当只出现在进度条上方",
            1,
            composeTestRule.onAllNodesWithContentDescription(
                runBlocking { getString(Res.string.batch_add_to_playlist) }
            ).fetchSemanticsNodes().size,
        )
        assertEquals(
            "评论按钮应当只出现在进度条上方",
            1,
            composeTestRule.onAllNodesWithContentDescription(
                runBlocking { getString(Res.string.comments) }
            ).fetchSemanticsNodes().size,
        )
    }
}
