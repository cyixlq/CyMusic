package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

@Composable
fun SongCollectionActions(
    onPlayAll: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = onPlayAll,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_play_circle_fill),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.play_all), maxLines = 1)
        }
        OutlinedButton(
            onClick = onAddToPlaylist,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) {
            Icon(
                painter = painterResource(R.drawable.outline_playlist_add_24),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.add_to_play_list),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SongListItem(
    song: Song,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 批量模式下显示勾选框（需求 4）。 */
    selectionMode: Boolean = false,
    selected: Boolean = false,
    /** 自建歌单内传入，菜单末尾追加「从此歌单移除」。 */
    onRemoveFromPlaylist: (() -> Unit)? = null,
    /** 下载列表等不需要歌手的场景传 false。 */
    showArtist: Boolean = true,
    /** 歌名下方标签行右侧的补充文字（如下载状态），为空时不显示。 */
    subtitle: String? = null,
    subtitleColor: Color = Color.Unspecified,
    /** 菜单按钮左侧的操作（如完成标识、重试），与菜单一起位于右侧。 */
    trailing: (@Composable () -> Unit)? = null,
    /** 菜单末尾追加的操作，参数为关闭菜单的回调。 */
    menuExtras: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
    /** 榜单等需要排名的场景传入，显示在最左侧。 */
    index: Int? = null,
    /** 已在下载列表中的歌曲不需要再显示下载入口。 */
    showDownload: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onClick() },
            )
        }
        if (index != null) {
            Text(
                text = index.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(40.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = song.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PlatformTag(song.platform)
                if (showArtist) {
                    Text(
                        text = song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                subtitle?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (subtitleColor == Color.Unspecified) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            subtitleColor
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
        }
        if (!selectionMode) {
            trailing?.invoke()
            SongOverflowMenu(
                song = song,
                onPlay = onClick,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                onRemoveFromPlaylist = onRemoveFromPlaylist,
                menuExtras = menuExtras,
                showDownload = showDownload,
            )
        }
    }
}

@Composable
private fun PlatformTag(platform: Platform) {
    val textColor = platformTagColor(platform)
    Text(
        text = platformTagLabel(platform),
        style = MaterialTheme.typography.labelSmall,
        color = textColor,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(lightenTowardWhite(lightenTowardWhite(textColor)))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

private fun platformTagColor(platform: Platform): Color = when (platform) {
    Platform.KW -> Color(0xFFFFF01C)
    Platform.KG -> Color(0xFF005EF6)
    Platform.TX -> Color(0xFF31C27C)
    Platform.WY -> Color(0xFFE31F00)
    Platform.MG -> Color(0xFFFF2667)
}

private fun platformTagLabel(platform: Platform): String = when (platform) {
    Platform.KW -> "kw"
    Platform.KG -> "kg"
    Platform.TX -> "tx"
    Platform.WY -> "wy"
    Platform.MG -> "mg"
}

/** 每次向白色淡化三分之一，即每个通道 `c + (1 - c) / 3`；标签背景连续调用两次。 */
private fun lightenTowardWhite(color: Color): Color = Color(
    red = color.red + (1f - color.red) / 3f,
    green = color.green + (1f - color.green) / 3f,
    blue = color.blue + (1f - color.blue) / 3f,
    alpha = 1f,
)

@Composable
fun SongOverflowMenu(
    song: Song,
    onPlay: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    menuExtras: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
    /** 已在下载列表中的歌曲不需要再显示下载入口。 */
    showDownload: Boolean = true,
) {
    var isMenuExpanded by remember(song.platform, song.id) { mutableStateOf(false) }
    var showPicker by remember(song.platform, song.id) { mutableStateOf(false) }
    var showDownloadSheet by remember(song.platform, song.id) { mutableStateOf(false) }

    Box(modifier = modifier) {
        IconButton(onClick = { isMenuExpanded = true }) {
            Icon(
                painter = painterResource(R.drawable.baseline_more_vert_24),
                contentDescription = stringResource(R.string.more_options_for_song, song.name),
                tint = tint
            )
        }
        DropdownMenu(
            expanded = isMenuExpanded,
            onDismissRequest = { isMenuExpanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.play)) },
                onClick = {
                    isMenuExpanded = false
                    onPlay()
                }
            )
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.play_next)) },
                onClick = {
                    isMenuExpanded = false
                    PlaybackRepository.playNext(song)
                    R.string.added_to_next.getString().toastShort()
                }
            )
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.add_to_queue)) },
                onClick = {
                    isMenuExpanded = false
                    PlaybackRepository.addSongs(listOf(song))
                    R.string.added_to_play_list.getString().toastShort()
                }
            )
            DropdownMenuItem(
                text = { Text(text = stringResource(R.string.favorite_to_playlist)) },
                onClick = {
                    isMenuExpanded = false
                    showPicker = true
                }
            )
            if (showDownload) {
                DropdownMenuItem(
                    text = { Text(text = stringResource(R.string.download)) },
                    onClick = {
                        isMenuExpanded = false
                        showDownloadSheet = true
                    }
                )
            }
            if (onRemoveFromPlaylist != null) {
                DropdownMenuItem(
                    text = { Text(text = stringResource(R.string.remove_from_playlist)) },
                    onClick = {
                        isMenuExpanded = false
                        onRemoveFromPlaylist()
                    }
                )
            }
            menuExtras?.invoke { isMenuExpanded = false }
        }
    }

    if (showPicker) {
        top.cyixlq.cymusic.ui.mylist.PlaylistPickerSheet(
            songs = listOf(song),
            onDismiss = { showPicker = false },
        )
    }

    if (showDownloadSheet) {
        top.cyixlq.cymusic.ui.download.DownloadQualitySheet(
            song = song,
            onDismiss = { showDownloadSheet = false },
        )
    }
}
