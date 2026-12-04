package top.cyixlq.cymusic.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.desktop.playback.DesktopPlaybackHost
import top.cyixlq.cymusic.playback.PlaybackCoordinator
import top.cyixlq.cymusic.playback.PlaybackState
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.next
import top.cyixlq.cymusic.resources.outline_queue_music_24
import top.cyixlq.cymusic.resources.play_list
import top.cyixlq.cymusic.resources.previous
import top.cyixlq.cymusic.ui.widget.PlayListSheet
import top.cyixlq.cymusic.ui.widget.PlayModeToggleButton

/**
 * 桌面端常驻播放栏。
 *
 * 只做最小可用：当前曲目、播放/暂停、可拖动进度条、播放模式。
 * 播放状态一律从 [PlaybackCoordinator.state] 读——不在这里维护副本，
 * 否则「一首放完自动下一首」「点歌插队」这类由引擎回调驱动的变化就同步不过来。
 *
 * 进度条的拖动状态是本组件**唯一**的本地状态：拖动过程中必须显示手指的位置，
 * 而不是播放器每 500ms 报回来的旧位置，否则滑块会被反复拽回去。
 */
@Composable
fun DesktopPlayerBar(
    host: DesktopPlaybackHost,
    modifier: Modifier = Modifier,
    /** 点击曲目信息时的动作（打开播放页）；默认无操作，便于测试直接渲染。 */
    onOpenPlayer: () -> Unit = {},
) {
    val state by host.coordinator.state.collectAsState()
    val startupError by host.startupError.collectAsState()

    // 拖动中的位置；null 表示没在拖，显示播放器上报的 position。
    var draggingPosition by remember { mutableStateOf<Float?>(null) }
    var showPlaylist by remember { mutableStateOf(false) }

    val duration = state.duration.coerceAtLeast(0L)

    Surface(modifier = modifier.fillMaxWidth(), tonalElevation = 3.dp) {
        Column {
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 上一首 / 播放暂停 / 下一首：与手机端「全部操作可见」的目标一致。
                IconButton(
                    onClick = host.coordinator::skipToPrevious,
                    enabled = state.currentPlayInfo != null,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.previous),
                        contentDescription = stringResource(Res.string.previous),
                    )
                }
                PlayPauseButton(state = state, onClick = host.coordinator::togglePlayState)
                IconButton(
                    onClick = host.coordinator::skipToNext,
                    enabled = state.currentPlayInfo != null,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.next),
                        contentDescription = stringResource(Res.string.next),
                    )
                }

                // 点曲目信息进播放页（手机端点迷你播放卡片也是这个行为）。
                // 用回调而不是直接读 LocalNavController：`desktop` 模块没有
                // navigation3 的编译期依赖，编译期拿不到 NavBackStack 类型。
                CurrentTrackInfo(
                    state = state,
                    startupError = startupError,
                    modifier = Modifier
                        .widthIn(min = 160.dp, max = 280.dp)
                        .clickable(enabled = state.currentPlayInfo != null, onClick = onOpenPlayer),
                )

                Text(formatTime(draggingPosition?.toLong() ?: state.position), style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = when {
                        duration <= 0L -> 0f
                        draggingPosition != null -> draggingPosition!!.coerceIn(0f, duration.toFloat())
                        else -> state.position.coerceIn(0L, duration).toFloat()
                    },
                    onValueChange = { draggingPosition = it },
                    onValueChangeFinished = {
                        draggingPosition?.let { host.coordinator.seekTo(it.toLong()) }
                        draggingPosition = null
                    },
                    enabled = duration > 0L,
                    valueRange = 0f..duration.toFloat().coerceAtLeast(1f),
                    modifier = Modifier.weight(1f),
                )
                Text(formatTime(duration), style = MaterialTheme.typography.bodySmall)

                PlayModeToggleButton(
                    mode = state.playMode,
                    onClick = host.coordinator::togglePlaybackMode,
                )
                // 播放列表入口：复用共享的 PlayListSheet（ModalBottomSheet），
                // 与手机端迷你播放卡片的「歌单」按钮是同一个面板。
                IconButton(
                    onClick = { showPlaylist = true },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.outline_queue_music_24),
                        contentDescription = stringResource(Res.string.play_list),
                    )
                }
                PlayListSheet(
                    isExpand = showPlaylist,
                    onDismissRequest = { showPlaylist = false },
                )
            }
            state.errorMessage?.takeIf { it.isNotBlank() }?.let { message ->
                // 错误提示放在播放栏里而不是弹窗：桌面端的失败（解析超时、地址失效）
                // 往往是持续性的，弹一次就消失反而让人不知道刚才发生了什么。
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
                )
            } ?: Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PlayPauseButton(state: PlaybackState, onClick: () -> Unit) {
    // 用文字按钮而不是图标：文字能直接表达「继续」这个第三种状态
    // （播放中 / 无歌 / 暂停后继续），单个播放图标表达不了。
    // 图标本身是有的：`Res.drawable.ic_pause_circle_fill` / `ic_play_circle_fill`。
    val label = when {
        state.isPlaying -> "暂停"
        state.currentPlayInfo == null -> "播放"
        else -> "继续"
    }
    Button(onClick = onClick, enabled = state.currentPlayInfo != null) {
        Text(label)
    }
}

@Composable
private fun CurrentTrackInfo(
    state: PlaybackState,
    startupError: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        val current = state.currentPlayInfo
        when {
            startupError != null -> Text(
                text = startupError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            current != null -> {
                Text(
                    text = current.song.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = current.song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            else -> Text(
                text = "未在播放",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 毫秒 → `mm:ss`；未知时长（0）显示 `--:--`，避免进度条右侧出现一个误导性的 00:00。 */
private fun formatTime(millis: Long): String {
    if (millis <= 0L) return "--:--"
    val totalSeconds = millis / 1000
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
