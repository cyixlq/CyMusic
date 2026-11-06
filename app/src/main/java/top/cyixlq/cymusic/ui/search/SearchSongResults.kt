package top.cyixlq.cymusic.ui.search

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.widget.BatchSelectionState
import top.cyixlq.cymusic.ui.widget.RefreshSongList
import top.cyixlq.cymusic.ui.widget.SongCollectionActions
import top.cyixlq.cymusic.ui.widget.SongListItem

@Composable
internal fun SearchSongResults(
    modifier: Modifier = Modifier,
    isRefreshing: Boolean,
    songs: List<Song>,
    hasError: Boolean,
    onRefresh: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    batch: BatchSelectionState? = null,
) {
    RefreshSongList(
        modifier = modifier,
        isRefreshing = isRefreshing,
        songList = songs,
        onRefresh = onRefresh,
        contentPadding = contentPadding,
        actionsContent = { onPlayAll, onAddToPlaylist ->
            SongCollectionActions(
                onPlayAll = onPlayAll,
                onAddToPlaylist = onAddToPlaylist
            )
        },
        songContent = { song, index, onClick ->
            val selectionMode = batch?.isActive == true
            SongListItem(
                song = song,
                onClick = {
                    if (batch != null && selectionMode) batch.toggle(song) else onClick()
                },
                selectionMode = selectionMode,
                selected = batch?.isSelected(song) == true,
                index = index,
            )
        },
        content = {
            if (hasError || songs.isEmpty()) {
                SearchEmptyMessage(hasError = hasError)
            }
        }
    )
}

@Composable
private fun BoxScope.SearchEmptyMessage(hasError: Boolean) {
    Text(
        text = stringResource(if (hasError) R.string.search_error else R.string.no_result),
        modifier = Modifier.align(Alignment.Center)
    )
}
