package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runSkikoComposeUiTest
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.provideRoborazziContext
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlayListItemInfo
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.playback.PlaybackQueueState
import top.cyixlq.cymusic.playback.PlaybackState
import top.cyixlq.cymusic.ui.PlaybackUi
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import java.io.File

/**
 * 全局播放卡片的两种形态基线（真实 Skiko 渲染）。
 *
 * 守两件事，都是 review focus 点名的风险：
 * 1. **玻璃有折射源**。内容层用 `layerBackdrop` 包住「白底 + 一条彩色横带」，
 *    卡片叠在横带上。若 backdrop 没包住内容（第二轮重构最容易犯的错），
 *    卡片会退化成纯磨砂，横带的青色不再透出来——这张图会直接变灰。
 * 2. **宽窄两态的元素集合**。窄屏只有 封面/标题/播放/队列；宽屏额外有
 *    添加到歌单、评论、播放模式、上一首、下一首，且「添加/评论」必须紧贴曲目信息
 *    （曾经因为标题列吃了全部弹性空间，这两个按钮被挤到卡片中央）。
 *
 * 基线在 `shared/src/desktopTest/screenshots/`（与 `DesktopFormFactorScreenshotTest` 同目录）。
 */
@OptIn(ExperimentalTestApi::class)
class PlayerCardScreenshotTest {

    private val song = Song(
        platform = Platform.KW,
        id = "1",
        name = "示例歌曲名称",
        artist = "示例歌手",
        album = null,
        duration = 240_000L,
        cover = null,
        availableQualities = listOf(Quality.K320),
    )

    private fun fakePlayback(): PlaybackUi = object : PlaybackUi {
        override val state = MutableStateFlow(
            PlaybackState(
                currentPlayInfo = PlayListItemInfo("k", song),
                isPlaying = true,
                position = 96_000L,
                duration = 240_000L,
            ),
        )
        override val queueState = MutableStateFlow(PlaybackQueueState())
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

    @Composable
    private fun Content(compact: Boolean) {
        val background = MaterialTheme.colorScheme.background
        val backdrop = rememberLayerBackdrop {
            drawRect(background)
            drawContent()
        }
        Surface(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 内容层：白底 + 一条彩色横带（模拟列表里的封面行），供卡片折射。
                Box(modifier = Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                    Box(modifier = Modifier.fillMaxSize().background(Color.White))
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(64.dp)
                            .background(Color(0xFF79C7E8)),
                    )
                }
                PlayerCard(
                    backdrop = backdrop,
                    compact = compact,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                )
            }
        }
    }

    private fun capture(name: String, compact: Boolean, w: Float, h: Float) {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            runSkikoComposeUiTest(size = Size(w, h)) {
                setContent {
                    CompositionLocalProvider(LocalPlaybackUi provides fakePlayback()) {
                        MaterialTheme { Content(compact) }
                    }
                }
                val dir = File("src/desktopTest/screenshots")
                dir.mkdirs()
                onRoot().captureRoboImage(
                    file = File(dir, "$name.png"),
                    roborazziOptions = provideRoborazziContext().options.copy(
                        taskType = RoborazziTaskType.Record,
                    ),
                )
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    /** 宽窗口：完整控件组。1100dp 宽，卡片本身约 92dp 高。 */
    @Test
    fun expandedShowsFullControlsOverRefractedContent() =
        capture("player_card_expanded", compact = false, w = 1100f, h = 300f)

    /** 窄窗口：只有手机端那一行元素。 */
    @Test
    fun compactShowsPhoneLayout() =
        capture("player_card_compact", compact = true, w = 400f, h = 200f)
}
