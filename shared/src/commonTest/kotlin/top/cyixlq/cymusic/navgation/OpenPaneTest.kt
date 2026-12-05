package top.cyixlq.cymusic.navgation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 第三栏的两个入口：**替换**（[openAsDetail]）与**入栈**（[openAsChild]）。
 *
 * 为什么由调用方声明而不是按路由类型自动判断：搜索页是第三栏内容，在搜索结果里
 * 点歌单若按「PlaylistDetail 是根级」就替换，会把搜索页连同查询词一起弹掉。
 * 语义取决于**点击发生在哪一层**，只有调用方知道。这里逐条钉住两种语义。
 */
class OpenPaneTest {

    // NavBackStack 1.2.0 有 vararg 构造器：`NavBackStack(vararg T)`（已核实）。
    private fun stackOf(vararg keys: NavKey): NavBackStack<NavKey> = NavBackStack(*keys)

    @Test
    fun openAsDetailReplacesEverythingAboveHome() {
        val stack = stackOf(Route.Home(0), Route.PlaylistDetail("kw", "1"))
        stack.openAsDetail(Route.Settings)
        assertEquals(listOf(Route.Home(0), Route.Settings), stack.toList())
    }

    @Test
    fun openAsDetailAlsoClearsPlaceholderSentinel() {
        val stack = stackOf(Route.Home(0), Route.DetailPlaceholder)
        stack.openAsDetail(Route.PlaylistDetail("kw", "1"))
        assertEquals(listOf(Route.Home(0), Route.PlaylistDetail("kw", "1")), stack.toList())
    }

    @Test
    fun openAsChildKeepsCurrentDetail() {
        val stack = stackOf(Route.Home(0), Route.Search, Route.PlaylistDetail("kw", "1"))
        stack.openAsChild(Route.About)
        // 保留 Search 与 PlaylistDetail，只在其上压入
        assertEquals(4, stack.size)
        assertEquals(Route.About, stack.last())
        assertEquals(
            listOf(Route.Home(0), Route.Search, Route.PlaylistDetail("kw", "1"), Route.About),
            stack.toList(),
        )
    }

    @Test
    fun openAsChildPopsFullScreenPlayerFirst() {
        val stack = stackOf(Route.Home(0), Route.Player)
        stack.openAsChild(Route.AddToPlaylist)
        assertEquals(listOf(Route.Home(0), Route.AddToPlaylist), stack.toList())
    }

    // --- 下面三条是 brief 之外的补强：覆盖两个入口在边界栈上的退路 ---

    /** 窄屏首页（栈里只有 Home）点出来的页面：openAsChild 退化为单纯压入。 */
    @Test
    fun openAsChildFromHomeIsJustPush() {
        val stack = stackOf(Route.Home(0))
        stack.openAsChild(Route.SongFilter)
        assertEquals(listOf(Route.Home(0), Route.SongFilter), stack.toList())
    }

    /**
     * 从播放页打开第三栏页面：只弹掉栈顶的 `Player`，被它盖住的详情要留着。
     *
     * 不能「弹到第一个非 Player 条目为止」——`[Home, Search, Player]` 里 Search 是
     * 用户搜索到一半的上下文，退出播放页后必须还在。
     */
    @Test
    fun openAsChildOnlyPopsTrailingPlayer() {
        val stack = stackOf(Route.Home(0), Route.Search, Route.Player)
        stack.openAsChild(Route.AddToPlaylist)
        assertEquals(
            listOf(Route.Home(0), Route.Search, Route.AddToPlaylist),
            stack.toList(),
        )
    }

    /** 栈里没有 Home（理论不发生）时不丢内容：退化为直接追加。 */
    @Test
    fun openAsDetailWithoutHomeAppends() {
        val stack = stackOf(Route.Search)
        stack.openAsDetail(Route.Settings)
        assertEquals(listOf(Route.Search, Route.Settings), stack.toList())
    }
}
