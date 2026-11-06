package top.cyixlq.cymusic.ui.widget

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.download.DownloadScheduler
import top.cyixlq.cymusic.model.bean.Song

/**
 * 批量选择状态（需求 4）。
 *
 * 以 `平台:ID` 为键，跨列表项稳定；[toggle] 在普通点击与勾选之间切换语义。
 */
class BatchSelectionState {
    private val selected = mutableStateMapOf<String, Song>()

    var isActive by mutableStateOf(false)
        private set

    val count: Int get() = selected.size
    val songs: List<Song> get() = selected.values.toList()

    fun keyOf(song: Song): String = "${song.platform.id}:${song.id}"

    fun isSelected(song: Song): Boolean = selected.containsKey(keyOf(song))

    /** 进入批量模式（不预选任何项）。 */
    fun enter() {
        isActive = true
    }

    /** 退出并清空选择。 */
    fun exit() {
        isActive = false
        selected.clear()
    }

    fun toggle(song: Song) {
        val key = keyOf(song)
        if (selected.containsKey(key)) selected.remove(key) else selected[key] = song
    }

    fun selectAll(songs: List<Song>) {
        songs.forEach { selected[keyOf(it)] = it }
    }

    fun clear() = selected.clear()
}

/**
 * 批量下载：按设置里的“批量下载优先音质”入队，允许逐级降级（技术方案 9.x）。
 */
suspend fun enqueueBatchDownload(context: Context, songs: List<Song>) {
    val quality = SettingsStore(PreferenceStringStore).batchQuality()
    songs.forEach {
        DownloadScheduler.enqueue(context.applicationContext, it, quality, allowDowngrade = true)
    }
}

/** 批量模式关闭时不占底部空间；开启时才替换迷你播放器。 */
fun batchBarOrNull(active: Boolean, content: @Composable () -> Unit): (@Composable () -> Unit)? =
    if (active) content else null

/**
 * 底部批量操作条（需求 4）。
 *
 * [secondaryLabel] 为次操作文案：普通列表是“添加到歌单”，歌单详情是“从歌单移除”。
 */
@Composable
fun BatchActionBar(
    count: Int,
    /** 当前列表可选总数，用于全选与「已全选」判断。 */
    total: Int,
    onExit: () -> Unit,
    onSelectAll: () -> Unit,
    onSelectNone: () -> Unit,
    onDownload: () -> Unit,
    secondaryLabel: String,
    @DrawableRes secondaryIconRes: Int,
    onSecondary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 背景铺到屏幕底部（含导航栏区域），只给内容留出导航栏高度，
    // 否则导航栏下方会露出一条页面底色，看起来像被截断。
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 3.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(onClick = onExit) {
                Icon(
                    painter = painterResource(R.drawable.baseline_clear_24),
                    contentDescription = stringResource(R.string.cancel),
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = stringResource(R.string.batch_selected_count, count),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 4.dp),
            )
            // 全选/取消全选：已选满时再次点击可一次性取消。
            val allSelected = total > 0 && count >= total
            IconButton(
                onClick = { if (allSelected) onSelectNone() else onSelectAll() },
                enabled = total > 0,
            ) {
                Icon(
                    painter = painterResource(
                        if (allSelected) R.drawable.baseline_check_circle_24 else R.drawable.outline_check_circle_24,
                    ),
                    contentDescription = stringResource(
                        if (allSelected) R.string.batch_select_none else R.string.batch_select_all,
                    ),
                )
            }
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = onSecondary, enabled = count > 0) {
                    Icon(
                        painter = painterResource(secondaryIconRes),
                        contentDescription = secondaryLabel,
                    )
                }
                IconButton(onClick = onDownload, enabled = count > 0) {
                    Icon(
                        painter = painterResource(R.drawable.baseline_download_24),
                        contentDescription = stringResource(R.string.batch_download),
                    )
                }
            }
        }
    }
}
