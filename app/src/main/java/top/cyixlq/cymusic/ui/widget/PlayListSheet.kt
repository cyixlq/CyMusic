package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.cyixlq.cymusic.utils.MusicPlayerController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayListSheet(
    isExpand: Boolean,
    onDismissRequest: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val currentPlayInfo by MusicPlayerController.currentPlayInfo.collectAsStateWithLifecycle()
    val playList by MusicPlayerController.playlist.collectAsStateWithLifecycle()
    if (isExpand) {
        ModalBottomSheet(
            modifier = Modifier.fillMaxSize(),
            sheetState = sheetState,
            onDismissRequest = onDismissRequest
        ) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(
                    count = playList.size,
                    key = { playList[it].key }
                ) {
                    PlayListItem(
                        songInfo = playList[it].songInfo,
                        isActive = currentPlayInfo?.key == playList[it].key,
                        onItemClick = {
                            MusicPlayerController.replaceSong(it)
                        },
                        onClearClick = {
                            MusicPlayerController.removeSong(it)
                        }
                    )
                }
            }
        }
    }
}