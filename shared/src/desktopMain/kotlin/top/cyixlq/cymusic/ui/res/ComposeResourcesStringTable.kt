package top.cyixlq.cymusic.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import cymusic.shared.generated.resources.Res
import cymusic.shared.generated.resources.back
import cymusic.shared.generated.resources.baseline_arrow_drop_up_24
import cymusic.shared.generated.resources.baseline_arrow_drop_down_24
import cymusic.shared.generated.resources.baseline_clear_24
import cymusic.shared.generated.resources.outline_playlist_add_24
import cymusic.shared.generated.resources.baseline_more_vert_24
import cymusic.shared.generated.resources.baseline_pause_circle_outline_24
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
import cymusic.shared.generated.resources.play_all
import cymusic.shared.generated.resources.add_to_play_list
import cymusic.shared.generated.resources.added_to_play_list
import cymusic.shared.generated.resources.about_title
import cymusic.shared.generated.resources.about_data_source_title
import cymusic.shared.generated.resources.about_data_source
import cymusic.shared.generated.resources.about_audio_title
import cymusic.shared.generated.resources.sort_latest
import cymusic.shared.generated.resources.sort_hot
import cymusic.shared.generated.resources.sort_recommend
import cymusic.shared.generated.resources.playlist_tag_empty
import cymusic.shared.generated.resources.playlist_tag_load_failed
import cymusic.shared.generated.resources.playlist_tags_tab
import cymusic.shared.generated.resources.tab_playlists
import cymusic.shared.generated.resources.comments
import cymusic.shared.generated.resources.playlist_tag_collapse
import cymusic.shared.generated.resources.playlist_tag_expand
import cymusic.shared.generated.resources.about_audio
import cymusic.shared.generated.resources.about_copyright_title
import cymusic.shared.generated.resources.about_copyright
import cymusic.shared.generated.resources.home_load_failed
import cymusic.shared.generated.resources.home_no_songs
import cymusic.shared.generated.resources.more_options_for_song
import cymusic.shared.generated.resources.play
import cymusic.shared.generated.resources.play_next
import cymusic.shared.generated.resources.add_to_queue
import cymusic.shared.generated.resources.batch_add_to_playlist
import cymusic.shared.generated.resources.download
import cymusic.shared.generated.resources.remove_from_playlist
import cymusic.shared.generated.resources.switch_source
import cymusic.shared.generated.resources.added_to_next
import cymusic.shared.generated.resources.clear_play_list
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
        "play_all" -> Res.string.play_all
        "add_to_play_list" -> Res.string.add_to_play_list
        "added_to_play_list" -> Res.string.added_to_play_list
        "more_options_for_song" -> Res.string.more_options_for_song
        "play" -> Res.string.play
        "play_next" -> Res.string.play_next
        "add_to_queue" -> Res.string.add_to_queue
        "batch_add_to_playlist" -> Res.string.batch_add_to_playlist
        "download" -> Res.string.download
        "remove_from_playlist" -> Res.string.remove_from_playlist
        "switch_source" -> Res.string.switch_source
        "added_to_next" -> Res.string.added_to_next
        "clear_play_list" -> Res.string.clear_play_list
        "about_title" -> Res.string.about_title
        "about_data_source_title" -> Res.string.about_data_source_title
        "about_data_source" -> Res.string.about_data_source
        "about_audio_title" -> Res.string.about_audio_title
        "about_audio" -> Res.string.about_audio
        "about_copyright_title" -> Res.string.about_copyright_title
        "about_copyright" -> Res.string.about_copyright
        "home_load_failed" -> Res.string.home_load_failed
        "home_no_songs" -> Res.string.home_no_songs
        "sort_latest" -> Res.string.sort_latest
        "sort_hot" -> Res.string.sort_hot
        "sort_recommend" -> Res.string.sort_recommend
        "playlist_tag_empty" -> Res.string.playlist_tag_empty
        "playlist_tag_load_failed" -> Res.string.playlist_tag_load_failed
        "playlist_tags_tab" -> Res.string.playlist_tags_tab
        "tab_playlists" -> Res.string.tab_playlists
        "comments" -> Res.string.comments
        "playlist_tag_collapse" -> Res.string.playlist_tag_collapse
        "playlist_tag_expand" -> Res.string.playlist_tag_expand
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
            "outline_playlist_add_24" -> Res.drawable.outline_playlist_add_24
            "baseline_more_vert_24" -> Res.drawable.baseline_more_vert_24
            "baseline_pause_circle_outline_24" -> Res.drawable.baseline_pause_circle_outline_24
            "baseline_arrow_drop_up_24" -> Res.drawable.baseline_arrow_drop_up_24
            "baseline_arrow_drop_down_24" -> Res.drawable.baseline_arrow_drop_down_24
            else -> error("未映射的图标: $name")
        }
    )
}
