package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.batch.openBatchSongs
import top.cyixlq.cymusic.ui.widget.PlayerCard

@OptIn(ExperimentalMaterial3Api::class, ExperimentalCoroutinesApi::class)
@Composable
fun SearchScreen() {
    val searchViewModel = viewModel(SearchViewModel::class.java)

    // 输入框文字由 ViewModel 持有：进入歌单详情再返回时页面会重组，
    // 放在 remember 里会丢，导致返回后搜索框空白。
    val searchQuery by searchViewModel.query.collectAsStateWithLifecycle()

    val isRefreshing by searchViewModel.isLoading.collectAsStateWithLifecycle()
    val searchResult by searchViewModel.searchResult.collectAsStateWithLifecycle()
    val error by searchViewModel.error.collectAsStateWithLifecycle()
    val tab by searchViewModel.tab.collectAsStateWithLifecycle()
    val playlistResult by searchViewModel.playlistResult.collectAsStateWithLifecycle()
    val playlistLoading by searchViewModel.playlistLoading.collectAsStateWithLifecycle()
    val playlistError by searchViewModel.playlistError.collectAsStateWithLifecycle()
    val songsNextPage by searchViewModel.songsNextPage.collectAsStateWithLifecycle()
    val loadingMoreSongs by searchViewModel.loadingMoreSongs.collectAsStateWithLifecycle()
    val playlistNextPage by searchViewModel.playlistNextPage.collectAsStateWithLifecycle()
    val loadingMorePlaylists by searchViewModel.loadingMorePlaylists.collectAsStateWithLifecycle()
    val history by searchViewModel.history.collectAsStateWithLifecycle()
    val hasSearched by searchViewModel.hasSearched.collectAsStateWithLifecycle()
    val suggestions by searchViewModel.suggestions.collectAsStateWithLifecycle()
    val hotWords by searchViewModel.hotWords.collectAsStateWithLifecycle()
    val nav = LocalNavController.get()

    // 进入搜索页就拉一次热搜（与平台无关，只请求一次）。
    LaunchedEffect(Unit) { searchViewModel.ensureHotWords() }

    val keyboardController = LocalSoftwareKeyboardController.current
    val backgroundColor = MaterialTheme.colorScheme.background
    val backdrop = rememberLayerBackdrop {
        drawRect(backgroundColor)
        drawContent()
    }

    // 单曲 / 歌单两页支持左右滑动，页签与滑动双向联动。
    val tabs = SearchTab.entries
    val pagerState = rememberPagerState(initialPage = tab.ordinal, pageCount = { tabs.size })
    val scope = rememberCoroutineScope()

    // 点页签切页时同步 ViewModel（它会按需补拉歌单）。
    LaunchedEffect(pagerState.currentPage) {
        tabs.getOrNull(pagerState.currentPage)?.let(searchViewModel::selectTab)
    }
    // 外部（如恢复状态）改变页签时，把 pager 滚过去。
    LaunchedEffect(tab) {
        if (pagerState.currentPage != tab.ordinal) pagerState.animateScrollToPage(tab.ordinal)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    SearchBarDefaults.InputField(
                        query = searchQuery,
                        onQueryChange = { searchViewModel.onQueryChanged(it) },
                        onSearch = {
                            keyboardController?.hide()
                            searchViewModel.searchSong(it)
                        },
                        expanded = false,
                        onExpandedChange = {},
                        placeholder = {
                            Text(
                                text = stringResource(id = R.string.pls_enter_song_name_to_search),
                                fontSize = 15.sp
                            )
                        },
                        leadingIcon = {
                            Icon(
                                painterResource(R.drawable.search),
                                contentDescription = stringResource(R.string.search)
                            )
                        },
                        trailingIcon = {
                            // 参考 UI：输入框右侧的清空按钮，仅在有内容时出现。
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        searchViewModel.resetToHistory()
                                    }
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.clear),
                                        contentDescription = stringResource(R.string.clear),
                                    )
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            LocalNavController.get()?.removeLastOrNull()
                        }
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.outline_arrow_back_24),
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                },
            )
        },
        bottomBar = {
            PlayerCard(
                backdrop = backdrop,
                modifier = Modifier.windowInsetsPadding(NavigationBarDefaults.windowInsets)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .padding(
                    top = innerPadding.calculateTopPadding(),
                    start = innerPadding.calculateLeftPadding(LayoutDirection.Ltr),
                    end = innerPadding.calculateRightPadding(LayoutDirection.Ltr),
                ),
        ) {
            // 正在输入且有联想词时，优先展示联想列表（对标项目：搜索框下方弹出候选）。
            if (searchQuery.isNotBlank() && suggestions.isNotEmpty() && !hasSearched) {
                Spacer(modifier = Modifier.height(4.dp))
                SearchSuggestionSheet(
                    query = searchQuery,
                    suggestions = suggestions,
                    onSearchRaw = {
                        keyboardController?.hide()
                        searchViewModel.searchSong(searchQuery)
                    },
                    onSelect = { suggestion ->
                        keyboardController?.hide()
                        searchViewModel.searchSong(suggestion.keyword)
                    },
                )
                return@Column
            }

            // 尚未搜索时展示搜索历史与热门搜索：有历史则历史在上、热搜在下，
            // 没有历史时直接展示热搜。
            if (!hasSearched) {
                Spacer(modifier = Modifier.height(8.dp))
                if (history.isEmpty() && hotWords.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.no_search_suggestions_yet),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    val onSelectWord: (String) -> Unit = { word ->
                        keyboardController?.hide()
                        searchViewModel.searchSong(word)
                    }
                    // 历史最多 20 条、热搜最多 10 条，展开后可能超出一屏，这里让它可滚动。
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        if (history.isNotEmpty()) {
                            SearchHistoryPanel(
                                history = history,
                                onSelect = onSelectWord,
                                onRemove = { searchViewModel.removeHistory(it) },
                                onClearAll = { searchViewModel.clearHistory() },
                            )
                        }
                        HotSearchPanel(
                            hotWords = hotWords,
                            onSelect = onSelectWord,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
                return@Column
            }

            SearchTabRow(
                selected = tabs[pagerState.currentPage],
                onSelect = { target ->
                    scope.launch { pagerState.animateScrollToPage(target.ordinal) }
                },
            )
            val bottomPadding = innerPadding.calculateBottomPadding()
            // 单曲与歌单各自独立滚动、状态互不影响；滑动与页签双向联动。
            HorizontalPager(
                state = pagerState,
                // Column 里用 weight 占满页签以下的剩余高度。
                modifier = Modifier.fillMaxWidth().weight(1f),
                beyondViewportPageCount = 0,
            ) { page ->
                when (tabs.getOrNull(page)) {
                    SearchTab.SONG -> SearchSongResults(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        isRefreshing = isRefreshing,
                        songs = searchResult,
                        hasError = error != null,
                        onRefresh = { searchViewModel.searchSong() },
                        contentPadding = PaddingValues(bottom = bottomPadding),
                        onOpenBatch = { openBatchSongs(searchResult) },
                        hasMore = songsNextPage != null,
                        loadingMore = loadingMoreSongs,
                        onLoadMore = { searchViewModel.loadMoreSongs() },
                    )

                    SearchTab.PLAYLIST -> SearchPlaylistResults(
                        modifier = Modifier.fillMaxSize(),
                        loading = playlistLoading,
                        playlists = playlistResult,
                        hasError = playlistError != null,
                        onOpenPlaylist = { summary ->
                            nav?.add(Route.PlaylistDetail(summary.platform.id, summary.id))
                        },
                        contentPadding = PaddingValues(bottom = bottomPadding),
                        hasMore = playlistNextPage != null,
                        loadingMore = loadingMorePlaylists,
                        onLoadMore = { searchViewModel.loadMorePlaylists() },
                    )

                    null -> Unit
                }
            }
        }
    }
}
