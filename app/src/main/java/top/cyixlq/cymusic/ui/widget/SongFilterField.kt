package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.cyixlq.cymusic.R

/**
 * 本地歌曲列表的筛选框：按歌名或歌手模糊匹配，全部在内存里做，不发网络请求。
 *
 * 用在本地音乐、下载列表与自建歌单详情——这些列表本来就是全量加载在内存里的，
 * 再走一次平台搜索既慢又会返回本歌单之外的歌。
 */
@Composable
internal fun SongFilterField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        placeholder = {
            Text(
                text = stringResource(R.string.song_filter_hint),
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingIcon = {
            Icon(
                painter = painterResource(R.drawable.search),
                contentDescription = stringResource(R.string.search),
                modifier = Modifier.size(20.dp),
            )
        },
        trailingIcon = {
            // 有输入才给清除按钮，避免空框右侧常驻一个无用的叉。
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        painter = painterResource(R.drawable.clear),
                        contentDescription = stringResource(R.string.song_filter_clear),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
        textStyle = MaterialTheme.typography.bodyMedium,
        shape = MaterialTheme.shapes.large,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
    )
}

/**
 * 歌名 / 歌手 / 专辑的模糊匹配。
 *
 * 大小写不敏感，去首尾空白；空查询视为不过滤。搜索用的是「包含」而不是前缀，
 * 因为用户常常只记得歌名中间的一段。
 */
internal fun matchSong(query: String, name: String, artist: String, album: String?): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    return name.contains(q, ignoreCase = true) ||
        artist.contains(q, ignoreCase = true) ||
        album?.contains(q, ignoreCase = true) == true
}
