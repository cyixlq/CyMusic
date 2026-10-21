package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.utils.PlaybackRepository

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayListSheet(
    isExpand: Boolean,
    onDismissRequest: () -> Unit
) {
    if (isExpand) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
        val queueState by PlaybackRepository.queueState.collectAsStateWithLifecycle()
        val currentPlayInfo = queueState.currentPlayInfo
        val playList = queueState.playlist
        ModalBottomSheet(
            modifier = Modifier.fillMaxSize(),
            sheetState = sheetState,
            onDismissRequest = onDismissRequest
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { PlaybackRepository.clearPlaylist() },
                        enabled = playList.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.baseline_clear_24),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = stringResource(R.string.clear_play_list), fontSize = 12.sp)
                    }
                }
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(
                        count = playList.size,
                        key = { playList[it].key }
                    ) {
                        PlayListItem(
                            songInfo = playList[it].songInfo,
                            isActive = currentPlayInfo?.key == playList[it].key,
                            onItemClick = {
                                PlaybackRepository.replaceSong(it)
                            },
                            onClearClick = {
                                PlaybackRepository.removeSong(it)
                            }
                        )
                    }
                }
            }
        }
    }
}