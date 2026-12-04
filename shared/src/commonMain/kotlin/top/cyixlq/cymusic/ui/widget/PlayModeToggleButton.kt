package top.cyixlq.cymusic.ui.widget

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.model.PlayModeType
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.toggle_play_mode
import top.cyixlq.cymusic.ui.res.playModeIconOf

/** 播放模式切换按钮：图标随当前模式变化，点击后由调用方推进到下一个模式。 */
@Composable
fun PlayModeToggleButton(
    modifier: Modifier = Modifier,
    @PlayModeType mode: Int,
    onClick: () -> Unit,
) {
    IconButton(modifier = modifier, onClick = onClick) {
        Icon(
            painter = painterResource(playModeIconOf(mode)),
            contentDescription = stringResource(Res.string.toggle_play_mode),
        )
    }
}
