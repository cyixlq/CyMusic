package top.cyixlq.cymusic.ui.search

import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.navgation.LocalNavController
import top.cyixlq.cymusic.ui.widget.PlayerCard
import top.cyixlq.cymusic.ui.widget.RefreshSongList

@OptIn(ExperimentalMaterial3Api::class, ExperimentalCoroutinesApi::class)
@Composable
fun SearchScreen() {
    val searchViewModel = viewModel(SearchViewModel::class.java)

    var searchQuery by remember { mutableStateOf("") } // 搜索输入状态

    val isRefreshing by searchViewModel.isLoading.collectAsStateWithLifecycle()
    val searchResult by searchViewModel.searchResult.collectAsStateWithLifecycle()
    val error by searchViewModel.error.collectAsStateWithLifecycle()

    val keyboardController = LocalSoftwareKeyboardController.current

    Scaffold(
        modifier = Modifier.fillMaxWidth(),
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
                }
            )
        },
        bottomBar = {
            PlayerCard(modifier = Modifier.windowInsetsPadding(NavigationBarDefaults.windowInsets))
        }
    ) { innerPadding ->
        RefreshSongList(
            modifier = Modifier.fillMaxSize().padding(
                top = innerPadding.calculateTopPadding(),
                bottom = innerPadding.calculateBottomPadding(),
                start = innerPadding.calculateLeftPadding(LayoutDirection.Ltr) + 12.dp,
                end = innerPadding.calculateRightPadding(LayoutDirection.Ltr) + 12.dp
            ),
            isRefreshing = isRefreshing,
            songList = searchResult,
            onRefresh = {
                searchViewModel.searchSong()
            }
        ) {
            if (error != null || searchResult.isEmpty()) {
                Text(
                    text = stringResource(if (error != null) R.string.search_error else R.string.no_result),
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
    }
}