package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import top.cyixlq.cymusic.ui.mylist.PlaylistPickerSheet
import top.cyixlq.cymusic.ui.widget.BatchActionBar
import top.cyixlq.cymusic.ui.widget.BatchSelectionState
import top.cyixlq.cymusic.ui.widget.PlayerCard
import top.cyixlq.cymusic.ui.widget.enqueueBatchDownload
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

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
    val nav = LocalNavController.get()
    val batch = remember { BatchSelectionState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showBatchPicker by remember { mutableStateOf(false) }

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
                actions = {
                    if (!batch.isActive && searchResult.isNotEmpty()) {
                        IconButton(onClick = { batch.enter() }) {
                            Icon(
                                painter = painterResource(R.drawable.outline_checklist_24),
                                contentDescription = stringResource(R.string.batch_mode),
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (batch.isActive) {
                BatchActionBar(
                    count = batch.count,
                    total = searchResult.size,
                    onExit = { batch.exit() },
                    onSelectAll = { batch.selectAll(searchResult) },
                    onSelectNone = { batch.clear() },
                    onDownload = {
                        val selected = batch.songs
                        batch.exit()
                        scope.launch {
                            enqueueBatchDownload(context, selected)
                            R.string.download_started.getString().toastShort()
                        }
                    },
                    secondaryLabel = stringResource(R.string.batch_add_to_playlist),
                    secondaryIconRes = R.drawable.outline_playlist_add_24,
                    onSecondary = { showBatchPicker = true },
                )
            } else {
                PlayerCard(
                    backdrop = backdrop,
                    modifier = Modifier.windowInsetsPadding(NavigationBarDefaults.windowInsets)
                )
            }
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
                    batch = batch,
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
                )
            }
        }
    }

    if (showBatchPicker) {
        PlaylistPickerSheet(
            songs = batch.songs,
            onDismiss = {
                showBatchPicker = false
                batch.exit()
            },
        )
    }
}