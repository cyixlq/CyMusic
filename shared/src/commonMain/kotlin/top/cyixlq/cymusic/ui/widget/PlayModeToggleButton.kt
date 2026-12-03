package top.cyixlq.cymusic.ui.widget

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.PlayModeType
import top.cyixlq.cymusic.ui.res.uiIcon
import top.cyixlq.cymusic.ui.res.uiString

/** 播放模式切换按钮：图标随当前模式变化，点击后由调用方推进到下一个模式。 */
@Composable
fun PlayModeToggleButton(
    modifier: Modifier = Modifier,
    @PlayModeType mode: Int,
    onClick: () -> Unit,
) {
    IconButton(modifier = modifier, onClick = onClick) {
        val iconKey = when (mode) {
            PlayMode.SEQUENTIAL_ORDER -> "outline_reorder_24"
            PlayMode.REPEAT_ALL_ORDER -> "outline_repeat_24"
            PlayMode.REPEAT_ONE_ORDER -> "outline_repeat_one_24"
            PlayMode.SHUFFLE_ORDER -> "outline_shuffle_24"
            else -> "outline_reorder_24"
        }
        Icon(
            painter = uiIcon(iconKey),
            contentDescription = uiString("toggle_play_mode"),
        )
    }
}
