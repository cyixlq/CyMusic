package top.cyixlq.cymusic.ui.home

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.boards.BoardsPage
import top.cyixlq.cymusic.ui.mylist.MinePage
import top.cyixlq.cymusic.ui.playlists.PlaylistsPage
import top.cyixlq.cymusic.ui.widget.PlayerCard

private const val TAB_PLAYLISTS = 0
private const val TAB_BOARDS = 1
private const val TAB_MINE = 2

/** Material3 `NavigationBar` 的内容高度（不含系统导航栏 inset）。 */
private val NAVIGATION_BAR_CONTENT_HEIGHT: Dp = 80.dp

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberPagerState(initialPage = TAB_PLAYLISTS, pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val backgroundColor = MaterialTheme.colorScheme.background
    val backdrop = rememberLayerBackdrop {
        drawRect(backgroundColor)
        drawContent()
    }
    val nav = LocalNavController.get()
    // 底部导航条的实际高度（组件内容 + 系统导航栏 inset）。用它把列表底边收在导航条上沿：
    // 导航条不透明，列表画到它下面只是多一遍看不见的绘制。初值按 Material3 的 80dp
    // 加系统 inset 估算，避免首帧按 0 计算。
    val density = LocalDensity.current
    val systemNavInset = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    var navigationBarHeight by remember { mutableStateOf(NAVIGATION_BAR_CONTENT_HEIGHT + systemNavInset) }
    val onOpenPlaylist: (PlaylistSummary) -> Unit = { summary ->
        nav?.add(Route.PlaylistDetail(summary.platform.id, summary.id))
    }
    val onOpenBoard: (top.cyixlq.cymusic.model.bean.Board) -> Unit = { board ->
        nav?.add(
            Route.BoardDetail(
                platform = board.platform.id,
                boardId = board.id,
                boardName = board.name,
                boardCover = board.cover,
                boardUpdateNote = board.updateNote,
            ),
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                modifier = modifier.fillMaxWidth(),
                title = {
                    Text(
                        text = stringResource(
                            when (pagerState.currentPage) {
                                TAB_BOARDS -> R.string.tab_boards
                                TAB_MINE -> R.string.tab_mine
                                else -> R.string.tab_playlists
                            },
                        ),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                actions = {
                    IconButton(onClick = { nav?.add(Route.Search) }) {
                        Icon(
                            painter = painterResource(id = R.drawable.search),
                            contentDescription = stringResource(R.string.search),
                        )
                    }
                },
            )
        },
        bottomBar = {
            Column {
                PlayerCard(backdrop = backdrop)
                NavigationBar(
                    modifier = modifier
                        .fillMaxWidth()
                        // 实测导航条高度，供列表把底边收在它上沿。
                        .onSizeChanged {
                            val measured = with(density) { it.height.toDp() }
                            if (measured > 0.dp && measured != navigationBarHeight) {
                                navigationBarHeight = measured
                            }
                        },
                ) {
                    NavigationBarItem(
                        selected = pagerState.currentPage == TAB_PLAYLISTS,
                        onClick = { scope.launch { pagerState.animateScrollToPage(TAB_PLAYLISTS) } },
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.outline_playlist_play_24),
                                contentDescription = null,
                            )
                        },
                        label = { Text(stringResource(R.string.tab_playlists)) },
                    )
                    NavigationBarItem(
                        selected = pagerState.currentPage == TAB_BOARDS,
                        onClick = { scope.launch { pagerState.animateScrollToPage(TAB_BOARDS) } },
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.outline_local_fire_department_24),
                                contentDescription = null,
                            )
                        },
                        label = { Text(stringResource(R.string.tab_boards)) },
                    )
                    NavigationBarItem(
                        selected = pagerState.currentPage == TAB_MINE,
                        onClick = { scope.launch { pagerState.animateScrollToPage(TAB_MINE) } },
                        icon = {
                            Icon(
                                painter = painterResource(R.drawable.baseline_person_24),
                                contentDescription = null,
                            )
                        },
                        label = { Text(stringResource(R.string.tab_mine)) },
                    )
                }
            }
        },
    ) { innerPadding ->
        // 导航栏是不透明的，列表画到它下面只是白画一遍（GPU 过度绘制）。
        // 这里把内容区底边收在导航栏顶部：仍然盖到迷你播放器下方让玻璃折射列表内容，
        // 但不会再多叠一层看不见的绘制。
        HorizontalPager(
            state = pagerState,
            key = { it },
            // 内容铺到迷你播放器下方，液态玻璃才能折射到列表内容；
            // 列表自身的底部内边距由各页面通过 contentBottomPadding 预留，
            // 保证最后一项仍可滚到播放器上方（否则最后一排点不到）。
            modifier = modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .padding(
                    top = innerPadding.calculateTopPadding(),
                    start = innerPadding.calculateLeftPadding(LayoutDirection.Ltr),
                    end = innerPadding.calculateRightPadding(LayoutDirection.Ltr),
                    bottom = navigationBarHeight,
                ),
        ) { page ->
            // 迷你播放器占的高度（已扣掉内容区自己让出的导航栏高度）。
            // 列表要在自身 contentPadding 里预留这么多，否则最后一项会被播放器盖住。
            val bottomBarHeight = (innerPadding.calculateBottomPadding() - navigationBarHeight)
                .coerceAtLeast(0.dp)
            when (page) {
                TAB_PLAYLISTS -> PlaylistsPage(
                    onOpenPlaylist = onOpenPlaylist,
                    bottomContentPadding = bottomBarHeight,
                )
                TAB_BOARDS -> BoardsPage(
                    bottomContentPadding = bottomBarHeight,
                    onOpenBoard = onOpenBoard,
                )
                TAB_MINE -> MinePage(
                    onOpenPlaylist = { id -> nav?.add(Route.MyPlaylistDetail(id)) },
                    onOpenSettings = { nav?.add(Route.Settings) },
                    onOpenDownloads = { nav?.add(Route.DownloadManager) },
                    bottomContentPadding = bottomBarHeight,
                )
            }
        }
    }
}
