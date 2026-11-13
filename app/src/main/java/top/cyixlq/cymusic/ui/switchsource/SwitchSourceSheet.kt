package top.cyixlq.cymusic.ui.switchsource

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.widget.PlatformTag
import top.cyixlq.cymusic.utils.Utils
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

/**
 * 换源弹窗（对标 lx-music 的 `MusicToggleModal`）。
 *
 * 结构：页签（可用平台）→ 该平台的匹配结果 → 底部固定「原曲 → 换成」对照 + 确认按钮。
 * 页签顺序就是匹配结果里平台的顺序，第一个平台默认选中并且默认选中它的第一首。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwitchSourceSheet(
    song: Song,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    playlistId: Long? = null,
) {
    val viewModel: SwitchSourceViewModel = viewModel(key = "switch:${song.platform.id}:${song.id}") {
        SwitchSourceViewModel(song, playlistId)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.switch_source),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
        )
        Text(
            text = stringResource(R.string.switch_source_subtitle, song.name, song.artist),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )

        when {
            state.loading -> Box(
                modifier = Modifier.fillMaxWidth().height(200.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        text = stringResource(R.string.switch_source_searching),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            state.error -> Box(
                modifier = Modifier.fillMaxWidth().height(200.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.switch_source_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { viewModel.load(refresh = true) }) {
                        Text(text = stringResource(R.string.home_retry))
                    }
                }
            }
            else -> {
                val selected = state.selected
                val platforms = state.groups.map { it.platform }
                if (platforms.isNotEmpty()) {
                    PrimaryScrollableTabRow(
                        selectedTabIndex = platforms.indexOf(selected).coerceAtLeast(0),
                        edgePadding = 16.dp,
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        platforms.forEach { platform ->
                            Tab(
                                selected = platform == selected,
                                onClick = { viewModel.selectPlatform(platform) },
                                text = { Text(text = stringResource(platformLabelId(platform))) },
                            )
                        }
                    }
                }

                val songs = state.groups.firstOrNull { it.platform == selected }?.songs.orEmpty()
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                    items(songs, key = { "${it.platform.id}:${it.id}" }) { candidate ->
                        SourceCandidateRow(
                            candidate = candidate,
                            picked = candidate.platform == state.picked?.platform &&
                                candidate.id == state.picked?.id,
                            onClick = { viewModel.pick(candidate) },
                        )
                    }
                }
            }
        }

        HorizontalDivider()
        SourceComparison(origin = song, picked = state.picked)
        Button(
            onClick = {
                viewModel.confirm { ok ->
                    if (ok) {
                        R.string.switch_source_done.getString().toastShort()
                        onDismiss()
                    } else {
                        R.string.switch_source_failed.getString().toastShort()
                    }
                }
            },
            enabled = state.picked != null,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(text = stringResource(R.string.switch_source_confirm))
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

/** 单条候选：歌名 + 平台标识 + 时长，选中打勾。 */
@Composable
private fun SourceCandidateRow(
    candidate: Song,
    picked: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = candidate.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PlatformTag(candidate.platform)
                Text(
                    text = buildString {
                        append(candidate.artist)
                        candidate.album?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = Utils.formatMusicTime(candidate.duration),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (picked) {
            Icon(
                painter = painterResource(R.drawable.ic_check_24),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * 底部对照：原曲 → 选中项。
 *
 * 用户最怕的是「换完之后放的其实不是同一首歌」，把两边并排放出来让他自己核对，
 * 时长尤其关键（不同版本靠它区分）。
 */
@Composable
private fun SourceComparison(origin: Song, picked: Song?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.switch_source_current),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = origin.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PlatformTag(origin.platform)
                Text(
                    text = Utils.formatMusicTime(origin.duration),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(text = "→", style = MaterialTheme.typography.titleMedium)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.switch_source_target),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = picked?.name ?: "—",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                picked?.let { target ->
                    PlatformTag(target.platform)
                    Text(
                        text = Utils.formatMusicTime(target.duration),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 平台名，用于页签；与设置页共用同一批字符串（项目里用了别名）。 */
@Composable
private fun platformLabelId(platform: Platform): Int = when (platform) {
    Platform.LOCAL -> R.string.local_music
    Platform.KW -> R.string.platform_kw
    Platform.KG -> R.string.platform_kg
    Platform.TX -> R.string.platform_tx
    Platform.WY -> R.string.platform_wy
    Platform.MG -> R.string.platform_mg
}
