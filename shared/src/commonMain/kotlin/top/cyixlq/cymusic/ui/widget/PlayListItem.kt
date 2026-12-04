package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.baseline_clear_24
import top.cyixlq.cymusic.resources.remove

@Composable
fun PlayListItem(
    song: Song,
    isActive: Boolean,
    onItemClick: () -> Unit,
    onClearClick: () -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 12.dp).clickable(
        onClick = onItemClick
    )) {
        Row {
            Text(
                text = buildAnnotatedString {
                    withStyle(style = SpanStyle(fontSize = 15.sp)) {
                        append(song.name)
                    }
                    withStyle(style = SpanStyle(fontSize = 12.sp, color = Color.Gray)) {
                        append("- ${song.artist}")
                    }
                },
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterVertically).weight(1f)
            )
            IconButton(
                onClick = onClearClick,
                modifier = Modifier.align(Alignment.CenterVertically)
            ) {
                Icon(
                    painter = painterResource(Res.drawable.baseline_clear_24),
                    contentDescription = stringResource(Res.string.remove),
                    tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
            }
        }
        HorizontalDivider(modifier = Modifier.fillMaxWidth())
    }
}

@Preview
@Composable
fun PlayListItemPreview() {
    PlayListItem(
        song = Song(
            platform = Platform.KW,
            id = "111",
            name = "大鱼",
            artist = "周深",
            album = null,
            duration = 0L,
            cover = null,
            availableQualities = emptyList(),
        ),
        isActive = false,
        onItemClick = {},
        onClearClick = {}
    )
}
