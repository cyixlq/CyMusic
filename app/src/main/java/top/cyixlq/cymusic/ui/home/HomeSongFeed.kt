package top.cyixlq.cymusic.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.SongInfo
import top.cyixlq.cymusic.model.network.ResponseError
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.ui.widget.RefreshSongList
import top.cyixlq.cymusic.ui.widget.SongCollectionActions
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.widget.SongOverflowMenu

@Composable
fun HomeSongFeed(
    modifier: Modifier = Modifier,
    songs: List<SongInfo>,
    isLoading: Boolean,
    error: Throwable?,
    onRefresh: () -> Unit,
    contentPadding: PaddingValues = PaddingValues()
) {
    val fallbackErrorMessage = stringResource(R.string.home_load_failed)
    val errorMessage = error?.let {
        (it as? ResponseError)?.msg?.takeIf(String::isNotBlank)
            ?: it.localizedMessage?.takeIf(String::isNotBlank)
            ?: fallbackErrorMessage
    }

    RefreshSongList(
        modifier = modifier,
        isRefreshing = isLoading && songs.isNotEmpty(),
        songList = songs,
        onRefresh = onRefresh,
        contentPadding = contentPadding,
        headerContent = {
            if (errorMessage != null && songs.isNotEmpty()) {
                RefreshErrorNotice(errorMessage = errorMessage, onRetry = onRefresh)
            }
        },
        actionsContent = { onPlayAll, onAddToPlaylist ->
            SongCollectionActions(
                onPlayAll = onPlayAll,
                onAddToPlaylist = onAddToPlaylist
            )
        },
        featuredContent = { song ->
            FeaturedSongCard(song = song) {
                PlaybackRepository.playSong(song)
            }
        },
        songContent = { song, onClick ->
            SongListItem(song = song, onClick = onClick)
        },
        emptyContent = {
            EmptySongState(
                isLoading = isLoading,
                errorMessage = errorMessage,
                onRetry = onRefresh
            )
        }
    )
}


@Composable
private fun FeaturedSongCard(
    song: SongInfo,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp),
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Black),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(228.dp)
        ) {
            AsyncImage(
                model = song.pic,
                placeholder = painterResource(R.drawable.ic_thumb_placeholder),
                error = painterResource(R.drawable.ic_thumb_placeholder),
                contentDescription = stringResource(R.string.song_cover),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.84f))
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 20.dp, end = 76.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = song.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.artist,
                    color = Color.White.copy(alpha = 0.82f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SongOverflowMenu(
                song = song,
                onPlay = onClick,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
            )
        }
    }
}



@Composable
private fun EmptySongState(
    isLoading: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 240.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            when {
                isLoading -> CircularProgressIndicator(modifier = Modifier.size(32.dp))
                errorMessage != null -> Text(
                    text = errorMessage,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge
                )
                else -> Text(
                    text = stringResource(R.string.home_no_songs),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge
                )
            }
            if (isLoading) {
                Text(
                    text = stringResource(R.string.home_loading_songs),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                TextButton(onClick = onRetry) {
                    Text(text = stringResource(R.string.home_retry))
                }
            }
        }
    }
}

@Composable
private fun RefreshErrorNotice(
    errorMessage: String,
    onRetry: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = errorMessage,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = onRetry) {
                Text(text = stringResource(R.string.home_retry))
            }
        }
    }
}
