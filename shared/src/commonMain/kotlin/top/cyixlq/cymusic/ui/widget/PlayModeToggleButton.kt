package top.cyixlq.cymusic.ui.widget

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.PlayModeType
import top.cyixlq.cymusic.ui.res.UiStrings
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
            PlayMode.SEQUENTIAL_ORDER -> UiStrings.Icon.REORDER
            PlayMode.REPEAT_ALL_ORDER -> UiStrings.Icon.REPEAT
            PlayMode.REPEAT_ONE_ORDER -> UiStrings.Icon.REPEAT_ONE
            PlayMode.SHUFFLE_ORDER -> UiStrings.Icon.SHUFFLE
            else -> UiStrings.Icon.REORDER
        }
        Icon(
            painter = uiIcon(iconKey),
            contentDescription = uiString(UiStrings.Key.TOGGLE_PLAY_MODE),
        )
    }
}
