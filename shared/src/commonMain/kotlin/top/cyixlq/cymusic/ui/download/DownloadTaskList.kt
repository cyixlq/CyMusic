package top.cyixlq.cymusic.ui.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.data.DownloadTask
import top.cyixlq.cymusic.data.toSong
import top.cyixlq.cymusic.ui.widget.DeleteConfirmDialog
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.res.uiString
import top.cyixlq.cymusic.ui.res.uiIcon
import top.cyixlq.cymusic.ui.LocalToaster

/**
 * 下载任务列表。
 *
 * 每首歌一行：歌名与歌手、状态（排队/进度/已完成/失败原因）。
 * 下载中的显示进度条，失败的提供重试。
 *
 * 删除入口统一为一个「删除」菜单项：确认框里勾选「同时删除本地文件」才动文件，
 * 不勾选只清掉列表记录。原先的「删除记录」「从设备删除」两个菜单项已合并。
 */
@Composable
fun DownloadTaskList(
    tasks: List<DownloadTask>,
    onRetry: (DownloadTask) -> Unit,
    onDelete: (DownloadTask, deleteFile: Boolean) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    modifier: Modifier = Modifier,
) {
    val toaster = LocalToaster.current
    // 待确认删除的任务；非空时弹确认框。
    var pendingDelete by remember { mutableStateOf<DownloadTask?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(tasks, key = { _, it -> "${it.platform}:${it.songId}:${it.quality}" }) { index, task ->
            DownloadTaskRow(
                task = task,
                index = index + 1,
                onRetry = { onRetry(task) },
                onDelete = { pendingDelete = task },
            )
        }
    }

    pendingDelete?.let { target ->
        DeleteConfirmDialog(
            // 只有已完成的下载才有文件可删；排队/下载中的只剩记录。
            canDeleteFile = target.status == DownloadStatus.DONE && !target.mediaUri.isNullOrBlank(),
            onDismiss = { pendingDelete = null },
            onConfirm = { deleteFile ->
                pendingDelete = null
                onDelete(target, deleteFile)
                if (deleteFile) {
                    toaster.showResource("download_deleted_from_device")
                } else {
                    toaster.showResource("download_removed")
                }
            },
        )
    }
}

@Composable
private fun DownloadTaskRow(
    task: DownloadTask,
    index: Int,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val playbackUi = LocalPlaybackUi.current
    val toaster = LocalToaster.current
    val isActive = task.status == DownloadStatus.QUEUED || task.status == DownloadStatus.RUNNING
    val song = remember(task) { task.toSong() }
    // 非 Composable 上下文（点击回调）里也要拿到同一份状态文案，所以提前求值。
    val statusLabel = statusTextOf(task)
    Column(modifier = Modifier.fillMaxWidth()) {
        SongListItem(
            song = song,
            onClick = {
                // 只有已完成的任务带 localUri；播放层见到 localUri 会直接播本地文件，
                // 不再走插件解析。未完成的项提示状态而不是静默无响应。
                if (!song.localUri.isNullOrBlank()) {
                    playbackUi.playSong(song)
                } else {
                    toaster.show(statusLabel)
                }
            },
            showArtist = true,
            showDownload = false,
            index = index,
            subtitle = if (task.status == DownloadStatus.DONE) null else statusLabel,
            subtitleColor = if (task.status == DownloadStatus.FAILED) {
                MaterialTheme.colorScheme.error
            } else {
                Color.Unspecified
            },
            trailing = {
                when (task.status) {
                    DownloadStatus.DONE -> Icon(
                        painter = uiIcon("ic_check_24"),
                        contentDescription = uiString("download_done_mark"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    DownloadStatus.FAILED -> IconButton(onClick = onRetry, modifier = Modifier.size(36.dp)) {
                        Icon(
                            painter = uiIcon("outline_repeat_24"),
                            contentDescription = uiString("retry"),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    else -> Unit
                }
            },
            menuExtras = { dismiss ->
                DropdownMenuItem(
                    text = { Text(text = uiString("delete")) },
                    onClick = {
                        dismiss()
                        onDelete()
                    },
                )
            },
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        if (isActive) {
            LinearProgressIndicator(
                progress = { (task.progress.coerceIn(0, 100)) / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
            )
        }
    }
}

/** 状态文案（非 Composable，点击回调与行内展示共用）。 */
@Composable
private fun statusTextOf(task: DownloadTask): String = when (task.status) {
    DownloadStatus.QUEUED -> uiString("download_status_queued")
    DownloadStatus.RUNNING -> uiString("download_status_running", task.progress)
    DownloadStatus.DONE -> uiString("download_status_done")
    else -> task.error?.takeIf { it.isNotBlank() } ?: uiString("download_status_failed")
}
