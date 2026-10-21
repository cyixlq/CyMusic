package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.SongInfo
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.utils.Utils
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

@Composable
fun SongCollectionActions(
    onPlayAll: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = onPlayAll,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_play_circle_fill),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.play_all), maxLines = 1)
        }
        OutlinedButton(
            onClick = onAddToPlaylist,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) {
            Icon(
                painter = painterResource(R.drawable.outline_playlist_add_24),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.add_to_play_list),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SongListItem(
    song: SongInfo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AsyncImage(
                model = song.pic,
                placeholder = painterResource(R.drawable.ic_thumb_placeholder),
                error = painterResource(R.drawable.ic_thumb_placeholder),
                contentDescription = stringResource(R.string.song_cover),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(62.dp)
                    .clip(RoundedCornerShape(14.dp))
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = song.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SongOverflowMenu(
                song = song,
                onPlay = onClick,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun SongOverflowMenu(
    song: SongInfo,
    onPlay: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier
) {
    var isMenuExpanded by remember(song.rid) { mutableStateOf(false) }
    val downloadItems = remember(song.downurl) { song.getDownloadItem() }
    val flacUrl = downloadItems.firstOrNull { it.first.contains("FLAC", ignoreCase = true) }
        ?.second?.takeIf { it.isNotBlank() }
    val mp3Url = downloadItems.firstOrNull { it.first.contains("MP3", ignoreCase = true) }
        ?.second?.takeIf { it.isNotBlank() }

    Box(modifier = modifier) {
        IconButton(onClick = { isMenuExpanded = true }) {
            Icon(
                painter = painterResource(R.drawable.baseline_more_vert_24),
                contentDescription = stringResource(R.string.more_options_for_song, song.name),
                tint = tint
            )
        }
        DropdownMenu(
            expanded = isMenuExpanded,
            onDismissRequest = { isMenuExpanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.play)) },
                onClick = {
                    isMenuExpanded = false
                    onPlay()
                }
            )
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.add_to_play_list)) },
                onClick = {
                    isMenuExpanded = false
                    PlaybackRepository.addSongs(listOf(song))
                    R.string.added_to_play_list.getString().toastShort()
                }
            )
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.play_next)) },
                onClick = {
                    isMenuExpanded = false
                    PlaybackRepository.playNext(song)
                    R.string.added_to_next.getString().toastShort()
                }
            )
            flacUrl?.let { url ->
                DropdownMenuItem(
                    text = { Text(text = stringResource(R.string.download_flac)) },
                    onClick = {
                        isMenuExpanded = false
                        Utils.startBrowserUrl(url)
                    }
                )
            }
            mp3Url?.let { url ->
                DropdownMenuItem(
                    text = { Text(text = stringResource(R.string.download_mp3)) },
                    onClick = {
                        isMenuExpanded = false
                        Utils.startBrowserUrl(url)
                    }
                )
            }
        }
    }
}
