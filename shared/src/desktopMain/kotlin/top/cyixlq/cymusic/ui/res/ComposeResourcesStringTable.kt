package top.cyixlq.cymusic.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import cymusic.shared.generated.resources.Res
import cymusic.shared.generated.resources.back
import cymusic.shared.generated.resources.baseline_arrow_drop_up_24
import cymusic.shared.generated.resources.baseline_arrow_drop_down_24
import cymusic.shared.generated.resources.baseline_delete_24
import cymusic.shared.generated.resources.baseline_expand_more_24
import cymusic.shared.generated.resources.baseline_person_24
import cymusic.shared.generated.resources.ic_add_24
import cymusic.shared.generated.resources.ic_app_logo
import cymusic.shared.generated.resources.ic_check_24
import cymusic.shared.generated.resources.ic_settings_24
import cymusic.shared.generated.resources.outline_local_fire_department_24
import cymusic.shared.generated.resources.outline_playlist_play_24
import cymusic.shared.generated.resources.outline_queue_music_24
import cymusic.shared.generated.resources.baseline_check_circle_24
import cymusic.shared.generated.resources.baseline_download_24
import cymusic.shared.generated.resources.baseline_swap_horiz_24
import cymusic.shared.generated.resources.outline_circle_24
import cymusic.shared.generated.resources.baseline_add_circle_outline_24
import cymusic.shared.generated.resources.ic_comment_24
import cymusic.shared.generated.resources.ic_pause_circle_fill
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
import cymusic.shared.generated.resources.pls_select_playlist
import cymusic.shared.generated.resources.comments
import cymusic.shared.generated.resources.playlist_tag_collapse
import cymusic.shared.generated.resources.playlist_tag_expand
import cymusic.shared.generated.resources.about_version
import cymusic.shared.generated.resources.already_in_playlist
import cymusic.shared.generated.resources.app_name
import cymusic.shared.generated.resources.confirm
import cymusic.shared.generated.resources.delete_playlist
import cymusic.shared.generated.resources.delete_playlist_confirm
import cymusic.shared.generated.resources.import_done
import cymusic.shared.generated.resources.import_playlist
import cymusic.shared.generated.resources.import_playlist_failed
import cymusic.shared.generated.resources.import_playlist_hint
import cymusic.shared.generated.resources.import_playlist_invalid
import cymusic.shared.generated.resources.importing_playlist
import cymusic.shared.generated.resources.local_music
import cymusic.shared.generated.resources.more_options
import cymusic.shared.generated.resources.my_playlists_actions
import cymusic.shared.generated.resources.my_playlists_title
import cymusic.shared.generated.resources.new_playlist
import cymusic.shared.generated.resources.no_playlist
import cymusic.shared.generated.resources.no_result
import cymusic.shared.generated.resources.no_search_suggestions_yet
import cymusic.shared.generated.resources.playlist_name_hint
import cymusic.shared.generated.resources.playlist_song_count_short
import cymusic.shared.generated.resources.pls_enter_song_name_to_search
import cymusic.shared.generated.resources.rename_playlist
import cymusic.shared.generated.resources.search_error
import cymusic.shared.generated.resources.search_history
import cymusic.shared.generated.resources.search_history_clear_all
import cymusic.shared.generated.resources.search_history_collapse
import cymusic.shared.generated.resources.search_history_delete
import cymusic.shared.generated.resources.search_history_delete_one
import cymusic.shared.generated.resources.search_history_done
import cymusic.shared.generated.resources.search_history_expand
import cymusic.shared.generated.resources.search_hot
import cymusic.shared.generated.resources.search_tab_playlist
import cymusic.shared.generated.resources.search_tab_song
import cymusic.shared.generated.resources.settings
import cymusic.shared.generated.resources.song_search_empty
import cymusic.shared.generated.resources.song_search_hint
import cymusic.shared.generated.resources.sync_playlist
import cymusic.shared.generated.resources.sync_playlist_confirm
import cymusic.shared.generated.resources.sync_playlist_done
import cymusic.shared.generated.resources.sync_playlist_failed
import cymusic.shared.generated.resources.sync_playlist_up_to_date
import cymusic.shared.generated.resources.syncing_playlist
import cymusic.shared.generated.resources.tab_boards
import cymusic.shared.generated.resources.tab_mine
import cymusic.shared.generated.resources.batch_action_failed
import cymusic.shared.generated.resources.batch_close
import cymusic.shared.generated.resources.batch_download
import cymusic.shared.generated.resources.batch_page_title
import cymusic.shared.generated.resources.batch_remove_from_playlist
import cymusic.shared.generated.resources.batch_select_all
import cymusic.shared.generated.resources.batch_select_none
import cymusic.shared.generated.resources.batch_selected_count
import cymusic.shared.generated.resources.batch_switch_applied
import cymusic.shared.generated.resources.batch_switch_apply
import cymusic.shared.generated.resources.batch_switch_apply_failed
import cymusic.shared.generated.resources.batch_switch_applying
import cymusic.shared.generated.resources.batch_switch_clear_all
import cymusic.shared.generated.resources.batch_switch_filter_all
import cymusic.shared.generated.resources.batch_switch_filter_confident
import cymusic.shared.generated.resources.batch_switch_filter_empty
import cymusic.shared.generated.resources.batch_switch_filter_not_found
import cymusic.shared.generated.resources.batch_switch_filter_weak
import cymusic.shared.generated.resources.batch_switch_merge_hint
import cymusic.shared.generated.resources.batch_switch_no_playlist
import cymusic.shared.generated.resources.batch_switch_none_selected
import cymusic.shared.generated.resources.batch_switch_pick
import cymusic.shared.generated.resources.batch_switch_pick_title
import cymusic.shared.generated.resources.batch_switch_pick_warn
import cymusic.shared.generated.resources.batch_switch_preferred
import cymusic.shared.generated.resources.batch_switch_preferred_any
import cymusic.shared.generated.resources.batch_switch_progress
import cymusic.shared.generated.resources.batch_switch_resume
import cymusic.shared.generated.resources.batch_switch_select_all
import cymusic.shared.generated.resources.batch_switch_source
import cymusic.shared.generated.resources.batch_switch_state_confident
import cymusic.shared.generated.resources.batch_switch_state_not_found
import cymusic.shared.generated.resources.batch_switch_state_searching
import cymusic.shared.generated.resources.batch_switch_state_skipped
import cymusic.shared.generated.resources.batch_switch_state_weak
import cymusic.shared.generated.resources.batch_switch_stop
import cymusic.shared.generated.resources.batch_switch_summary
import cymusic.shared.generated.resources.batch_switch_title
import cymusic.shared.generated.resources.comment_load_error
import cymusic.shared.generated.resources.comments_hot
import cymusic.shared.generated.resources.comments_latest
import cymusic.shared.generated.resources.download_started
import cymusic.shared.generated.resources.home_retry
import cymusic.shared.generated.resources.no_comment
import cymusic.shared.generated.resources.platform_kg
import cymusic.shared.generated.resources.platform_kw
import cymusic.shared.generated.resources.platform_mg
import cymusic.shared.generated.resources.platform_tx
import cymusic.shared.generated.resources.platform_wy
import cymusic.shared.generated.resources.retry
import cymusic.shared.generated.resources.switch_source_confirm
import cymusic.shared.generated.resources.switch_source_current
import cymusic.shared.generated.resources.switch_source_done
import cymusic.shared.generated.resources.switch_source_empty
import cymusic.shared.generated.resources.switch_source_failed
import cymusic.shared.generated.resources.switch_source_searching
import cymusic.shared.generated.resources.switch_source_subtitle
import cymusic.shared.generated.resources.switch_source_target
import cymusic.shared.generated.resources.previous
import cymusic.shared.generated.resources.next
import cymusic.shared.generated.resources.pause
import cymusic.shared.generated.resources.play_list
import cymusic.shared.generated.resources.unknow_song_artists
import cymusic.shared.generated.resources.unknow_song_name
import cymusic.shared.generated.resources.download_deleted_from_device
import cymusic.shared.generated.resources.download_done_mark
import cymusic.shared.generated.resources.download_quality_title
import cymusic.shared.generated.resources.download_removed
import cymusic.shared.generated.resources.download_status_done
import cymusic.shared.generated.resources.download_status_failed
import cymusic.shared.generated.resources.download_status_queued
import cymusic.shared.generated.resources.download_status_running
import cymusic.shared.generated.resources.quality_128k
import cymusic.shared.generated.resources.quality_320k
import cymusic.shared.generated.resources.quality_flac
import cymusic.shared.generated.resources.batch_quality_preferred
import cymusic.shared.generated.resources.cache_cleared
import cymusic.shared.generated.resources.cache_limit_custom
import cymusic.shared.generated.resources.cache_limit_gb1
import cymusic.shared.generated.resources.cache_limit_gb2
import cymusic.shared.generated.resources.cache_limit_gb4
import cymusic.shared.generated.resources.cache_limit_gb8
import cymusic.shared.generated.resources.cache_limit_mb500
import cymusic.shared.generated.resources.cache_limit_off
import cymusic.shared.generated.resources.clear_cache_confirm
import cymusic.shared.generated.resources.desktop_lyric_blue
import cymusic.shared.generated.resources.desktop_lyric_color
import cymusic.shared.generated.resources.desktop_lyric_font_size
import cymusic.shared.generated.resources.desktop_lyric_green
import cymusic.shared.generated.resources.desktop_lyric_need_permission
import cymusic.shared.generated.resources.desktop_lyric_position_x
import cymusic.shared.generated.resources.desktop_lyric_position_y
import cymusic.shared.generated.resources.desktop_lyric_red
import cymusic.shared.generated.resources.desktop_lyric_width
import cymusic.shared.generated.resources.setting_auto_cache
import cymusic.shared.generated.resources.setting_cache_limit
import cymusic.shared.generated.resources.setting_clear_cache
import cymusic.shared.generated.resources.setting_default_quality
import cymusic.shared.generated.resources.setting_desktop_lyric
import cymusic.shared.generated.resources.setting_desktop_lyric_off
import cymusic.shared.generated.resources.setting_desktop_lyric_on
import cymusic.shared.generated.resources.setting_group_about
import cymusic.shared.generated.resources.setting_group_display
import cymusic.shared.generated.resources.setting_group_playback
import cymusic.shared.generated.resources.setting_group_source
import cymusic.shared.generated.resources.setting_source_platform
import cymusic.shared.generated.resources.value_percent
import cymusic.shared.generated.resources.value_sp
import cymusic.shared.generated.resources.delete_local_confirm_message
import cymusic.shared.generated.resources.download_delete_from_device_failed
import cymusic.shared.generated.resources.download_empty
import cymusic.shared.generated.resources.local_music_count
import cymusic.shared.generated.resources.local_music_download
import cymusic.shared.generated.resources.local_music_empty
import cymusic.shared.generated.resources.local_music_permission_needed
import cymusic.shared.generated.resources.local_scan
import cymusic.shared.generated.resources.local_scan_done
import cymusic.shared.generated.resources.local_scan_songs
import cymusic.shared.generated.resources.local_scanning
import cymusic.shared.generated.resources.update_found_title
import cymusic.shared.generated.resources.update_check_failed_title
import cymusic.shared.generated.resources.update_check_failed_message
import cymusic.shared.generated.resources.update_join_group
import cymusic.shared.generated.resources.update_yes
import cymusic.shared.generated.resources.update_no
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
        "pls_select_playlist" -> Res.string.pls_select_playlist
        "comments" -> Res.string.comments
        "playlist_tag_collapse" -> Res.string.playlist_tag_collapse
        "playlist_tag_expand" -> Res.string.playlist_tag_expand
        "about_version" -> Res.string.about_version
        "already_in_playlist" -> Res.string.already_in_playlist
        "app_name" -> Res.string.app_name
        "confirm" -> Res.string.confirm
        "delete_playlist" -> Res.string.delete_playlist
        "delete_playlist_confirm" -> Res.string.delete_playlist_confirm
        "import_done" -> Res.string.import_done
        "import_playlist" -> Res.string.import_playlist
        "import_playlist_failed" -> Res.string.import_playlist_failed
        "import_playlist_hint" -> Res.string.import_playlist_hint
        "import_playlist_invalid" -> Res.string.import_playlist_invalid
        "importing_playlist" -> Res.string.importing_playlist
        "local_music" -> Res.string.local_music
        "more_options" -> Res.string.more_options
        "my_playlists_actions" -> Res.string.my_playlists_actions
        "my_playlists_title" -> Res.string.my_playlists_title
        "new_playlist" -> Res.string.new_playlist
        "no_playlist" -> Res.string.no_playlist
        "no_result" -> Res.string.no_result
        "no_search_suggestions_yet" -> Res.string.no_search_suggestions_yet
        "playlist_name_hint" -> Res.string.playlist_name_hint
        "playlist_song_count_short" -> Res.string.playlist_song_count_short
        "pls_enter_song_name_to_search" -> Res.string.pls_enter_song_name_to_search
        "rename_playlist" -> Res.string.rename_playlist
        "search_error" -> Res.string.search_error
        "search_history" -> Res.string.search_history
        "search_history_clear_all" -> Res.string.search_history_clear_all
        "search_history_collapse" -> Res.string.search_history_collapse
        "search_history_delete" -> Res.string.search_history_delete
        "search_history_delete_one" -> Res.string.search_history_delete_one
        "search_history_done" -> Res.string.search_history_done
        "search_history_expand" -> Res.string.search_history_expand
        "search_hot" -> Res.string.search_hot
        "search_tab_playlist" -> Res.string.search_tab_playlist
        "search_tab_song" -> Res.string.search_tab_song
        "settings" -> Res.string.settings
        "song_search_empty" -> Res.string.song_search_empty
        "song_search_hint" -> Res.string.song_search_hint
        "sync_playlist" -> Res.string.sync_playlist
        "sync_playlist_confirm" -> Res.string.sync_playlist_confirm
        "sync_playlist_done" -> Res.string.sync_playlist_done
        "sync_playlist_failed" -> Res.string.sync_playlist_failed
        "sync_playlist_up_to_date" -> Res.string.sync_playlist_up_to_date
        "syncing_playlist" -> Res.string.syncing_playlist
        "tab_boards" -> Res.string.tab_boards
        "tab_mine" -> Res.string.tab_mine
        "batch_action_failed" -> Res.string.batch_action_failed
        "batch_close" -> Res.string.batch_close
        "batch_download" -> Res.string.batch_download
        "batch_page_title" -> Res.string.batch_page_title
        "batch_remove_from_playlist" -> Res.string.batch_remove_from_playlist
        "batch_select_all" -> Res.string.batch_select_all
        "batch_select_none" -> Res.string.batch_select_none
        "batch_selected_count" -> Res.string.batch_selected_count
        "batch_switch_applied" -> Res.string.batch_switch_applied
        "batch_switch_apply" -> Res.string.batch_switch_apply
        "batch_switch_apply_failed" -> Res.string.batch_switch_apply_failed
        "batch_switch_applying" -> Res.string.batch_switch_applying
        "batch_switch_clear_all" -> Res.string.batch_switch_clear_all
        "batch_switch_filter_all" -> Res.string.batch_switch_filter_all
        "batch_switch_filter_confident" -> Res.string.batch_switch_filter_confident
        "batch_switch_filter_empty" -> Res.string.batch_switch_filter_empty
        "batch_switch_filter_not_found" -> Res.string.batch_switch_filter_not_found
        "batch_switch_filter_weak" -> Res.string.batch_switch_filter_weak
        "batch_switch_merge_hint" -> Res.string.batch_switch_merge_hint
        "batch_switch_no_playlist" -> Res.string.batch_switch_no_playlist
        "batch_switch_none_selected" -> Res.string.batch_switch_none_selected
        "batch_switch_pick" -> Res.string.batch_switch_pick
        "batch_switch_pick_title" -> Res.string.batch_switch_pick_title
        "batch_switch_pick_warn" -> Res.string.batch_switch_pick_warn
        "batch_switch_preferred" -> Res.string.batch_switch_preferred
        "batch_switch_preferred_any" -> Res.string.batch_switch_preferred_any
        "batch_switch_progress" -> Res.string.batch_switch_progress
        "batch_switch_resume" -> Res.string.batch_switch_resume
        "batch_switch_select_all" -> Res.string.batch_switch_select_all
        "batch_switch_source" -> Res.string.batch_switch_source
        "batch_switch_state_confident" -> Res.string.batch_switch_state_confident
        "batch_switch_state_not_found" -> Res.string.batch_switch_state_not_found
        "batch_switch_state_searching" -> Res.string.batch_switch_state_searching
        "batch_switch_state_skipped" -> Res.string.batch_switch_state_skipped
        "batch_switch_state_weak" -> Res.string.batch_switch_state_weak
        "batch_switch_stop" -> Res.string.batch_switch_stop
        "batch_switch_summary" -> Res.string.batch_switch_summary
        "batch_switch_title" -> Res.string.batch_switch_title
        "comment_load_error" -> Res.string.comment_load_error
        "comments_hot" -> Res.string.comments_hot
        "comments_latest" -> Res.string.comments_latest
        "download_started" -> Res.string.download_started
        "home_retry" -> Res.string.home_retry
        "no_comment" -> Res.string.no_comment
        "platform_kg" -> Res.string.platform_kg
        "platform_kw" -> Res.string.platform_kw
        "platform_mg" -> Res.string.platform_mg
        "platform_tx" -> Res.string.platform_tx
        "platform_wy" -> Res.string.platform_wy
        "retry" -> Res.string.retry
        "switch_source_confirm" -> Res.string.switch_source_confirm
        "switch_source_current" -> Res.string.switch_source_current
        "switch_source_done" -> Res.string.switch_source_done
        "switch_source_empty" -> Res.string.switch_source_empty
        "switch_source_failed" -> Res.string.switch_source_failed
        "switch_source_searching" -> Res.string.switch_source_searching
        "switch_source_subtitle" -> Res.string.switch_source_subtitle
        "switch_source_target" -> Res.string.switch_source_target
        "previous" -> Res.string.previous
        "next" -> Res.string.next
        "pause" -> Res.string.pause
        "play_list" -> Res.string.play_list
        "unknow_song_artists" -> Res.string.unknow_song_artists
        "unknow_song_name" -> Res.string.unknow_song_name
        "download_deleted_from_device" -> Res.string.download_deleted_from_device
        "download_done_mark" -> Res.string.download_done_mark
        "download_quality_title" -> Res.string.download_quality_title
        "download_removed" -> Res.string.download_removed
        "download_status_done" -> Res.string.download_status_done
        "download_status_failed" -> Res.string.download_status_failed
        "download_status_queued" -> Res.string.download_status_queued
        "download_status_running" -> Res.string.download_status_running
        "quality_128k" -> Res.string.quality_128k
        "quality_320k" -> Res.string.quality_320k
        "quality_flac" -> Res.string.quality_flac
        "batch_quality_preferred" -> Res.string.batch_quality_preferred
        "cache_cleared" -> Res.string.cache_cleared
        "cache_limit_custom" -> Res.string.cache_limit_custom
        "cache_limit_gb1" -> Res.string.cache_limit_gb1
        "cache_limit_gb2" -> Res.string.cache_limit_gb2
        "cache_limit_gb4" -> Res.string.cache_limit_gb4
        "cache_limit_gb8" -> Res.string.cache_limit_gb8
        "cache_limit_mb500" -> Res.string.cache_limit_mb500
        "cache_limit_off" -> Res.string.cache_limit_off
        "clear_cache_confirm" -> Res.string.clear_cache_confirm
        "desktop_lyric_blue" -> Res.string.desktop_lyric_blue
        "desktop_lyric_color" -> Res.string.desktop_lyric_color
        "desktop_lyric_font_size" -> Res.string.desktop_lyric_font_size
        "desktop_lyric_green" -> Res.string.desktop_lyric_green
        "desktop_lyric_need_permission" -> Res.string.desktop_lyric_need_permission
        "desktop_lyric_position_x" -> Res.string.desktop_lyric_position_x
        "desktop_lyric_position_y" -> Res.string.desktop_lyric_position_y
        "desktop_lyric_red" -> Res.string.desktop_lyric_red
        "desktop_lyric_width" -> Res.string.desktop_lyric_width
        "setting_auto_cache" -> Res.string.setting_auto_cache
        "setting_cache_limit" -> Res.string.setting_cache_limit
        "setting_clear_cache" -> Res.string.setting_clear_cache
        "setting_default_quality" -> Res.string.setting_default_quality
        "setting_desktop_lyric" -> Res.string.setting_desktop_lyric
        "setting_desktop_lyric_off" -> Res.string.setting_desktop_lyric_off
        "setting_desktop_lyric_on" -> Res.string.setting_desktop_lyric_on
        "setting_group_about" -> Res.string.setting_group_about
        "setting_group_display" -> Res.string.setting_group_display
        "setting_group_playback" -> Res.string.setting_group_playback
        "setting_group_source" -> Res.string.setting_group_source
        "setting_source_platform" -> Res.string.setting_source_platform
        "value_percent" -> Res.string.value_percent
        "value_sp" -> Res.string.value_sp
        "delete_local_confirm_message" -> Res.string.delete_local_confirm_message
        "download_delete_from_device_failed" -> Res.string.download_delete_from_device_failed
        "download_empty" -> Res.string.download_empty
        "local_music_count" -> Res.string.local_music_count
        "local_music_download" -> Res.string.local_music_download
        "local_music_empty" -> Res.string.local_music_empty
        "local_music_permission_needed" -> Res.string.local_music_permission_needed
        "local_scan" -> Res.string.local_scan
        "local_scan_done" -> Res.string.local_scan_done
        "local_scan_songs" -> Res.string.local_scan_songs
        "local_scanning" -> Res.string.local_scanning
        "update_found_title" -> Res.string.update_found_title
        "update_check_failed_title" -> Res.string.update_check_failed_title
        "update_check_failed_message" -> Res.string.update_check_failed_message
        "update_join_group" -> Res.string.update_join_group
        "update_yes" -> Res.string.update_yes
        "update_no" -> Res.string.update_no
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
            "baseline_delete_24" -> Res.drawable.baseline_delete_24
            "baseline_expand_more_24" -> Res.drawable.baseline_expand_more_24
            "baseline_person_24" -> Res.drawable.baseline_person_24
            "ic_add_24" -> Res.drawable.ic_add_24
            "ic_app_logo" -> Res.drawable.ic_app_logo
            "ic_check_24" -> Res.drawable.ic_check_24
            "ic_settings_24" -> Res.drawable.ic_settings_24
            "outline_local_fire_department_24" -> Res.drawable.outline_local_fire_department_24
            "outline_playlist_play_24" -> Res.drawable.outline_playlist_play_24
            "outline_queue_music_24" -> Res.drawable.outline_queue_music_24
            "baseline_check_circle_24" -> Res.drawable.baseline_check_circle_24
            "baseline_download_24" -> Res.drawable.baseline_download_24
            "baseline_swap_horiz_24" -> Res.drawable.baseline_swap_horiz_24
            "outline_circle_24" -> Res.drawable.outline_circle_24
            "previous" -> Res.drawable.previous
            "next" -> Res.drawable.next
            "baseline_add_circle_outline_24" -> Res.drawable.baseline_add_circle_outline_24
            "ic_comment_24" -> Res.drawable.ic_comment_24
            "ic_pause_circle_fill" -> Res.drawable.ic_pause_circle_fill
            else -> error("未映射的图标: $name")
        }
    )
}
