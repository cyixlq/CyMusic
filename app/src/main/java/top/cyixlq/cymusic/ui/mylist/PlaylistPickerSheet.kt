package top.cyixlq.cymusic.ui.mylist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.data.repository.LocalPlaylist
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistPickerSheet(
    songs: List<Song>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlaylistPickerViewModel = viewModel(key = "picker:" + songs.joinToString { "${it.platform.id}:${it.id}" }) {
        PlaylistPickerViewModel(songs)
    },
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val membership by viewModel.membership.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var newName by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.batch_add_to_playlist),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                singleLine = true,
                label = { Text(text = stringResource(R.string.playlist_name_hint)) },
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    viewModel.createAndAdd(newName) { added ->
                        R.string.batch_add_to_playlist.getString().toastShort()
                        if (added == 0) R.string.already_in_playlist.getString().toastShort()
                        onDismiss()
                    }
                },
                enabled = newName.trim().isNotEmpty(),
            ) {
                Text(text = stringResource(R.string.new_playlist))
            }
        }

        val rows = playlists.orEmpty()
        if (rows.isEmpty()) {
            Text(
                text = stringResource(R.string.no_playlist),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                items(rows, key = { it.id }) { playlist ->
                    PlaylistPickerRow(
                        playlist = playlist,
                        checked = playlist.id in membership,
                        onClick = {
                            if (playlist.id in membership) {
                                R.string.already_in_playlist.getString().toastShort()
                            } else {
                                viewModel.addTo(playlist.id) { added ->
                                    if (added > 0) {
                                        R.string.batch_add_to_playlist.getString().toastShort()
                                        onDismiss()
                                    } else {
                                        R.string.already_in_playlist.getString().toastShort()
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun PlaylistPickerRow(playlist: LocalPlaylist, checked: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(
            model = playlist.cover,
            placeholder = painterResource(R.drawable.ic_thumb_placeholder),
            error = painterResource(R.drawable.ic_thumb_placeholder),
            contentDescription = null,
            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.playlist_song_count, playlist.songCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (checked) {
            Icon(
                painter = painterResource(R.drawable.ic_check_24),
                contentDescription = stringResource(R.string.already_in_playlist),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
