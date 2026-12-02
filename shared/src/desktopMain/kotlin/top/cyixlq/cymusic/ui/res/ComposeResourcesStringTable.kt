package top.cyixlq.cymusic.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import cymusic.shared.generated.resources.Res
import cymusic.shared.generated.resources.back
import cymusic.shared.generated.resources.batch_mode
import cymusic.shared.generated.resources.cancel
import cymusic.shared.generated.resources.clear
import cymusic.shared.generated.resources.delete
import cymusic.shared.generated.resources.delete_confirm_message
import cymusic.shared.generated.resources.delete_confirm_with_file
import cymusic.shared.generated.resources.ic_play_circle_fill
import cymusic.shared.generated.resources.no_lyric
import cymusic.shared.generated.resources.outline_arrow_back_24
import cymusic.shared.generated.resources.outline_checklist_24
import cymusic.shared.generated.resources.outline_reorder_24
import cymusic.shared.generated.resources.outline_repeat_24
import cymusic.shared.generated.resources.outline_repeat_one_24
import cymusic.shared.generated.resources.outline_shuffle_24
import cymusic.shared.generated.resources.play_all_songs
import cymusic.shared.generated.resources.search
import cymusic.shared.generated.resources.toggle_play_mode
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * 基于 Compose Resources 的文案表，供桌面端使用。
 *
 * 放在 `:shared` 的 desktopMain 而不是桌面模块：`Res` 及其访问器是 internal，
 * 只有同一模块才能引用。
 */
object ComposeResourcesStringTable : StringTable {
    @Composable
    override fun string(key: UiStrings.Key): String = stringResource(
        when (key) {
            UiStrings.Key.BACK -> Res.string.back
            UiStrings.Key.CANCEL -> Res.string.cancel
            UiStrings.Key.CLEAR -> Res.string.clear
            UiStrings.Key.DELETE -> Res.string.delete
            UiStrings.Key.SEARCH -> Res.string.search
            UiStrings.Key.PLAY_ALL_SONGS -> Res.string.play_all_songs
            UiStrings.Key.NO_LYRIC -> Res.string.no_lyric
            UiStrings.Key.TOGGLE_PLAY_MODE -> Res.string.toggle_play_mode
            UiStrings.Key.BATCH_MODE -> Res.string.batch_mode
            UiStrings.Key.DELETE_CONFIRM_MESSAGE -> Res.string.delete_confirm_message
            UiStrings.Key.DELETE_CONFIRM_WITH_FILE -> Res.string.delete_confirm_with_file
        }
    )
}

object ComposeResourcesIconTable : IconTable {
    @Composable
    override fun icon(key: UiStrings.Icon): Painter = painterResource(
        when (key) {
            UiStrings.Icon.PLAY_CIRCLE_FILL -> Res.drawable.ic_play_circle_fill
            UiStrings.Icon.ARROW_BACK -> Res.drawable.outline_arrow_back_24
            UiStrings.Icon.CHECKLIST -> Res.drawable.outline_checklist_24
            UiStrings.Icon.REORDER -> Res.drawable.outline_reorder_24
            UiStrings.Icon.REPEAT -> Res.drawable.outline_repeat_24
            UiStrings.Icon.REPEAT_ONE -> Res.drawable.outline_repeat_one_24
            UiStrings.Icon.SHUFFLE -> Res.drawable.outline_shuffle_24
            UiStrings.Icon.SEARCH -> Res.drawable.search
            UiStrings.Icon.CLEAR -> Res.drawable.clear
        }
    )
}
