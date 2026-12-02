package top.cyixlq.cymusic

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import top.cyixlq.cymusic.ui.res.IconTable
import top.cyixlq.cymusic.ui.res.StringTable
import top.cyixlq.cymusic.ui.res.UiStrings

/**
 * Android 侧的共享组件文案表：直接用 App 的 `R`。
 *
 * 共享模块（`:shared`）不认识 Android 资源系统，因此由 App 在 Compose 树顶层
 * 通过 `CompositionLocalProvider(LocalStringTable provides ...)` 注入。
 */
object AndroidStringTable : StringTable {
    @Composable
    override fun string(key: UiStrings.Key): String = stringResource(
        when (key) {
            UiStrings.Key.BACK -> R.string.back
            UiStrings.Key.CANCEL -> R.string.cancel
            UiStrings.Key.CLEAR -> R.string.clear
            UiStrings.Key.DELETE -> R.string.delete
            UiStrings.Key.SEARCH -> R.string.search
            UiStrings.Key.PLAY_ALL_SONGS -> R.string.play_all_songs
            UiStrings.Key.NO_LYRIC -> R.string.no_lyric
            UiStrings.Key.TOGGLE_PLAY_MODE -> R.string.toggle_play_mode
            UiStrings.Key.BATCH_MODE -> R.string.batch_mode
            UiStrings.Key.DELETE_CONFIRM_MESSAGE -> R.string.delete_confirm_message
            UiStrings.Key.DELETE_CONFIRM_WITH_FILE -> R.string.delete_confirm_with_file
        }
    )
}

object AndroidIconTable : IconTable {
    @Composable
    override fun icon(key: UiStrings.Icon): Painter = painterResource(
        when (key) {
            UiStrings.Icon.PLAY_CIRCLE_FILL -> R.drawable.ic_play_circle_fill
            UiStrings.Icon.ARROW_BACK -> R.drawable.outline_arrow_back_24
            UiStrings.Icon.CHECKLIST -> R.drawable.outline_checklist_24
            UiStrings.Icon.REORDER -> R.drawable.outline_reorder_24
            UiStrings.Icon.REPEAT -> R.drawable.outline_repeat_24
            UiStrings.Icon.REPEAT_ONE -> R.drawable.outline_repeat_one_24
            UiStrings.Icon.SHUFFLE -> R.drawable.outline_shuffle_24
            UiStrings.Icon.SEARCH -> R.drawable.search
            UiStrings.Icon.CLEAR -> R.drawable.clear
        }
    )
}
