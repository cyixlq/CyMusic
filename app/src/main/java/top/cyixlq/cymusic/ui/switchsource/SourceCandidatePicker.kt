package top.cyixlq.cymusic.ui.switchsource

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.data.repository.SourceGroup
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.widget.PlatformTag
import top.cyixlq.cymusic.utils.Utils

/**
 * 换源候选的完整选择器：平台页签 → 该平台候选列表 → 底部「原曲 → 选中项」对照。
 *
 * 单曲换源弹窗与批量换源页的逐首挑选共用这一份实现。两处各写一套的话，
 * 「哪些候选算同一个版本」「时长怎么显示」这类细节迟早会漂移，
 * 而用户在同一首歌上看到的判定结果必须一致。
 *
 * 本组件**不写库**，只通过 [onPick] 把选择回传给调用方；
 * 页签选中状态也由调用方持有（[selectedPlatform]），因为批量页在切换行时要重置。
 */
@Composable
fun SourceCandidatePicker(
    origin: Song,
    groups: List<SourceGroup>,
    picked: Song?,
    selectedPlatform: Platform?,
    onSelectPlatform: (Platform) -> Unit,
    onPick: (Song) -> Unit,
    modifier: Modifier = Modifier,
    listMaxHeight: Dp = 260.dp,
) {
    val platforms = groups.map { it.platform }
    Column(modifier = modifier) {
        if (platforms.isNotEmpty()) {
            PrimaryScrollableTabRow(
                selectedTabIndex = platforms.indexOf(selectedPlatform).coerceAtLeast(0),
                edgePadding = 16.dp,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                platforms.forEach { platform ->
                    Tab(
                        selected = platform == selectedPlatform,
                        onClick = { onSelectPlatform(platform) },
                        text = { Text(text = stringResource(platformLabelId(platform))) },
                    )
                }
            }
        }
        val songs = groups.firstOrNull { it.platform == selectedPlatform }?.songs.orEmpty()
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = listMaxHeight)) {
            items(songs, key = { "${it.platform.id}:${it.id}" }) { candidate ->
                SourceCandidateRow(
                    candidate = candidate,
                    picked = candidate.platform == picked?.platform && candidate.id == picked.id,
                    onClick = { onPick(candidate) },
                )
            }
        }
        HorizontalDivider()
        SourceComparison(origin = origin, picked = picked)
    }
}

/** 单条候选：歌名 + 平台标识 + 歌手/专辑 + 时长，选中打勾。 */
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
            Text(
                text = origin.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            if (picked != null) {
                Text(
                    text = picked.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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
internal fun platformLabelId(platform: Platform): Int = when (platform) {
    Platform.LOCAL -> R.string.local_music
    Platform.KW -> R.string.platform_kw
    Platform.KG -> R.string.platform_kg
    Platform.TX -> R.string.platform_tx
    Platform.WY -> R.string.platform_wy
    Platform.MG -> R.string.platform_mg
}
