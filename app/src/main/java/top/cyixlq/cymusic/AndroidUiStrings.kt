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
            else -> error("未映射的图标: $name")
        }
    )
}