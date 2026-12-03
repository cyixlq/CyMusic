package top.cyixlq.cymusic.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import cymusic.shared.generated.resources.Res
import cymusic.shared.generated.resources.back
import cymusic.shared.generated.resources.baseline_clear_24
import cymusic.shared.generated.resources.baseline_play_circle_outline_24
import cymusic.shared.generated.resources.batch_mode
import cymusic.shared.generated.resources.cancel
import cymusic.shared.generated.resources.clear
import cymusic.shared.generated.resources.delete
import cymusic.shared.generated.resources.delete_confirm_message
import cymusic.shared.generated.resources.delete_confirm_with_file
import cymusic.shared.generated.resources.ic_play_circle_fill
import cymusic.shared.generated.resources.ic_thumb_placeholder
import cymusic.shared.generated.resources.no_lyric
import cymusic.shared.generated.resources.outline_arrow_back_24
import cymusic.shared.generated.resources.outline_checklist_24
import cymusic.shared.generated.resources.outline_reorder_24
import cymusic.shared.generated.resources.outline_repeat_24
import cymusic.shared.generated.resources.outline_repeat_one_24
import cymusic.shared.generated.resources.outline_shuffle_24
import cymusic.shared.generated.resources.play_all_songs
import cymusic.shared.generated.resources.playlist_song_count
import cymusic.shared.generated.resources.remove
import cymusic.shared.generated.resources.search
import cymusic.shared.generated.resources.song_cover
import cymusic.shared.generated.resources.target_this_row
import cymusic.shared.generated.resources.toggle_play_mode
import org.jetbrains.compose.resources.StringResource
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
    override fun string(name: String): String = stringResource(resourceOf(name))

    @Composable
    override fun string(name: String, vararg args: Any): String =
        stringResource(resourceOf(name), *args)

    private fun resourceOf(name: String): StringResource = when (name) {
        "back" -> Res.string.back
        "cancel" -> Res.string.cancel
        "clear" -> Res.string.clear
        "delete" -> Res.string.delete
        "search" -> Res.string.search
        "play_all_songs" -> Res.string.play_all_songs
        "no_lyric" -> Res.string.no_lyric
        "toggle_play_mode" -> Res.string.toggle_play_mode
        "batch_mode" -> Res.string.batch_mode
        "delete_confirm_message" -> Res.string.delete_confirm_message
        "delete_confirm_with_file" -> Res.string.delete_confirm_with_file
        "remove" -> Res.string.remove
        "song_cover" -> Res.string.song_cover
        "playlist_song_count" -> Res.string.playlist_song_count
        "target_this_row" -> Res.string.target_this_row
        else -> error("未映射的字符串: $name")
    }
}

object ComposeResourcesIconTable : IconTable {
    @Composable
    override fun icon(name: String): Painter = painterResource(
        when (name) {
            "ic_play_circle_fill" -> Res.drawable.ic_play_circle_fill
            "outline_arrow_back_24" -> Res.drawable.outline_arrow_back_24
            "outline_checklist_24" -> Res.drawable.outline_checklist_24
            "outline_reorder_24" -> Res.drawable.outline_reorder_24
            "outline_repeat_24" -> Res.drawable.outline_repeat_24
            "outline_repeat_one_24" -> Res.drawable.outline_repeat_one_24
            "outline_shuffle_24" -> Res.drawable.outline_shuffle_24
            "search" -> Res.drawable.search
            "clear" -> Res.drawable.clear
            "baseline_clear_24" -> Res.drawable.baseline_clear_24
            "ic_thumb_placeholder" -> Res.drawable.ic_thumb_placeholder
            "baseline_play_circle_outline_24" -> Res.drawable.baseline_play_circle_outline_24
            else -> error("未映射的图标: $name")
        }
    )
}
