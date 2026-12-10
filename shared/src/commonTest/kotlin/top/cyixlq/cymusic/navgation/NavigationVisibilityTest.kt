package top.cyixlq.cymusic.navgation

import androidx.navigation3.runtime.NavKey
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 导航区可见性规则（Android 手机端导航条适配）。
 *
 * 核心语义：**窄屏下二级页就是整页**，不该留着底部导航栏。
 * 宽屏下同样的路由是第三栏，导航区必须留着（否则左侧列表点不到别的项）。
 *
 * 这些用例直接覆盖 QA 点名的页面：歌单详情、榜单详情、搜索结果里的歌单详情、
 * 本地/下载列表、设置页。
 */
class NavigationVisibilityTest {

    private fun stack(vararg keys: NavKey): List<NavKey> = keys.toList()

    /** QA 点名的窄屏二级页：全部应当隐藏导航区。 */
    @Test
    fun narrowScreenSecondaryPagesHideNavigation() {
        val pages: List<NavKey> = listOf(
            Route.PlaylistDetail("kw", "1"),
            Route.BoardDetail("kw", "b1", "榜单"),
            Route.MyPlaylistDetail(1L),
            Route.LocalMusic,
            Route.Settings,
            Route.About,
            Route.SongFilter,
            Route.BatchSwitch(1L),
        )
        pages.forEach { page ->
            assertFalse(
                shouldShowNavigation(stack(Route.Home(0), page), isWide = false, fixedFullScreen = false),
                "窄屏下 $page 应占满全屏、不显示导航区",
            )
        }
    }

    /** 同样的页面在宽屏下是第三栏，导航区必须留着。 */
    @Test
    fun wideScreenSecondaryPagesKeepNavigation() {
        val pages: List<NavKey> = listOf(
            Route.PlaylistDetail("kw", "1"),
            Route.BoardDetail("kw", "b1", "榜单"),
            Route.LocalMusic,
            Route.Settings,
        )
        pages.forEach { page ->
            assertTrue(
                shouldShowNavigation(stack(Route.Home(0), page), isWide = true, fixedFullScreen = false),
                "宽屏下 $page 是第三栏，导航区应保持可见",
            )
        }
    }

    /** 窄屏首页本身：显示导航区（用户要在页签间切换）。 */
    @Test
    fun narrowHomeShowsNavigation() {
        assertTrue(
            shouldShowNavigation(stack(Route.Home(0)), isWide = false, fixedFullScreen = false),
        )
    }

    /** 固定整页路由（播放 / 多选 / 添加歌单）在任何宽度都不显示导航区。 */
    @Test
    fun fixedFullScreenRoutesAlwaysHideNavigation() {
        listOf(Route.Player, Route.BatchSongs(), Route.AddToPlaylist).forEach { page ->
            assertFalse(
                shouldShowNavigation(stack(Route.Home(0), page), isWide = true, fixedFullScreen = true),
                "整页路由 $page 即使在宽屏也不该显示导航区",
            )
        }
    }

    /** 栈里没有首页时永不显示（避免在纯详情栈上出现没有意义的导航区）。 */
    @Test
    fun stackWithoutHomeHidesNavigation() {
        assertFalse(
            shouldShowNavigation(stack(Route.Settings), isWide = true, fixedFullScreen = false),
        )
    }

    /**
     * 三级栈：窄屏下从详情再进子页，仍然只有栈顶算数——依旧整页。
     */
    @Test
    fun narrowNestedDetailStillHidesNavigation() {
        assertFalse(
            shouldShowNavigation(
                stack(Route.Home(0), Route.Settings, Route.About),
                isWide = false,
                fixedFullScreen = false,
            ),
        )
    }
}
