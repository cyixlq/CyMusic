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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.SongInfo

@Composable
fun SongCard(
    modifier: Modifier = Modifier,
    songInfo: SongInfo,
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
                model = songInfo.pic,
                placeholder = painterResource(R.drawable.ic_thumb_placeholder),
                error = painterResource(R.drawable.ic_thumb_placeholder),
                contentDescription = stringResource(R.string.song_cover),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(50.dp).clip(CircleShape).align(Alignment.CenterVertically)
            )
            Column(
                modifier = modifier.padding(start = 6.dp)
            ) {
                Text(
                    text = songInfo.name,
                    maxLines = 2,
                    fontSize = 18.sp,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = songInfo.artist,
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
        songInfo = SongInfo(
            rid = "115997",
            name = "万里",
            artist = "周深",
            pic = "https://img.qqmp3.vip/image/20260123/20260123124637_9683.webp",
            downurl = listOf(
                "FLAC下载\$\$https://pan.quark.cn/s/5f490686f9c8",
                "MP3下载\$\$https://pan.quark.cn/s/f9bef593e226"
            ),
            src = "https://www.qqmp3.vip/api/kw.php?type=mp3&level=exhigh&lrc=true&rid=115997"
        )
    )
}