package top.cyixlq.cymusic.navgation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 守第三栏哨兵的不变量：**宽屏时首页之上至少有一个 detail 条目，窄屏时一个都没有。**
 *
 * 为什么必须有它：`ListDetailSceneStrategy` 在窄屏（窄到只有 1 个窗格）时返回 null，
 * NavDisplay 于是回退到单页场景；而它的 `detailPlaceholder` 兜底在宽屏下也**不一定**可达。
 * 这两条结论都只能靠这里的不变量来保证行为，而不是靠策略自身的兜底。
 *
 * 修复过的一个真实缺陷：窄屏只弹栈顶的哨兵是不够的。宽屏下先补哨兵、再从首页
 * 压入设置页，栈是 `[Home, 哨兵, Settings]`；缩窄窗口后哨兵被埋在中间，
 * 用户从设置页返回就落到一整页空白上。所以窄屏要删**全部**哨兵。
 */
class DetailSentinelTest {

    private fun stackOf(vararg keys: NavKey): NavBackStack<NavKey> = NavBackStack(*keys)

    @Test
    fun wideInsertsSentinelWhenNothingSelected() {
        val stack = stackOf(Route.Home())
        maintainDetailSentinel(stack, isWide = true)
        assertEquals(listOf(Route.Home(), Route.DetailPlaceholder), stack.toList())
    }

    @Test
    fun wideIsIdempotent() {
        val stack = stackOf(Route.Home(), Route.DetailPlaceholder)
        maintainDetailSentinel(stack, isWide = true)
        assertEquals(listOf(Route.Home(), Route.DetailPlaceholder), stack.toList())
    }

    @Test
    fun wideDoesNotInsertWhenADetailIsAlreadyPresent() {
        val stack = stackOf(Route.Home(), Route.PlaylistDetail(platform = "kw", playlistId = "1"))
        maintainDetailSentinel(stack, isWide = true)
        assertEquals(
            listOf(Route.Home(), Route.PlaylistDetail(platform = "kw", playlistId = "1")),
            stack.toList(),
        )
    }

    @Test
    fun narrowRemovesSentinel() {
        val stack = stackOf(Route.Home(), Route.DetailPlaceholder)
        maintainDetailSentinel(stack, isWide = false)
        assertEquals(listOf(Route.Home()), stack.toList())
    }

    @Test
    fun narrowRemovesSentinelEvenWhenBuriedUnderADetail() {
        val stack = stackOf(Route.Home(), Route.DetailPlaceholder, Route.Settings)
        maintainDetailSentinel(stack, isWide = false)
        assertEquals(listOf(Route.Home(), Route.Settings), stack.toList())
    }

    @Test
    fun narrowKeepsAnOpenDetail() {
        val stack = stackOf(Route.Home(), Route.PlaylistDetail(platform = "kw", playlistId = "1"))
        maintainDetailSentinel(stack, isWide = false)
        assertEquals(
            listOf(Route.Home(), Route.PlaylistDetail(platform = "kw", playlistId = "1")),
            stack.toList(),
        )
    }

    @Test
    fun wideningAfterSelectionDoesNotAddASentinel() {
        val stack = stackOf(Route.Home(), Route.Settings)
        maintainDetailSentinel(stack, isWide = true)
        assertEquals(listOf(Route.Home(), Route.Settings), stack.toList())
    }
}
