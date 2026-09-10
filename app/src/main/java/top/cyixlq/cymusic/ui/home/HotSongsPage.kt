package top.cyixlq.cymusic.ui.home

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.cyixlq.cymusic.ui.widget.RefreshSongList

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HotSongsPage(
    modifier: Modifier = Modifier,
    homeViewModel: HomeViewModel
) {
    val isRefreshing by homeViewModel.isLoading.collectAsStateWithLifecycle()
    val hotSongs by homeViewModel.hotSongs.collectAsStateWithLifecycle()
    RefreshSongList(
        modifier = modifier.fillMaxSize().padding(horizontal = 12.dp),
        isRefreshing = isRefreshing,
        songList = hotSongs,
        onRefresh = { homeViewModel.getHotSongs(isRefresh = true) },
    )
}