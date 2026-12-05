package top.cyixlq.cymusic.ui.batch

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route

/**
 * `openBatchSongs` 的 [openBatchSongs] 第二个维度：**入口在哪一层**。
 *
 * 多选页有两个入口，栈行为必须不同：
 * - 内容页（首页）的操作行进多选 → **替换第三栏**；
 * - 第三栏的详情页（歌单 / 榜单 / 本地 / 搜索结果）进多选 → **入栈**，返回落回那个详情。
 *
 * 不能两个入口共用一个默认值：若都用替换，用户在歌单里点「多选」再返回会直接落到首页、
 * 得重新找歌单；若都用入栈，从首页进的多选页退出后会在栈里留下一个已无意义的中间页。
 *
 * 快照字段（`localLibrary` / `entry`）的语义已由 `BatchBottomBarVisibilityTest` 覆盖，
 * 这里只钉导航层。
 */
class BatchSongEntryPaneTest {

    private fun song(): Song = Song(
        platform = Platform.KW,
        id = "1",
        name = "歌",
        artist = "歌手",
        album = null,
        duration = 1000L,
        cover = null,
        availableQualities = emptyList(),
    )

    private fun install(vararg keys: NavKey): NavBackStack<NavKey> {
        val stack = NavBackStack(*keys)
        LocalNavController.set(stack)
        return stack
    }

    @AfterTest
    fun clearNavController() {
        // LocalNavController 是进程级单例：不还原会让同进程后续测试读到这条栈。
        LocalNavController.set(NavBackStack())
    }

    /**
     * 内容页入口（`asChild = false`）：歌单详情被替换掉，栈里只剩首页与新多选页。
     *
     * 当前**没有生产调用方**——现有 6 个入口全在第三栏页面里。这个用例守住
     * `openAsDetail` 这一侧的行为，等将来真的出现内容页入口时它已经是对的。
     */
    @Test
    fun contentPageEntryReplacesThirdPane() {
        val stack = install(Route.Home(0), Route.PlaylistDetail("kw", "1"))

        openBatchSongs(listOf(song()), asChild = false)

        assertEquals(listOf(Route.Home(0), Route.BatchSongs()), stack.toList())
    }

    /** 第三栏入口（`asChild = true`）：歌单详情留在栈里，多选页压在它上面。 */
    @Test
    fun thirdPaneEntryPushesInsideThirdPane() {
        val stack = install(Route.Home(0), Route.PlaylistDetail("kw", "1"))

        openBatchSongs(listOf(song()), asChild = true)

        assertEquals(
            listOf(Route.Home(0), Route.PlaylistDetail("kw", "1"), Route.BatchSongs()),
            stack.toList(),
        )
    }

    /** 从播放页进多选：先弹掉整页的 Player，再按各自规则压入。 */
    @Test
    fun childEntryPopsPlayerFirst() {
        val stack = install(Route.Home(0), Route.Player)

        openBatchSongs(listOf(song()), asChild = true)

        assertEquals(listOf(Route.Home(0), Route.BatchSongs()), stack.toList())
    }
}
