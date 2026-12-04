package top.cyixlq.cymusic.ui.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.cyixlq.cymusic.WithTestUiStrings
import top.cyixlq.cymusic.data.repository.PlaylistTagStore
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.test.FormFactors
import top.cyixlq.cymusic.ui.playlists.PlaylistsPage
import top.cyixlq.cymusic.ui.playlists.PlaylistsViewModel

/**
 * 首页在四种形态下的布局基线。
 *
 * **四形态**（Robolectric qualifiers，见 `FormFactors`）：
 * Phone 360 / Foldable 673 / Tablet 1280 / Desktop 1440。
 *
 * 这张矩阵图是为了守住阶段 6.5 的自适应行为：
 * - Phone 360：底部导航栏 + 3 列歌单
 * - Foldable 673：**仍是单窗格**（Medium 不分栏），但导航切成侧栏
 * - Tablet 1280 / Desktop 1440：双窗格，右侧是「从左侧选择一个歌单」占位
 *
 * **注意**：这里只渲染 `PlaylistsPage`（不渲染 `HomeScreen`）——
 * `NavigationSuiteScaffold` 的形态选择与 `ListDetailSceneStrategy` 的窗格切分
 * 都由导航层完成，属于 `AppNav` 的职责，不在单页截图里体现。
 * 导航区与窗格的自适应由 `AppNavFormFactorScreenshotTest` 覆盖。
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class HomeScreenFormFactorScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setPage() {
        val memory = object : StringStore {
            private val map = mutableMapOf(
                "playlist_tag_v1" to
                    """{"kw":{"id":"366-10000","name":"运动","group":"场景"}}""",
            )
            override fun getString(key: String): String? = map[key]
            override fun putString(key: String, value: String) { map[key] = value }
        }
        composeTestRule.setContent {
            MaterialTheme {
                WithTestUiStrings {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        PlaylistsPage(
                            onOpenPlaylist = {},
                            viewModel = PlaylistsViewModel(
                                fixedPlatform = Platform.KW,
                                playlistsProvider = { _, _, _, _ ->
                                    PageResult(mockPlaylists(), null)
                                },
                                tagsProvider = { _, _ ->
                                    listOf(PlaylistTag("366-10000", "运动", "场景"))
                                },
                                sortsProvider = { listOf(PlaylistSort.NEW, PlaylistSort.HOT) },
                                tagStore = PlaylistTagStore(memory),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun mockPlaylists(): List<PlaylistSummary> = (1..8).map { i ->
        PlaylistSummary(
            platform = Platform.KW,
            id = "p$i",
            name = "示例歌单 $i",
            cover = null,
            author = "作者",
            playCount = 12_000L,
            favoriteCount = null,
            songCount = 30,
            description = null,
        )
    }

    @Test
    @Config(qualifiers = FormFactors.PHONE)
    fun phone_playlists() {
        setPage()
        composeTestRule.onRoot().captureRoboImage()
    }

    @Test
    @Config(qualifiers = FormFactors.FOLDABLE)
    fun foldable_playlists() {
        setPage()
        composeTestRule.onRoot().captureRoboImage()
    }

    @Test
    @Config(qualifiers = FormFactors.TABLET)
    fun tablet_playlists() {
        setPage()
        composeTestRule.onRoot().captureRoboImage()
    }

    @Test
    @Config(qualifiers = FormFactors.DESKTOP)
    fun desktop_playlists() {
        setPage()
        composeTestRule.onRoot().captureRoboImage()
    }
}
