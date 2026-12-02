package top.cyixlq.cymusic.data.repository

import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

/**
 * 导入/同步歌单时把在线歌单拉全。
 *
 * 平台接口是分页的，`playlistSongs` 每页最多 50 首（kw 整单返回但在平台层分页）；
 * 导入要做的是「把整张在线歌单搬下来」，因此这里循环翻页直到 `nextPage == null`。
 *
 * 翻页上限用于防御接口异常：某些平台在末页仍返回同一个 nextPage，
 * 不设上限会变成死循环。
 */
class PlaylistImporter(
    private val platformRepository: PlatformRepository,
) {

    /** 拉取整张在线歌单；任何一页失败都直接抛给调用方（导入不该存半张歌单）。 */
    suspend fun fetchAllSongs(platform: Platform, playlistId: String): List<Song> {
        val songs = mutableListOf<Song>()
        val seenKeys = mutableSetOf<String>()
        var page = 1
        var pages = 0
        while (pages < MAX_PAGES) {
            val result = platformRepository.playlistSongs(platform, playlistId, page)
            result.items.forEach { song ->
                // 跨页去重：接口偶发重复返回同一首，导入后不该出现两条。
                if (seenKeys.add("${song.platform.id}:${song.id}")) songs += song
            }
            val next = result.nextPage ?: break
            if (next <= page) break
            page = next
            pages++
        }
        return songs
    }

    /** 在线歌单的原名；取不到（链接失效、平台拒绝）时返回 null，由调用方决定回退名。 */
    suspend fun playlistName(platform: Platform, playlistId: String): String? =
        runCatching { platformRepository.playlistInfo(platform, playlistId) }
            .getOrNull()
            ?.name
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    /** 歌单封面取首首歌曲的封面（在线歌单本身不带封面时也能有图）。 */
    fun coverOf(songs: List<Song>): String? = songs.firstOrNull()?.cover

    private companion object {
        /** 单张歌单最多翻 200 页（约一万首），足够覆盖任何真实歌单。 */
        const val MAX_PAGES = 200
    }
}
