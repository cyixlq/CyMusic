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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.data.local.DownloadTaskEntity
import top.cyixlq.cymusic.data.repository.toSong
import top.cyixlq.cymusic.ui.widget.DeleteConfirmDialog
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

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
internal fun DownloadTaskList(
    tasks: List<DownloadTaskEntity>,
    onRetry: (DownloadTaskEntity) -> Unit,
    onDelete: (DownloadTaskEntity, deleteFile: Boolean) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    modifier: Modifier = Modifier,
) {
    // 待确认删除的任务；非空时弹确认框。
    var pendingDelete by remember { mutableStateOf<DownloadTaskEntity?>(null) }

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
                    R.string.download_deleted_from_device.getString().toastShort()
                } else {
                    R.string.download_removed.getString().toastShort()
                }
            },
        )
    }
}

@Composable
private fun DownloadTaskRow(
    task: DownloadTaskEntity,
    index: Int,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val isActive = task.status == DownloadStatus.QUEUED || task.status == DownloadStatus.RUNNING
    val song = remember(task) { task.toSong() }
    // 非 Composable 上下文（点击回调）里也要拿到同一份状态文案。
    val statusLabel = statusTextOf(task)
    Column(modifier = Modifier.fillMaxWidth()) {
        SongListItem(
            song = song,
            onClick = {
                // 只有已完成的任务带 localUri；播放层见到 localUri 会直接播本地文件，
                // 不再走插件解析。未完成的项提示状态而不是静默无响应。
                if (!song.localUri.isNullOrBlank()) {
                    PlaybackRepository.playSong(song)
                } else {
                    statusLabel.toastShort()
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
                        painter = painterResource(R.drawable.ic_check_24),
                        contentDescription = stringResource(R.string.download_done_mark),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    DownloadStatus.FAILED -> IconButton(onClick = onRetry, modifier = Modifier.size(36.dp)) {
                        Icon(
                            painter = painterResource(R.drawable.outline_repeat_24),
                            contentDescription = stringResource(R.string.retry),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    else -> Unit
                }
            },
            menuExtras = { dismiss ->
                DropdownMenuItem(
                    text = { Text(text = stringResource(R.string.delete)) },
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
private fun statusTextOf(task: DownloadTaskEntity): String = when (task.status) {
    DownloadStatus.QUEUED -> R.string.download_status_queued.getString()
    DownloadStatus.RUNNING -> R.string.download_status_running.getString(task.progress)
    DownloadStatus.DONE -> R.string.download_status_done.getString()
    else -> task.error?.takeIf { it.isNotBlank() } ?: R.string.download_status_failed.getString()
}
