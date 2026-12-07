package top.cyixlq.cymusic.ui.player

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.ui.AlbumArt
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PlayerScreenScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun fullControls_playing_compact_400x400() {
        composeTestRule.setContent {
            Surface {
                FloatingControlCard(
                    playMode = 0,
                    isPlaying = true,
                    position = 120000L,
                    duration = 240000L,
                    onSeek = {},
                    onSeekFinished = {},
                    onTogglePlay = {},
                    onPrev = {},
                    onNext = {},
                    onShowPlaylist = {},
                    onTogglePlayMode = {}
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage()
    }

    @Test
    fun fullControls_playing_expanded_900x500() {
        composeTestRule.setContent {
            Surface {
                FloatingControlCard(
                    playMode = 1,
                    isPlaying = false,
                    position = 0L,
                    duration = 240000L,
                    onSeek = {},
                    onSeekFinished = {},
                    onTogglePlay = {},
                    onPrev = {},
                    onNext = {},
                    onShowPlaylist = {},
                    onTogglePlayMode = {}
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage()
    }

    @Test
    fun expandedPlaybackControls_playing_900x500() {
        composeTestRule.setContent {
            Surface {
                ExpandedPlaybackControls(
                    isPlaying = true,
                    position = 33000L,
                    duration = 282000L,
                    playMode = 0,
                    onSeek = {},
                    onSeekFinished = {},
                    onTogglePlay = {},
                    onPrev = {},
                    onNext = {},
                    onShowPlaylist = {},
                    onTogglePlayMode = {},
                    onAddToPlaylist = {},
                    onComment = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                )
            }
        }
        composeTestRule.onRoot().captureRoboImage()
    }

    @Test
    fun albumArt_default_placeholder_400x400() {
        composeTestRule.setContent {
            Surface {
                androidx.compose.foundation.layout.Column(
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    AlbumArt(pic = null, size = 200.dp)
                }
            }
        }
        composeTestRule.onRoot().captureRoboImage()
    }
}
