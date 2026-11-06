package top.cyixlq.cymusic.ui.home

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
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
                NavigationBar(modifier = modifier.fillMaxWidth()) {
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
        HorizontalPager(
            state = pagerState,
            key = { it },
            // 内容铺满到迷你播放器与导航栏下方，液态玻璃才能折射到列表内容；
            // 列表自身的底部内边距由各页面通过 contentBottomPadding 预留，
            // 保证最后一项仍可滚到播放器上方（否则最后一排点不到）。
            modifier = modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .padding(
                    top = innerPadding.calculateTopPadding(),
                    start = innerPadding.calculateLeftPadding(LayoutDirection.Ltr),
                    end = innerPadding.calculateRightPadding(LayoutDirection.Ltr),
                ),
        ) { page ->
            // bottomBar 的实测高度（迷你播放器 + 导航栏）。列表要在自身 contentPadding 里
            // 预留这么多，否则最后一项会被播放器盖住。pager 本身不消费这个 padding，
            // 所以内容仍绘制到播放器下方供玻璃折射。
            val bottomBarHeight = innerPadding.calculateBottomPadding()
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
