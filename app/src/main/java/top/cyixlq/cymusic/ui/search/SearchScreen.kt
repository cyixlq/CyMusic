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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.navgation.Route
import top.cyixlq.cymusic.ui.batch.openBatchSongs
import top.cyixlq.cymusic.ui.widget.PlayerCard

@OptIn(ExperimentalMaterial3Api::class, ExperimentalCoroutinesApi::class)
@Composable
fun SearchScreen() {
    val searchViewModel = viewModel(SearchViewModel::class.java)

    var searchQuery by remember { mutableStateOf("") } // 搜索输入状态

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
    val nav = LocalNavController.get()

    val keyboardController = LocalSoftwareKeyboardController.current
    val backgroundColor = MaterialTheme.colorScheme.background
    val backdrop = rememberLayerBackdrop {
        drawRect(backgroundColor)
        drawContent()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    SearchBarDefaults.InputField(
                        query = searchQuery,
                        onQueryChange = {
                            searchQuery = it
                        },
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
                                        searchQuery = ""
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
            // 尚未搜索时只展示搜索历史，搜索框下方、紧贴顶部。
            if (!hasSearched) {
                Spacer(modifier = Modifier.height(8.dp))
                if (history.isEmpty()) {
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
                    // 历史最多 20 条，展开后可能超出一屏，这里让它可滚动。
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        SearchHistoryPanel(
                            history = history,
                            onSelect = { word ->
                                searchQuery = word
                                keyboardController?.hide()
                                searchViewModel.searchSong(word)
                            },
                            onRemove = { searchViewModel.removeHistory(it) },
                            onClearAll = { searchViewModel.clearHistory() },
                        )
                    }
                }
                return@Column
            }

            SearchTabRow(
                selected = tab,
                onSelect = { searchViewModel.selectTab(it) },
            )
            val bottomPadding = innerPadding.calculateBottomPadding()
            when (tab) {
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
            }
        }
    }
}
