package top.cyixlq.cymusic

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import top.cyixlq.cymusic.ui.res.IconTable
import top.cyixlq.cymusic.ui.res.StringTable

/**
 * Android 侧的共享组件文案表：直接用 App 的 `R`。
 *
 * 共享模块（`:shared`）不认识 Android 资源系统，因此由 App 在 Compose 树顶层
 * 通过 `CompositionLocalProvider(LocalStringTable provides ...)` 注入。
 *
 * key 是 `R.string` / `R.drawable` 的名字；未映射的 key 直接 `error()`，
 * 避免漏映射在真机上静默显示成 key 本身。
 */
object AndroidStringTable : StringTable {
    @Composable
    override fun string(name: String): String = stringResource(idOf(name))

    @Composable
    override fun string(name: String, vararg args: Any): String =
        stringResource(idOf(name), *args)

    private fun idOf(name: String): Int = when (name) {
        "back" -> R.string.back
        "cancel" -> R.string.cancel
        "clear" -> R.string.clear
        "delete" -> R.string.delete
        "search" -> R.string.search
        "play_all_songs" -> R.string.play_all_songs
        "no_lyric" -> R.string.no_lyric
        "toggle_play_mode" -> R.string.toggle_play_mode
        "batch_mode" -> R.string.batch_mode
        "delete_confirm_message" -> R.string.delete_confirm_message
        "delete_confirm_with_file" -> R.string.delete_confirm_with_file
        "remove" -> R.string.remove
        "song_cover" -> R.string.song_cover
        "playlist_song_count" -> R.string.playlist_song_count
        "target_this_row" -> R.string.target_this_row
        "play_all" -> R.string.play_all
        "add_to_play_list" -> R.string.add_to_play_list
        "added_to_play_list" -> R.string.added_to_play_list
        "more_options_for_song" -> R.string.more_options_for_song
        "play" -> R.string.play
        "play_next" -> R.string.play_next
        "add_to_queue" -> R.string.add_to_queue
        "batch_add_to_playlist" -> R.string.batch_add_to_playlist
        "download" -> R.string.download
        "remove_from_playlist" -> R.string.remove_from_playlist
        "switch_source" -> R.string.switch_source
        "added_to_next" -> R.string.added_to_next
        "clear_play_list" -> R.string.clear_play_list
        "about_title" -> R.string.about_title
        "about_data_source_title" -> R.string.about_data_source_title
        "about_data_source" -> R.string.about_data_source
        "about_audio_title" -> R.string.about_audio_title
        "about_audio" -> R.string.about_audio
        "about_copyright_title" -> R.string.about_copyright_title
        "about_copyright" -> R.string.about_copyright
        "home_load_failed" -> R.string.home_load_failed
        "home_no_songs" -> R.string.home_no_songs
        "sort_latest" -> R.string.sort_latest
        "sort_hot" -> R.string.sort_hot
        "sort_recommend" -> R.string.sort_recommend
        "playlist_tag_empty" -> R.string.playlist_tag_empty
        "playlist_tag_load_failed" -> R.string.playlist_tag_load_failed
        "playlist_tags_tab" -> R.string.playlist_tags_tab
        "tab_playlists" -> R.string.tab_playlists
        "comments" -> R.string.comments
        "playlist_tag_collapse" -> R.string.playlist_tag_collapse
        "playlist_tag_expand" -> R.string.playlist_tag_expand
        else -> error("未映射的字符串: $name")
    }
}

object AndroidIconTable : IconTable {
    @Composable
    override fun icon(name: String): Painter = painterResource(
        when (name) {
            "ic_play_circle_fill" -> R.drawable.ic_play_circle_fill
            "outline_arrow_back_24" -> R.drawable.outline_arrow_back_24
            "outline_checklist_24" -> R.drawable.outline_checklist_24
            "outline_reorder_24" -> R.drawable.outline_reorder_24
            "outline_repeat_24" -> R.drawable.outline_repeat_24
            "outline_repeat_one_24" -> R.drawable.outline_repeat_one_24
            "outline_shuffle_24" -> R.drawable.outline_shuffle_24
            "search" -> R.drawable.search
            "clear" -> R.drawable.clear
            "baseline_clear_24" -> R.drawable.baseline_clear_24
            "ic_thumb_placeholder" -> R.drawable.ic_thumb_placeholder
            "baseline_play_circle_outline_24" -> R.drawable.baseline_play_circle_outline_24
            "outline_playlist_add_24" -> R.drawable.outline_playlist_add_24
            "baseline_more_vert_24" -> R.drawable.baseline_more_vert_24
            "baseline_pause_circle_outline_24" -> R.drawable.baseline_pause_circle_outline_24
            "baseline_arrow_drop_up_24" -> R.drawable.baseline_arrow_drop_up_24
            "baseline_arrow_drop_down_24" -> R.drawable.baseline_arrow_drop_down_24
            else -> error("未映射的图标: $name")
        }
    )
}