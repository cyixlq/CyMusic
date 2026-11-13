package top.cyixlq.cymusic.data.repository

import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.model.bean.isLocalFile
import top.cyixlq.cymusic.utils.CLog

/** 批量换源的单首结果。 */
sealed interface BatchSwitchResult {
    /** 换源成功；[target] 是换到的那首歌。 */
    data class Switched(val origin: Song, val target: Song) : BatchSwitchResult

    /** 这首歌在所有目标平台都没找到可信候选。 */
    data class NotFound(val origin: Song) : BatchSwitchResult

    /** 本地文件只有一个音源，换源没有意义。 */
    data class Skipped(val origin: Song) : BatchSwitchResult
}

/** 一次批量换源的汇总。 */
data class BatchSwitchSummary(
    val switched: List<BatchSwitchResult.Switched>,
    val notFound: List<Song>,
    val skipped: List<Song>,
    /** 已处理的数量，用于进度显示。 */
    val processed: Int,
    val total: Int,
) {
    val isDone: Boolean get() = processed >= total
}

/**
 * 批量换源（对标项目没有这个功能，这是在本项目单曲换源基础上扩展的）。
 *
 * 与单曲换源的区别只有一点：**没有用户挑选环节**，因此只能取每个平台排在最前面的
 * 那首作为默认推荐。为降低「换错」的概率，这里不采用「第一个有结果就换」的粗糙做法，
 * 而是要求候选至少满足一条更强的证据：
 *
 * - 歌手与歌名归一后都完全一致；或
 * - 时长完全一致（秒级）且歌名互含。
 *
 * 只靠「时长差 5 秒以内」的弱匹配不参与自动换源——那正是单曲模式里展示给用户
 * 让用户自己判断的那批，自动替换会把这些误判直接写进歌单。
 *
 * 并发控制：同时在跑的搜索数限制为 [MAX_CONCURRENCY]，避免一次全选几百首时
 * 把所有平台的接口同时打爆（各平台接口都是非官方接口，触发限流后会整体不可用）。
 */
class BatchSourceSwitcher(
    private val switcher: SongSourceSwitcher,
) {

    /**
     * 并发换源，结果通过 [onProgress] 逐首回调，便于界面显示进度。
     *
     * [onProgress] 会在搜索完成一首后调用一次，参数是当前已处理数量与总数。
     * 协程被取消时迅速退出（`ensureActive`），不会留下半截任务继续打接口。
     */
    suspend fun switchAll(
        songs: List<Song>,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> },
        onResult: (BatchSwitchResult) -> Unit = {},
    ): BatchSwitchSummary = coroutineScope {
        val targets = songs.filterNot { it.isLocalFile }
        val skipped = songs.filter { it.isLocalFile }
        val semaphore = Semaphore(MAX_CONCURRENCY)
        val switched = mutableListOf<BatchSwitchResult.Switched>()
        val notFound = mutableListOf<Song>()
        var processed = skipped.size

        if (targets.isEmpty()) {
            onProgress(processed, songs.size)
            return@coroutineScope BatchSwitchSummary(
                switched = emptyList(),
                notFound = emptyList(),
                skipped = skipped,
                processed = processed,
                total = songs.size,
            )
        }

        val results = targets.map { origin ->
            async {
                semaphore.withPermit {
                    ensureActive()
                    runCatching { switchOne(origin) }
                        .onFailure { CLog.w(TAG, "batch switch failed for ${origin.platform.id}:${origin.id}", it) }
                        .getOrDefault(BatchSwitchResult.NotFound(origin))
                }
            }
        }

        for (deferred in results) {
            val result = deferred.await()
            when (result) {
                is BatchSwitchResult.Switched -> switched += result
                is BatchSwitchResult.NotFound -> notFound += result.origin
                is BatchSwitchResult.Skipped -> Unit
            }
            processed++
            onProgress(processed, songs.size)
            onResult(result)
        }

        BatchSwitchSummary(
            switched = switched,
            notFound = notFound,
            skipped = skipped,
            processed = processed,
            total = songs.size,
        )
    }

    /**
     * 单首换源：取匹配度最高且**证据足够强**的候选。
     *
     * 平台之间没有优先级差异（对标项目也没有），完全按 [SongMatcher] 的排序结果取第一个：
     * 那个排序已经把「歌手+歌名+时长全中」排在「只有歌名」前面。
     */
    private suspend fun switchOne(origin: Song): BatchSwitchResult {
        val candidates = switcher.findAlternatives(origin)
            .values
            .flatMap { it }
            .distinctBy { "${it.platform.id}:${it.id}" }
        val best = candidates.firstOrNull { isConfidentMatch(origin, it) }
            ?: return BatchSwitchResult.NotFound(origin)
        return BatchSwitchResult.Switched(origin, best)
    }

    /**
     * 自动换源的可信度门槛（比单曲展示的闸门更严）。
     *
     * 单曲模式里用户能看见时长、专辑、平台，弱匹配由人判断；
     * 批量模式没有这一层人工确认，因此只接受两种强证据。
     */
    internal fun isConfidentMatch(origin: Song, candidate: Song): Boolean {
        if (origin.platform == candidate.platform && origin.id == candidate.id) return false
        val name = SongMatcher.normalize(origin.name)
        val singer = SongMatcher.normalize(SongMatcher.sortSingers(origin.artist))
        val otherName = SongMatcher.normalize(candidate.name)
        val otherSinger = SongMatcher.normalize(SongMatcher.sortSingers(candidate.artist))
        if (name.isEmpty()) return false

        val sameName = name == otherName
        val sameSinger = singer.isNotEmpty() && singer == otherSinger
        if (sameName && sameSinger) return true

        // 第二条强证据：时长完全一致（不是 5 秒容差）+ 歌名互含 + 歌手互含。
        //
        // 为什么歌手这条也必须留着：各平台常给歌名加后缀（「晴天 电影版」），
        // 这种差异可靠时长一致来兜；但如果歌手完全对不上，那大概率是翻唱或
        // 同名不同曲——真机上就出现过同名同长度的《偷情》被换成《一生所爱》。
        // 用「互含」而不是「相等」是为了容忍「周杰伦」vs「周杰伦、方文山」。
        val originSec = origin.duration / 1000
        val candidateSec = candidate.duration / 1000
        val exactDuration = originSec > 0L && originSec == candidateSec
        val nameRelated = otherName.isNotEmpty() &&
            (otherName.contains(name) || name.contains(otherName))
        val singerRelated = singer.isNotEmpty() && otherSinger.isNotEmpty() &&
            (otherSinger.contains(singer) || singer.contains(otherSinger))
        return exactDuration && nameRelated && singerRelated
    }

    private companion object {
        const val TAG = "BatchSourceSwitcher"

        /** 同时在跑的搜索数。五平台各搜一次约 5 个请求，这里卡在 3 首并行。 */
        const val MAX_CONCURRENCY = 3
    }
}
