package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.batch_mode
import top.cyixlq.cymusic.resources.outline_checklist_24
import top.cyixlq.cymusic.resources.search

/**
 * 歌曲列表头部：左边「播放全部」，右边「搜索」与「多选」。
 *
 * 搜索不再占用列表里的一整行输入框——点图标进入独立的搜索页，
 * 列表因此在滚动时不额外占高度；多选取代了原来的「加入播放队列」文字按钮。
 */
@Composable
fun SongListActions(
    onPlayAll: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    /** 为空时不显示搜索入口（在线列表可能尚未取全，搜了会漏歌）。 */
    onSearch: (() -> Unit)? = null,
    /** 为空时不显示多选入口。 */
    onBatch: (() -> Unit)? = null,
    /** 右侧图标前的说明文字（如「共 37 首」）。 */
    trailingText: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayAllAction(onClick = onPlayAll, enabled = enabled)
        Spacer(modifier = Modifier.weight(1f))
        trailingText?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 4.dp),
            )
        }
        onSearch?.let { onClick ->
            Row(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.search),
                    contentDescription = stringResource(Res.string.search),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        onBatch?.let { onClick ->
            Row(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable(enabled = enabled, onClick = onClick)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.outline_checklist_24),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(Res.string.batch_mode),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 歌名 / 歌手 / 专辑的模糊匹配。
 *
 * 大小写不敏感，去首尾空白；空查询视为不过滤。搜索用的是「包含」而不是前缀，
 * 因为用户常常只记得歌名中间的一段。
 */
fun matchSong(query: String, name: String, artist: String, album: String?): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    return name.contains(q, ignoreCase = true) ||
        artist.contains(q, ignoreCase = true) ||
        album?.contains(q, ignoreCase = true) == true
}
