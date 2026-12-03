package top.cyixlq.cymusic.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.boards.BoardsPage
import top.cyixlq.cymusic.ui.mylist.MinePage
import top.cyixlq.cymusic.ui.playlists.PlaylistsPage
import top.cyixlq.cymusic.ui.res.uiString
import top.cyixlq.cymusic.ui.res.uiIcon
import top.cyixlq.cymusic.ui.widget.PLAYER_CARD_RESERVED_HEIGHT
import top.cyixlq.cymusic.ui.widget.PlayerCard

private const val TAB_PLAYLISTS = 0
private const val TAB_BOARDS = 1
private const val TAB_MINE = 2

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberPagerState(initialPage = TAB_PLAYLISTS, pageCount = { 3 })
    val scope = rememberCoroutineScope()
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

    val playbackState by LocalPlaybackUi.current.state.collectAsStateWithLifecycle()
    val hasPlayer = playbackState.currentPlayInfo != null
    val backgroundColor = MaterialTheme.colorScheme.background
    // 液态玻璃要折射内容，backdrop 必须包住内容层。
    val backdrop = rememberLayerBackdrop {
        drawRect(backgroundColor)
        drawContent()
    }

    // 导航区自适应：手机竖屏走底部栏，平板/折叠屏展开走侧栏，桌面宽窗常驻侧栏。
    // 具体形态由 NavigationSuiteScaffold 依据窗口宽度自动选择（currentWindowAdaptiveInfo），
    // 不在这里手写断点——断点散落会形成隐式耦合。
    NavigationSuiteScaffold(
        modifier = modifier.fillMaxSize(),
        navigationItems = {
            NavigationSuiteItem(
                selected = pagerState.currentPage == TAB_PLAYLISTS,
                onClick = { scope.launch { pagerState.animateScrollToPage(TAB_PLAYLISTS) } },
                icon = { Icon(uiIcon("outline_playlist_play_24"), contentDescription = null) },
                label = { Text(uiString("tab_playlists")) },
            )
            NavigationSuiteItem(
                selected = pagerState.currentPage == TAB_BOARDS,
                onClick = { scope.launch { pagerState.animateScrollToPage(TAB_BOARDS) } },
                icon = { Icon(uiIcon("outline_local_fire_department_24"), contentDescription = null) },
                label = { Text(uiString("tab_boards")) },
            )
            NavigationSuiteItem(
                selected = pagerState.currentPage == TAB_MINE,
                onClick = { scope.launch { pagerState.animateScrollToPage(TAB_MINE) } },
                icon = { Icon(uiIcon("baseline_person_24"), contentDescription = null) },
                label = { Text(uiString("tab_mine")) },
            )
        },
    ) {
        // 内容层：顶栏 + 分页列表，铺满整个导航区剩余空间。
        // 迷你播放器叠在底部（而非放进 bottomBar），这样列表能延伸到它下方供玻璃折射。
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                TopAppBar(
                    modifier = Modifier.fillMaxWidth(),
                    title = {
                        Text(
                            text = uiString(
                                when (pagerState.currentPage) {
                                    TAB_BOARDS -> "tab_boards"
                                    TAB_MINE -> "tab_mine"
                                    else -> "tab_playlists"
                                },
                            ),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    actions = {
                        IconButton(onClick = { nav?.add(Route.Search) }) {
                            Icon(
                                painter = uiIcon("search"),
                                contentDescription = uiString("search"),
                            )
                        }
                    },
                )
                HorizontalPager(
                    state = pagerState,
                    key = { it },
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(backdrop),
                ) { page ->
                    // 列表要在自身 contentPadding 里预留播放器高度，否则最后一项会被盖住。
                    val bottomBarHeight = if (hasPlayer) PLAYER_CARD_RESERVED_HEIGHT else 0.dp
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
                            onOpenLocalMusic = { nav?.add(Route.LocalMusic) },
                            bottomContentPadding = bottomBarHeight,
                        )
                    }
                }
            }
            // 迷你播放器：叠在内容之上、导航区之上方，保持液态玻璃折射。
            PlayerCard(
                backdrop = backdrop,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            )
        }
    }
}
