package top.cyixlq.cymusic.data.repository

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformRegistry
import top.cyixlq.cymusic.utils.CLog

/**
 * 换源候选的一个平台分组。
 *
 * 放在数据层而不是界面层：单曲换源弹窗与批量换源页共用同一个搜索结果形状，
 * 两边各定义一份迟早会漂移。
 */
data class SourceGroup(
    val platform: Platform,
    /** 组内已按匹配度排序，第一个是该平台的最佳候选。 */
    val songs: List<Song>,
)

/**
 * 歌曲换源：在其它平台上找同一首歌（对标 lx-music-mobile 的 `getOtherSource`）。
 *
 * 流程与对标一致：
 * 1. 用「歌名 歌手」在**除原平台外**的每个平台各搜一次（并发）；
 * 2. 每个平台的结果交给 [SongMatcher] 过滤与排序；
 * 3. 每个平台只保留排在最前的一首作为推荐，其余作为备选展示。
 *
 * 结果按平台缓存：`otherSourceCache` 在对标项目里也有，换源弹窗反复打开不必重复打接口。
 * 缓存以「歌名+歌手+时长+平台」为键，同一首歌换源前后键不变，因此换完再打开还是同一份结果。
 */
class SongSourceSwitcher(
    private val platformRepository: PlatformRepository,
) {

    /** 单个平台最多参与排序的候选数（对标 `searchMusic(limit = 25)`）。 */
    private val searchLimit = SEARCH_LIMIT
    private val cache = ConcurrentHashMap<String, Map<Platform, List<Song>>>()

    /**
     * 换源结果：按平台分组，组内已按匹配度排序。
     *
     * 空 Map 表示没有找到任何候选（界面据此提示「没有找到其它音源」）。
     */
    suspend fun findAlternatives(origin: Song): Map<Platform, List<Song>> {
        val key = cacheKey(origin)
        cache[key]?.let { return it }
        return searchAndCache(key, origin)
    }

    /**
     * 换源结果，但保留「平台 → 候选」的顺序与分组结构，供界面直接渲染页签。
     *
     * 与 [findAlternatives] 是同一份缓存，重复调用不会重复打接口。
     */
    suspend fun findAlternativesGrouped(origin: Song): List<SourceGroup> =
        findAlternatives(origin).map { (platform, songs) -> SourceGroup(platform, songs) }

    private suspend fun searchAndCache(key: String, origin: Song): Map<Platform, List<Song>> {
        val targets = PlatformRegistry.playable.filter { it != origin.platform }
        if (targets.isEmpty()) return emptyMap()

        val result = coroutineScope {
            targets.map { platform ->
                async {
                    val candidates = runCatching {
                        search(platform, origin)
                    }.onFailure {
                        // 单平台失败不影响其它平台：换源本来就是「哪个平台有就用哪个」。
                        CLog.w(TAG, "source switch search failed for ${platform.id}", it)
                    }.getOrDefault(emptyList())
                    platform to SongMatcher.rank(origin, candidates)
                }
            }.awaitAll()
        }.filter { it.second.isNotEmpty() }.toMap()

        cache[key] = result
        return result
    }

    /** 手动刷新（对标 `isRefresh`）：丢掉缓存重新搜。 */
    suspend fun refresh(origin: Song): Map<Platform, List<Song>> {
        val key = cacheKey(origin)
        cache.remove(key)
        return searchAndCache(key, origin)
    }

    private suspend fun search(platform: Platform, origin: Song): List<Song> {
        val keyword = buildString {
            append(origin.name.trim())
            val artist = origin.artist.trim()
            if (artist.isNotEmpty()) {
                append(' ')
                append(artist)
            }
        }
        val songs = mutableListOf<Song>()
        var page = 1
        while (songs.size < searchLimit && page <= MAX_PAGES) {
            val result = platformRepository.searchSongs(platform, keyword, page)
            songs += result.items
            val next = result.nextPage ?: break
            if (next <= page) break
            page = next
        }
        return songs.take(searchLimit)
    }

    /**
     * 缓存键：`歌名|歌手|时长秒|平台`。
     *
     * 不含平台歌曲 ID：换了源之后用户可能再次打开换源，此时「原曲」已经变成另一个平台的歌，
     * 但按歌名歌手时长仍然指向同一首歌，缓存命中是期望行为。
     */
    private fun cacheKey(song: Song): String =
        "${SongMatcher.normalize(song.name)}|${SongMatcher.normalize(song.artist)}|${song.duration / 1000}|${song.platform.id}"

    private companion object {
        const val TAG = "SongSourceSwitcher"
        const val SEARCH_LIMIT = 25
        const val MAX_PAGES = 4
    }
}

/**
 * 换源时是否需要把队列里的条目也一起替换。
 *
 * 当前播放的歌曲换了源，队列里同一条目也要换，否则用户暂停再播又回到原来的坏链接；
 * 但队列里其它位置的同一首歌不动（用户可能故意排了两份）。
 */
internal fun shouldReplaceQueueEntry(entry: Song, origin: Song): Boolean =
    entry.platform == origin.platform && entry.id == origin.id
