package top.cyixlq.cymusic.ui.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun HotSongsPage(
    modifier: Modifier = Modifier,
    homeViewModel: HomeViewModel,
    contentPadding: PaddingValues = PaddingValues()
) {
    val isLoading by homeViewModel.isHotSongsLoading.collectAsStateWithLifecycle()
    val error by homeViewModel.hotSongsError.collectAsStateWithLifecycle()
    val hotSongs by homeViewModel.hotSongs.collectAsStateWithLifecycle()

    HomeSongFeed(
        modifier = modifier.fillMaxSize().padding(horizontal = 12.dp),
        songs = hotSongs,
        isLoading = isLoading,
        error = error,
        onRefresh = { homeViewModel.getHotSongs(isRefresh = true) },
        contentPadding = contentPadding
    )
}