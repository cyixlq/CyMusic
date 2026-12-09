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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import top.cyixlq.cymusic.resources.local_music_count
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
        // 不铺满屏幕宽度：与评论弹层一致，宽窗下内容居中、两侧留白。
        // 只给内容设上限，弹层本身仍跟随窗口（窄屏就是全宽，这符合预期）。
        ModalBottomSheet(
            sheetState = sheetState,
            onDismissRequest = onDismissRequest
        ) {
            Column(modifier = Modifier.fillMaxWidth().widthIn(max = SHEET_MAX_WIDTH).align(Alignment.CenterHorizontally)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 顶部左侧：队列歌曲数（需求 5）。
                    Text(
                        text = stringResource(Res.string.local_music_count, playList.size),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                        key = { playList[it].key },
                        contentType = { "queue_item" },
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

/** 宽窗下弹层内容的最大宽度：与列表类弹层一致，避免一行字横跨整屏。 */
private val SHEET_MAX_WIDTH = 560.dp
