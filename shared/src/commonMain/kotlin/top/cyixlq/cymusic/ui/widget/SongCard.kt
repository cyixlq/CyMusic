package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.ic_thumb_placeholder
import top.cyixlq.cymusic.resources.song_cover

@Composable
fun SongCard(
    modifier: Modifier = Modifier,
    song: Song,
    onClick: (() -> Unit)? = null
) {
    Card(
        modifier = modifier,
        onClick = {
            onClick?.invoke()
        }
    ) {
        Row(
            modifier = Modifier.padding(6.dp)
        ) {
            AsyncImage(
                model = song.cover,
                placeholder = painterResource(Res.drawable.ic_thumb_placeholder),
                error = painterResource(Res.drawable.ic_thumb_placeholder),
                contentDescription = stringResource(Res.string.song_cover),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(50.dp).clip(CircleShape).align(Alignment.CenterVertically)
            )
            Column(
                modifier = modifier.padding(start = 6.dp)
            ) {
                Text(
                    text = song.name,
                    maxLines = 2,
                    fontSize = 18.sp,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.artist,
                    maxLines = 1,
                    fontSize = 14.sp,
                    overflow = TextOverflow.Ellipsis,
                    modifier = modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Preview
@Composable
fun SongCardPreview() {
    SongCard(
        modifier = Modifier.fillMaxWidth(),
        song = Song(
            platform = Platform.KW,
            id = "115997",
            name = "万里",
            artist = "周深",
            album = null,
            duration = 0L,
            cover = null,
            availableQualities = emptyList(),
        )
    )
}