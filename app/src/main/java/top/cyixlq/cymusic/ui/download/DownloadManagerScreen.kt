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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.data.local.DownloadTaskEntity
import top.cyixlq.cymusic.data.repository.toSong
import top.cyixlq.cymusic.ui.mylist.LocalStateMessage
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.PlayerScaffold
import top.cyixlq.cymusic.ui.widget.SongListItem
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

/**
 * 下载管理（需求 3）。
 *
 * 每首歌一行：封面、歌名与歌手、状态（排队/进度/已完成/失败原因）。
 * 下载中的显示进度条，失败的提供重试，任意项可删除记录。
 */
@Composable
fun DownloadManagerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val appContext = context.applicationContext
    val viewModel: DownloadManagerViewModel = viewModel { DownloadManagerViewModel(appContext) }
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()

    PlayerScaffold(
        modifier = modifier,
        toolbar = {
            AppToolBar(
                title = stringResource(R.string.download_list),
                onBack = onBack,
            )
        },
    ) { contentPadding ->
        when {
            tasks.isNullOrEmpty() -> LocalStateMessage(
                text = stringResource(R.string.download_empty),
                iconRes = R.drawable.baseline_download_24,
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    top = 8.dp,
                    // 用 scaffold 给出的底部预留（播放器 + 导航栏），
                    // 自己写常量会漏掉导航栏高度，最后一项被播放器压住。
                    bottom = contentPadding.calculateBottomPadding() + 8.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(tasks.orEmpty(), key = { _, it -> "${it.platform}:${it.songId}:${it.quality}" }) { index, task ->
                    DownloadTaskRow(
                        task = task,
                        index = index + 1,
                        onRetry = { viewModel.retry(task) },
                        onDelete = {
                            viewModel.delete(task)
                            R.string.download_removed.getString().toastShort()
                        },
                        onDeleteFromDevice = {
                            viewModel.deleteFromDevice(task) { removed ->
                                val msg = if (removed) R.string.download_deleted_from_device else R.string.download_delete_from_device_failed
                                msg.getString().toastShort()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadTaskRow(
    task: DownloadTaskEntity,
    index: Int,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onDeleteFromDevice: () -> Unit,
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
                if (task.status == DownloadStatus.DONE) {
                    DropdownMenuItem(
                        text = { Text(text = stringResource(R.string.delete_from_device)) },
                        onClick = {
                            dismiss()
                            onDeleteFromDevice()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(text = stringResource(R.string.delete_record)) },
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
