package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.PlaylistSummary

/** 搜索页签：单曲 / 歌单。 */
@Composable
internal fun SearchTabRow(selected: SearchTab, onSelect: (SearchTab) -> Unit) {
    PrimaryTabRow(selectedTabIndex = selected.ordinal) {
        SearchTab.entries.forEach { tab ->
            Tab(
                selected = selected == tab,
                onClick = { onSelect(tab) },
                text = {
                    Text(
                        text = stringResource(
                            when (tab) {
                                SearchTab.SONG -> R.string.search_tab_song
                                SearchTab.PLAYLIST -> R.string.search_tab_playlist
                            },
                        ),
                    )
                },
            )
        }
    }
}

/**
 * 歌单搜索结果：与首页歌单页一致的三列网格（方图 + 两行标题）。
 *
 * 搜索页的批量操作只针对单曲，因此这里不接选择状态。
 */
@Composable
internal fun SearchPlaylistResults(
    modifier: Modifier = Modifier,
    loading: Boolean,
    playlists: List<PlaylistSummary>,
    hasError: Boolean,
    onOpenPlaylist: (PlaylistSummary) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
) {
    when {
        loading && playlists.isEmpty() -> Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }

        hasError || (playlists.isEmpty() && !loading) -> Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(if (hasError) R.string.search_error else R.string.no_result),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        else -> LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 8.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(playlists, key = { "${it.platform.id}:${it.id}" }) { playlist ->
                SearchPlaylistCard(
                    playlist = playlist,
                    onClick = { onOpenPlaylist(playlist) },
                )
            }
        }
    }
}

@Composable
private fun SearchPlaylistCard(playlist: PlaylistSummary, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = playlist.cover,
            placeholder = painterResource(R.drawable.ic_thumb_placeholder),
            error = painterResource(R.drawable.ic_thumb_placeholder),
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp)),
        )
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}
