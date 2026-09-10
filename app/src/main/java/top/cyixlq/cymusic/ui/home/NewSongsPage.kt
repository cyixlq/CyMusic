package top.cyixlq.cymusic.ui.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.cyixlq.cymusic.ui.widget.RefreshSongList

@Composable
fun NewSongsPage(
    modifier: Modifier = Modifier,
    homeViewModel: HomeViewModel
) {
    val isRefreshing by homeViewModel.isLoading.collectAsStateWithLifecycle()
    val newSongs by homeViewModel.newSongs.collectAsStateWithLifecycle()
    RefreshSongList(
        modifier = modifier.fillMaxSize().padding(horizontal = 12.dp),
        isRefreshing = isRefreshing,
        songList = newSongs,
        onRefresh = { homeViewModel.getNewSongs(isRefresh = true) },
    )
}