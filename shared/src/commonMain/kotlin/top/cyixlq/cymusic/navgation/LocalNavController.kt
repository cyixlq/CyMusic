package top.cyixlq.cymusic.navgation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey

/**
 * 全局导航栈的持有者。
 *
 * 为什么是全局单例而不是 CompositionLocal：调用点分布在屏幕深处
 * （列表项菜单、ViewModel 回调）和壳层之外（桌面宿主），只有少数几个页面
 * 拿得到 `backStack` 参数。`AppNav` 在组合时 [set] 进来，其余地方 [get] 出来用。
 *
 * 两个导航入口的差别是本批次的核心语义（见 spec §4.5）：
 * - [openAsDetail]：从**内容页**（首页）点出来的页面 → **替换第三栏**。
 * - [openAsChild]：从**第三栏页面内部**再点出来的页面 → 在第三栏内**入栈**。
 *
 * 为什么由调用方声明而不是按路由类型自动判断：搜索页是第三栏内容，在搜索结果里
 * 点歌单若按「PlaylistDetail 是根级」就替换，会把搜索页连同查询词一起弹掉。
 * 语义取决于**点击发生在哪一层**，只有调用方知道。
 */
object LocalNavController {

    private var navBackStack: NavBackStack<NavKey>? = null

    fun set(backStack: NavBackStack<NavKey>) {
        navBackStack = backStack
    }

    fun get(): NavBackStack<NavKey>? = navBackStack

    /** 替换第三栏：先清掉首页之上的所有条目，再压入。栈未就绪时什么也不做。 */
    fun openAsDetail(route: NavKey) {
        navBackStack?.openAsDetail(route)
    }

    /** 第三栏内入栈：保留当前第三栏内容，只清掉整页覆盖的路由。栈未就绪时什么也不做。 */
    fun openAsChild(route: NavKey) {
        navBackStack?.openAsChild(route)
    }
}

/**
 * 替换第三栏。
 *
 * 从后往前找最后一个 [Route.Home]，删掉它之后的全部条目，再压入 [route]。
 * 栈里没有 Home（理论上不会发生）时退化为直接追加，不丢内容。
 *
 * 这样得到的不变量是：**首页之上恰好一个条目**。它同时会清掉
 * [Route.DetailPlaceholder]——哨兵也是「首页之上的一条」，替换第三栏时自然该走。
 *
 * **替换之后栈里没有哨兵，这是对的，不要补**：壳层只在 `LaunchedEffect(isWide)`
 * 里维护哨兵，也就是只在窗口跨过分栏断点时跑。若在这里补一个哨兵、或让壳层监听栈变化
 * 补哨兵，返回时就会「弹掉哨兵 → 壳层又加回来」形成返回死循环。
 * 详情本身已经占住第三栏，`listPane(detailPlaceholder = …)` 也还有兜底。
 */
fun NavBackStack<NavKey>.openAsDetail(route: NavKey) {
    val homeIndex = indexOfLast { it is Route.Home }
    if (homeIndex >= 0) {
        while (size > homeIndex + 1) removeAt(lastIndex)
    }
    add(route)
}

/**
 * 第三栏内入栈。
 *
 * 只弹掉**连续的**栈顶整页路由（当前只有 [Route.Player]）：从播放页打开任何页面
 * 都要先退出播放页，否则导航栈里会带着一个无窗格元数据的条目，场景计算不稳定。
 *
 * 只弹栈顶连续的那几条，不是「弹到第一个非 Player 条目为止」——后者在
 * `[Home, Search, Player]` 上会连 Search 一起弹掉。搜索结果与查询词要留着。
 */
fun NavBackStack<NavKey>.openAsChild(route: NavKey) {
    while (lastOrNull() is Route.Player) removeAt(lastIndex)
    add(route)
}
