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
    override fun string(name: String): String = stringResource(androidStringId(name))

    @Composable
    override fun string(name: String, vararg args: Any): String =
        stringResource(androidStringId(name), *args)

    /** 资源名 → `R.string` id。ViewModel 里的 `showResource(key)` 也要用它。 */
    fun androidStringId(name: String): Int = when (name) {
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
        "pls_select_playlist" -> R.string.pls_select_playlist
        "comments" -> R.string.comments
        "playlist_tag_collapse" -> R.string.playlist_tag_collapse
        "playlist_tag_expand" -> R.string.playlist_tag_expand
        "about_version" -> R.string.about_version
        "already_in_playlist" -> R.string.already_in_playlist
        "app_name" -> R.string.app_name
        "confirm" -> R.string.confirm
        "delete_playlist" -> R.string.delete_playlist
        "delete_playlist_confirm" -> R.string.delete_playlist_confirm
        "import_done" -> R.string.import_done
        "import_playlist" -> R.string.import_playlist
        "import_playlist_failed" -> R.string.import_playlist_failed
        "import_playlist_hint" -> R.string.import_playlist_hint
        "import_playlist_invalid" -> R.string.import_playlist_invalid
        "importing_playlist" -> R.string.importing_playlist
        "local_music" -> R.string.local_music
        "more_options" -> R.string.more_options
        "my_playlists_actions" -> R.string.my_playlists_actions
        "my_playlists_title" -> R.string.my_playlists_title
        "new_playlist" -> R.string.new_playlist
        "no_playlist" -> R.string.no_playlist
        "no_result" -> R.string.no_result
        "no_search_suggestions_yet" -> R.string.no_search_suggestions_yet
        "playlist_name_hint" -> R.string.playlist_name_hint
        "playlist_song_count_short" -> R.string.playlist_song_count_short
        "pls_enter_song_name_to_search" -> R.string.pls_enter_song_name_to_search
        "rename_playlist" -> R.string.rename_playlist
        "search_error" -> R.string.search_error
        "search_history" -> R.string.search_history
        "search_history_clear_all" -> R.string.search_history_clear_all
        "search_history_collapse" -> R.string.search_history_collapse
        "search_history_delete" -> R.string.search_history_delete
        "search_history_delete_one" -> R.string.search_history_delete_one
        "search_history_done" -> R.string.search_history_done
        "search_history_expand" -> R.string.search_history_expand
        "search_hot" -> R.string.search_hot
        "search_tab_playlist" -> R.string.search_tab_playlist
        "search_tab_song" -> R.string.search_tab_song
        "settings" -> R.string.settings
        "song_search_empty" -> R.string.song_search_empty
        "song_search_hint" -> R.string.song_search_hint
        "sync_playlist" -> R.string.sync_playlist
        "sync_playlist_confirm" -> R.string.sync_playlist_confirm
        "sync_playlist_done" -> R.string.sync_playlist_done
        "sync_playlist_failed" -> R.string.sync_playlist_failed
        "sync_playlist_up_to_date" -> R.string.sync_playlist_up_to_date
        "syncing_playlist" -> R.string.syncing_playlist
        "tab_boards" -> R.string.tab_boards
        "tab_mine" -> R.string.tab_mine
        "batch_action_failed" -> R.string.batch_action_failed
        "batch_close" -> R.string.batch_close
        "batch_download" -> R.string.batch_download
        "batch_page_title" -> R.string.batch_page_title
        "batch_remove_from_playlist" -> R.string.batch_remove_from_playlist
        "batch_select_all" -> R.string.batch_select_all
        "batch_select_none" -> R.string.batch_select_none
        "batch_selected_count" -> R.string.batch_selected_count
        "batch_switch_applied" -> R.string.batch_switch_applied
        "batch_switch_apply" -> R.string.batch_switch_apply
        "batch_switch_apply_failed" -> R.string.batch_switch_apply_failed
        "batch_switch_applying" -> R.string.batch_switch_applying
        "batch_switch_clear_all" -> R.string.batch_switch_clear_all
        "batch_switch_filter_all" -> R.string.batch_switch_filter_all
        "batch_switch_filter_confident" -> R.string.batch_switch_filter_confident
        "batch_switch_filter_empty" -> R.string.batch_switch_filter_empty
        "batch_switch_filter_not_found" -> R.string.batch_switch_filter_not_found
        "batch_switch_filter_weak" -> R.string.batch_switch_filter_weak
        "batch_switch_merge_hint" -> R.string.batch_switch_merge_hint
        "batch_switch_no_playlist" -> R.string.batch_switch_no_playlist
        "batch_switch_none_selected" -> R.string.batch_switch_none_selected
        "batch_switch_pick" -> R.string.batch_switch_pick
        "batch_switch_pick_title" -> R.string.batch_switch_pick_title
        "batch_switch_pick_warn" -> R.string.batch_switch_pick_warn
        "batch_switch_preferred" -> R.string.batch_switch_preferred
        "batch_switch_preferred_any" -> R.string.batch_switch_preferred_any
        "batch_switch_progress" -> R.string.batch_switch_progress
        "batch_switch_resume" -> R.string.batch_switch_resume
        "batch_switch_select_all" -> R.string.batch_switch_select_all
        "batch_switch_source" -> R.string.batch_switch_source
        "batch_switch_state_confident" -> R.string.batch_switch_state_confident
        "batch_switch_state_not_found" -> R.string.batch_switch_state_not_found
        "batch_switch_state_searching" -> R.string.batch_switch_state_searching
        "batch_switch_state_skipped" -> R.string.batch_switch_state_skipped
        "batch_switch_state_weak" -> R.string.batch_switch_state_weak
        "batch_switch_stop" -> R.string.batch_switch_stop
        "batch_switch_summary" -> R.string.batch_switch_summary
        "batch_switch_title" -> R.string.batch_switch_title
        "comment_load_error" -> R.string.comment_load_error
        "comments_hot" -> R.string.comments_hot
        "comments_latest" -> R.string.comments_latest
        "download_started" -> R.string.download_started
        "home_retry" -> R.string.home_retry
        "no_comment" -> R.string.no_comment
        "platform_kg" -> R.string.platform_kg
        "platform_kw" -> R.string.platform_kw
        "platform_mg" -> R.string.platform_mg
        "platform_tx" -> R.string.platform_tx
        "platform_wy" -> R.string.platform_wy
        "retry" -> R.string.retry
        "switch_source_confirm" -> R.string.switch_source_confirm
        "switch_source_current" -> R.string.switch_source_current
        "switch_source_done" -> R.string.switch_source_done
        "switch_source_empty" -> R.string.switch_source_empty
        "switch_source_failed" -> R.string.switch_source_failed
        "switch_source_searching" -> R.string.switch_source_searching
        "switch_source_subtitle" -> R.string.switch_source_subtitle
        "switch_source_target" -> R.string.switch_source_target
        "previous" -> R.string.previous
        "next" -> R.string.next
        "pause" -> R.string.pause
        "play_list" -> R.string.play_list
        "unknow_song_artists" -> R.string.unknow_song_artists
        "unknow_song_name" -> R.string.unknow_song_name
        "download_deleted_from_device" -> R.string.download_deleted_from_device
        "download_done_mark" -> R.string.download_done_mark
        "download_quality_title" -> R.string.download_quality_title
        "download_removed" -> R.string.download_removed
        "download_status_done" -> R.string.download_status_done
        "download_status_failed" -> R.string.download_status_failed
        "download_status_queued" -> R.string.download_status_queued
        "download_status_running" -> R.string.download_status_running
        "quality_128k" -> R.string.quality_128k
        "quality_320k" -> R.string.quality_320k
        "quality_flac" -> R.string.quality_flac
        "batch_quality_preferred" -> R.string.batch_quality_preferred
        "cache_cleared" -> R.string.cache_cleared
        "cache_limit_custom" -> R.string.cache_limit_custom
        "cache_limit_gb1" -> R.string.cache_limit_gb1
        "cache_limit_gb2" -> R.string.cache_limit_gb2
        "cache_limit_gb4" -> R.string.cache_limit_gb4
        "cache_limit_gb8" -> R.string.cache_limit_gb8
        "cache_limit_mb500" -> R.string.cache_limit_mb500
        "cache_limit_off" -> R.string.cache_limit_off
        "clear_cache_confirm" -> R.string.clear_cache_confirm
        "desktop_lyric_blue" -> R.string.desktop_lyric_blue
        "desktop_lyric_color" -> R.string.desktop_lyric_color
        "desktop_lyric_font_size" -> R.string.desktop_lyric_font_size
        "desktop_lyric_green" -> R.string.desktop_lyric_green
        "desktop_lyric_need_permission" -> R.string.desktop_lyric_need_permission
        "desktop_lyric_position_x" -> R.string.desktop_lyric_position_x
        "desktop_lyric_position_y" -> R.string.desktop_lyric_position_y
        "desktop_lyric_red" -> R.string.desktop_lyric_red
        "desktop_lyric_width" -> R.string.desktop_lyric_width
        "setting_auto_cache" -> R.string.setting_auto_cache
        "setting_cache_limit" -> R.string.setting_cache_limit
        "setting_clear_cache" -> R.string.setting_clear_cache
        "setting_default_quality" -> R.string.setting_default_quality
        "setting_desktop_lyric" -> R.string.setting_desktop_lyric
        "setting_desktop_lyric_off" -> R.string.setting_desktop_lyric_off
        "setting_desktop_lyric_on" -> R.string.setting_desktop_lyric_on
        "setting_group_about" -> R.string.setting_group_about
        "setting_group_display" -> R.string.setting_group_display
        "setting_group_playback" -> R.string.setting_group_playback
        "setting_group_source" -> R.string.setting_group_source
        "setting_source_platform" -> R.string.setting_source_platform
        "value_percent" -> R.string.value_percent
        "value_sp" -> R.string.value_sp
        "delete_local_confirm_message" -> R.string.delete_local_confirm_message
        "download_delete_from_device_failed" -> R.string.download_delete_from_device_failed
        "download_empty" -> R.string.download_empty
        "local_music_count" -> R.string.local_music_count
        "local_music_download" -> R.string.local_music_download
        "local_music_empty" -> R.string.local_music_empty
        "local_music_permission_needed" -> R.string.local_music_permission_needed
        "local_scan" -> R.string.local_scan
        "local_scan_done" -> R.string.local_scan_done
        "local_scan_songs" -> R.string.local_scan_songs
        "local_scanning" -> R.string.local_scanning
        "update_found_title" -> R.string.update_found_title
        "update_check_failed_title" -> R.string.update_check_failed_title
        "update_check_failed_message" -> R.string.update_check_failed_message
        "update_join_group" -> R.string.update_join_group
        "update_yes" -> R.string.update_yes
        "update_no" -> R.string.update_no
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
            "baseline_delete_24" -> R.drawable.baseline_delete_24
            "baseline_expand_more_24" -> R.drawable.baseline_expand_more_24
            "baseline_person_24" -> R.drawable.baseline_person_24
            "ic_add_24" -> R.drawable.ic_add_24
            "ic_app_logo" -> R.drawable.ic_app_logo
            "ic_check_24" -> R.drawable.ic_check_24
            "ic_settings_24" -> R.drawable.ic_settings_24
            "outline_local_fire_department_24" -> R.drawable.outline_local_fire_department_24
            "outline_playlist_play_24" -> R.drawable.outline_playlist_play_24
            "outline_queue_music_24" -> R.drawable.outline_queue_music_24
            "baseline_check_circle_24" -> R.drawable.baseline_check_circle_24
            "baseline_download_24" -> R.drawable.baseline_download_24
            "baseline_swap_horiz_24" -> R.drawable.baseline_swap_horiz_24
            "outline_circle_24" -> R.drawable.outline_circle_24
            "previous" -> R.drawable.previous
            "next" -> R.drawable.next
            "baseline_add_circle_outline_24" -> R.drawable.baseline_add_circle_outline_24
            "ic_comment_24" -> R.drawable.ic_comment_24
            "ic_pause_circle_fill" -> R.drawable.ic_pause_circle_fill
            else -> error("未映射的图标: $name")
        }
    )
}