package top.cyixlq.cymusic.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.ui.boards.BoardsPage
import top.cyixlq.cymusic.ui.mylist.MinePage
import top.cyixlq.cymusic.ui.playlists.PlaylistsPage
import top.cyixlq.cymusic.ui.search.SearchPage
import top.cyixlq.cymusic.ui.widget.LocalGlobalPlayerBar

/**
 * 首页页签的序号，与 [Route.Home.tab] 一一对应。
 *
 * 搜索也作为首页的一页（需求 3）：它不再是第三栏的独立页面，
 * 因此不再有顶栏上的搜索入口，也不需要「返回」——左右滑或点导航区即可离开。
 * 桌面端另有关掉手势滑动的开关（[HomeScreen] 的 `userScrollEnabled`），只剩点导航区。
 */
object HomeTab {
    const val PLAYLISTS = 0
    const val BOARDS = 1
    const val SEARCH = 2
    const val MINE = 3
    const val COUNT = 4
}

/**
 * 首页内容：四个页签（歌单 / 榜单 / 搜索 / 我的）的横向分页。
 *
 * **不再自己持有 `NavigationSuiteScaffold`**。导航栏被提到 `AppNav` 层包住整个
 * `NavDisplay`——否则宽屏列表-详情双窗格时，导航栏会被困在列表窗格内部，
 * 高度只到窗格底部，详情窗格也没有导航。
 *
 * 页签状态因此上移：当前页签由 [Route.Home.tab] 承载，这里只负责渲染与回报变化。
 *
 * **顶栏也由调用方提供**：同理，顶栏必须横跨「列表 + 详情」两个窗格，
 * 否则详情窗格顶部会留一块空白带。见 `AppNav` 的 `HomeTopBar`。
 *
 * **迷你播放卡片同样在壳层**：这里不再渲染卡片，也不再自持 backdrop。
 * 列表只需要按 [LocalGlobalPlayerBar] 给底部留出可滚动空间。
 *
 * @param tab 当前页签（来自路由）
 * @param onTabChange 用户切换页签时回调，由调用方写回路由
 */
@Composable
fun HomeScreen(
    tab: Int,
    onTabChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberPagerState(initialPage = tab, pageCount = { HomeTab.COUNT })
    // 首页是**内容页**（第一栏）：这里点出的任何页面都替换第三栏，而不是入栈。
    // 用 openAsDetail 而不是 add，才能保证「首页之上恰好一个条目」——
    // 否则从详情页里的入口再点一次会越堆越深，宽屏下第三栏的返回要按好几下。
    val onOpenPlaylist: (PlaylistSummary) -> Unit = { summary ->
        LocalNavController.openAsDetail(Route.PlaylistDetail(summary.platform.id, summary.id))
    }
    val onOpenBoard: (Board) -> Unit = { board ->
        LocalNavController.openAsDetail(
            Route.BoardDetail(
                platform = board.platform.id,
                boardId = board.id,
                boardName = board.name,
                boardCover = board.cover,
                boardUpdateNote = board.updateNote,
            ),
        )
    }

    // 路由驱动的外部切换（例如宽屏下点导航栏）：pager 跟随。
    LaunchedEffect(tab) {
        if (tab != pagerState.currentPage) {
            pagerState.animateScrollToPage(tab.coerceIn(0, HomeTab.COUNT - 1))
        }
    }
    // 用户滑动分页：把结果写回路由，导航栏的选中态才能跟着变。
    //
    // 桌面端 pager 关掉了手势滑动，这条只被 **Android 的用户滑动**触发；程序化
    // `animateScrollToPage` 也会走一遍，但那时 `tab` 已经等于目标页，判定为 false。
    //
    // **不能直接闭包捕获 `tab`**：本 effect 的 key 是 `pagerState`（`remember` 出来的
    // 稳定对象，永不变化），所以它**只启动一次**，闭包里读到的是首次组合时的 `tab`。
    // 那样会漏掉「滑回最初那个页签」的情形——例如首次就在搜索页（tab=2），
    // 滑到我的（3）能更新，再滑回搜索（2）时 `page != tab` 为 false，路由不再更新，
    // 于是 pager 显示搜索、导航栏却还高亮我的。
    //
    // `rememberUpdatedState` 让闭包每次都读到最新的 `tab`。
    val latestTab by rememberUpdatedState(tab)
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .collect { page ->
                if (shouldReportSwipe(page, latestTab)) onTabChange(page)
            }
    }

    // 列表要在自身 contentPadding 里预留卡片高度，否则最后一项会被盖住。
    // 卡片由壳层渲染，页面只读它当前占多高（无歌播放 / 播放页时为 0dp）。
    val bottomBarHeight = LocalGlobalPlayerBar.current

    Column(modifier = modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            key = { it },
            modifier = Modifier.fillMaxSize(),
            // 手势滑动按平台开关，由壳层的 `LocalCapabilities.pagerSwipeEnabled` 注入：
            // **桌面端关掉**（鼠标 / 触控板的横向拖拽容易误切页签，页签本来就有
            // 导航区入口），**Android 保持左右滑**。只影响 pager 自身的横向拖动，
            // 各页内部的竖向列表滚动不受影响。
            userScrollEnabled = LocalCapabilities.current.pagerSwipeEnabled,
        ) { page ->
            // 每页自己铺一层不透明底：HorizontalPager 滑动时两页会同时绘制，
            // 只要其中一页（如搜索页）没有背景色，就会透出另一页的内容，
            // 看上去像「两个界面重叠」。背景由壳层主题提供，各页不必各自重复。
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(androidx.compose.material3.MaterialTheme.colorScheme.background),
            ) {
                when (page) {
                    HomeTab.PLAYLISTS -> PlaylistsPage(
                        onOpenPlaylist = onOpenPlaylist,
                        bottomContentPadding = bottomBarHeight,
                    )
                    HomeTab.BOARDS -> BoardsPage(
                        bottomContentPadding = bottomBarHeight,
                        onOpenBoard = onOpenBoard,
                    )
                    HomeTab.SEARCH -> SearchPage()
                    HomeTab.MINE -> MinePage(
                        onOpenPlaylist = { id -> LocalNavController.openAsDetail(Route.MyPlaylistDetail(id)) },
                        onOpenSettings = { LocalNavController.openAsDetail(Route.Settings) },
                        onOpenLocalMusic = { LocalNavController.openAsDetail(Route.LocalMusic) },
                        bottomContentPadding = bottomBarHeight,
                    )
                }
            }
        }
    }
}

/**
 * 滑动分页后是否需要把新页签回报给路由。
 *
 * 抽成纯函数是为了能测「滑回最初那个页签」这一情形——它曾因闭包捕获旧 `tab`
 * 而被漏掉：`page != tab` 判定用的 `tab` 永远停在首次组合的值，
 * 于是滑回该值时不回报，导航栏高亮就与 pager 脱节。
 */
internal fun shouldReportSwipe(page: Int, currentTab: Int): Boolean = page != currentTab
