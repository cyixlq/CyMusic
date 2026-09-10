package top.cyixlq.cymusic.ui.widget

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.PlayModeType

@Composable
fun PlayModeToggleButton(
    modifier: Modifier = Modifier,
    @PlayModeType mode: Int,
    onClick: () -> Unit
) {
    IconButton(
        modifier = modifier,
        onClick = onClick
    ) {
        val iconId = when (mode) {
            PlayMode.SEQUENTIAL_ORDER -> R.drawable.outline_reorder_24
            PlayMode.REPEAT_ALL_ORDER -> R.drawable.outline_repeat_24
            PlayMode.REPEAT_ONE_ORDER -> R.drawable.outline_repeat_one_24
            PlayMode.SHUFFLE_ORDER -> R.drawable.outline_shuffle_24
            else -> R.drawable.outline_reorder_24
        }
        Icon(
            modifier = modifier,
            painter = painterResource(iconId),
            contentDescription = stringResource(R.string.toggle_play_mode)
        )
    }
}