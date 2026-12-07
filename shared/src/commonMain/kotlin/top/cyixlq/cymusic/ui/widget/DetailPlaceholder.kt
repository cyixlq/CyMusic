package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.detail_placeholder_title
import top.cyixlq.cymusic.resources.ic_app_logo
import top.cyixlq.cymusic.resources.ic_app_logo_gray
import top.cyixlq.cymusic.resources.outline_playlist_play_24

/** 第三栏的空态：没有选中任何歌单/榜单时显示。 */
@Composable
fun DetailPlaceholder(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize().background(color = MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(Res.drawable.ic_app_logo_gray),
            contentDescription = null,
            modifier = Modifier.size(90.dp),
        )
    }
}
