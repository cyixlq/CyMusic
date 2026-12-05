package top.cyixlq.cymusic.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.boards.BoardsPage
import top.cyixlq.cymusic.ui.mylist.MinePage
import top.cyixlq.cymusic.ui.playlists.PlaylistsPage
import top.cyixlq.cymusic.ui.widget.PLAYER_CARD_RESERVED_HEIGHT
import top.cyixlq.cymusic.ui.widget.PlayerCard

/** 首页三个页签的序号，与 [Route.Home.tab] 一一对应。 */
object HomeTab {
    const val PLAYLISTS = 0
    const val BOARDS = 1
    const val MINE = 2
    const val COUNT = 3
}

/**
 * 首页内容：三个页签的横向分页。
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
    val scope = rememberCoroutineScope()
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
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .collect { page -> if (page != tab) onTabChange(page) }
    }

    val playbackState by LocalPlaybackUi.current.state.collectAsStateWithLifecycle()
    val hasPlayer = playbackState.currentPlayInfo != null
    val backgroundColor = MaterialTheme.colorScheme.background
    // 液态玻璃要折射内容，backdrop 必须包住内容层。
    val backdrop = rememberLayerBackdrop {
        drawRect(backgroundColor)
        drawContent()
    }

    // 内容层：分页列表。迷你播放器叠在底部（而非放进 bottomBar），
    // 这样列表能延伸到它下方供玻璃折射。
    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pagerState,
                key = { it },
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(backdrop),
            ) { page ->
                // 列表要在自身 contentPadding 里预留播放器高度，否则最后一项会被盖住。
                // 只有页面自己渲染迷你卡片时才需要预留高度。
                // 桌面端由全局播放条负责（在 NavDisplay 之外），再预留就会多出一块空白。
                val bottomBarHeight =
                    if (hasPlayer && !LocalCapabilities.current.hostProvidesPlayerBar) {
                        PLAYER_CARD_RESERVED_HEIGHT
                    } else {
                        0.dp
                    }
                when (page) {
                    HomeTab.PLAYLISTS -> PlaylistsPage(
                        onOpenPlaylist = onOpenPlaylist,
                        bottomContentPadding = bottomBarHeight,
                    )
                    HomeTab.BOARDS -> BoardsPage(
                        bottomContentPadding = bottomBarHeight,
                        onOpenBoard = onOpenBoard,
                    )
                    HomeTab.MINE -> MinePage(
                        onOpenPlaylist = { id -> LocalNavController.openAsDetail(Route.MyPlaylistDetail(id)) },
                        onOpenSettings = { LocalNavController.openAsDetail(Route.Settings) },
                        onOpenLocalMusic = { LocalNavController.openAsDetail(Route.LocalMusic) },
                        bottomContentPadding = bottomBarHeight,
                    )
                }
            }
        }
        // 迷你播放器：叠在内容之上，保持液态玻璃折射。
        // 宿主自带全局播放条时（桌面端）不再渲染，否则每进一个页面就多一个卡片。
        if (!LocalCapabilities.current.hostProvidesPlayerBar) {
            PlayerCard(
                backdrop = backdrop,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            )
        }
    }
}
