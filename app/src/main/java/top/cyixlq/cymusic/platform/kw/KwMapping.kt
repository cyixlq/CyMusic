package top.cyixlq.cymusic.platform.kw

import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

internal fun KwPlaylistSearchItem.toSummary(): PlaylistSummary = PlaylistSummary(
    platform = Platform.KW,
    id = targetId,
    name = KwText.decode(name),
    cover = (htsPic ?: pic)?.takeIf { it.isNotBlank() }?.toHttps(),
    author = KwText.decode(nickname),
    playCount = playcnt?.toLongOrNull() ?: 0L,
    favoriteCount = null,
    songCount = songnum?.toIntOrNull() ?: 0,
    description = intro?.takeIf { it.isNotBlank() }?.replace("&nbsp;", " ")?.let(KwText::decode),
)

internal fun KwBangSong.toSong(): Song = Song(
    platform = Platform.KW,
    id = id,
    name = KwText.decode(name),
    artist = KwText.decode(artist),
    album = album?.takeIf { it.isNotBlank() }?.let(KwText::decode),
    duration = (duration?.toLongOrNull() ?: 0L) * 1000,
    cover = (pic300 ?: pic ?: albumpic)?.takeIf { it.isNotBlank() }?.toHttps(),
    availableQualities = KwQualities.parse(nMinfo),
)

internal object KwQualities {

    private val MINFO_REGEX = Regex("""level:(\w+),bitrate:(\d+),format:(\w+),size:([\w.]+)""")

    private val BITRATE_TO_QUALITY = mapOf(
        "4000" to Quality.FLAC24,
        "2000" to Quality.FLAC,
        "320" to Quality.K320,
        "128" to Quality.K128,
    )

    fun parse(raw: String?): List<Quality> {
        if (raw.isNullOrBlank()) return emptyList()
        val found = mutableSetOf<Quality>()
        raw.split(';').forEach { part ->
            val bitrate = MINFO_REGEX.find(part)?.groupValues?.get(2) ?: return@forEach
            BITRATE_TO_QUALITY[bitrate]?.let(found::add)
        }
        return Quality.entries.filter { it in found }
    }
}

internal object KwText {
    /** 实现已提升为公共 [top.cyixlq.cymusic.platform.HtmlText]，供各平台共用。 */
    fun decode(raw: String?): String = top.cyixlq.cymusic.platform.HtmlText.decode(raw)
}
