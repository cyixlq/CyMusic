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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.baseline_clear_24
import top.cyixlq.cymusic.resources.clear_play_list
import top.cyixlq.cymusic.ui.LocalPlaybackUi

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayListSheet(
    isExpand: Boolean,
    onDismissRequest: () -> Unit
) {
    if (isExpand) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
        val playbackUi = LocalPlaybackUi.current
        val queueState by playbackUi.queueState.collectAsStateWithLifecycle()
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
                        onClick = { playbackUi.clearPlaylist() },
                        enabled = playList.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.baseline_clear_24),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = stringResource(Res.string.clear_play_list), fontSize = 12.sp)
                    }
                }
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(
                        count = playList.size,
                        key = { playList[it].key }
                    ) {
                        PlayListItem(
                            song = playList[it].song,
                            isActive = currentPlayInfo?.key == playList[it].key,
                            onItemClick = {
                                playbackUi.replaceSong(it)
                            },
                            onClearClick = {
                                playbackUi.removeSong(it)
                            }
                        )
                    }
                }
            }
        }
    }
}
