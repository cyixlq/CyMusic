package top.cyixlq.cymusic.data.repository

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.model.bean.isLocalFile
import top.cyixlq.cymusic.utils.CLog

/** 一首歌的换源建议处在哪一档。 */
enum class SwitchProposalState {
    /** 还没搜完。界面拿到这个状态时只有原曲信息。 */
    Searching,

    /** 有**强证据**候选：歌名+歌手全同，或时长秒级一致且歌名/歌手互含。默认勾选。 */
    Confident,

    /** 有候选但没有强证据（只有时长接近、只有歌名互含等）。不默认勾选，等用户确认。 */
    Weak,

    /** 所有平台的搜索结果都被闸门滤空了。 */
    NotFound,

    /** 本地文件（`Platform.LOCAL` 或已有 `localUri`）：只有一份音频，换源无意义。 */
    Skipped,
}

/**
 * 一首歌的换源建议。
 *
 * 这里**不替用户拍板**。即使找到了强证据候选，
 * 也只是给出 [target] 并标记 [SwitchProposalState.Confident]，勾不勾、换哪首由用户决定。
 * [groups] 保留每个平台的完整候选，供用户「换一个」时逐首挑选。
 */
data class SwitchProposal(
    val origin: Song,
    val state: SwitchProposalState,
    /** 按平台分组、组内已排序的候选；[SwitchProposalState.Searching] 时为空。 */
    val groups: List<SourceGroup> = emptyList(),
    /** 推荐目标；`Skipped` / `NotFound` / `Searching` 时为空。 */
    val target: Song? = null,
) {
    /** 这个建议默认是否该被勾选：只有强证据才预先勾上。 */
    val defaultEnabled: Boolean get() = state == SwitchProposalState.Confident

    /** 展开「换一个」时展示的平台（有候选的那些）。 */
    val platforms: List<Platform> get() = groups.map { it.platform }
}

/** 一次批量换源的进度快照。 */
data class BatchSwitchProgress(
    val processed: Int,
    val total: Int,
    /** 已经配到可信目标的歌数，用于顶部「已配对 N」的即时更新。 */
    val confident: Int,
)

/**
 * 批量换源：为一组歌**逐个算出建议**，交给用户复核后自己决定应用哪些。
 *
 * 设计要点（这是与旧版最大的不同）：
 * - 不再「算完直接写库」。本类只产出 [SwitchProposal]，写库由调用方在用户确认后进行；
 * - 逐首回调 [SwitchProposal]：几百首歌全部搜完要好几分钟，先出结果的行可以先看、先勾；
 * - 弱候选不再被丢弃，而是标成 [SwitchProposalState.Weak] 展示出来——因为现在有复核环节，
 *   误判由用户拦下，而不是靠算法直接不换；
 * - 优先平台（[preferred]）只影响**默认推荐哪一首**，不改变可信度门槛。
 *
 * 并发控制：同时在跑的搜索数限制为 [MAX_CONCURRENCY]，避免一次全选几百首时
 * 把所有平台的接口同时打爆（各平台接口都是非官方接口，触发限流后会整体不可用）。
 */
class BatchSourceSwitcher(
    private val switcher: SongSourceSwitcher,
) {

    /**
     * 逐首搜索并回调建议。[onProposal] 每完成一首调用一次（顺序不保证，与完成先后一致）。
     *
     * 协程被取消时迅速退出（`ensureActive`），已产出的建议保留在调用方状态里，
     * 未完成的歌不会被标成任何结论。
     *
     * @return 按传入顺序排列的完整建议列表。
     */
    suspend fun propose(
        songs: List<Song>,
        preferred: Platform? = null,
        onProgress: (BatchSwitchProgress) -> Unit = {},
        onProposal: (SwitchProposal) -> Unit = {},
    ): List<SwitchProposal> = coroutineScope {
        val semaphore = Semaphore(MAX_CONCURRENCY)
        val lock = Mutex()
        val ordered = arrayOfNulls<SwitchProposal>(songs.size)
        var processed = 0
        var confident = 0

        // 本地文件不需要搜索，先给结论，避免它们在界面上长时间停在「搜索中」。
        songs.forEachIndexed { index, song ->
            if (song.isLocalFile) {
                ordered[index] = SwitchProposal(song, SwitchProposalState.Skipped)
                processed++
                onProposal(ordered[index]!!)
            }
        }
        if (processed > 0) onProgress(BatchSwitchProgress(processed, songs.size, confident))

        val jobs = songs.mapIndexedNotNull { index, song ->
            if (song.isLocalFile) return@mapIndexedNotNull null
            async {
                val proposal = semaphore.withPermit {
                    ensureActive()
                    runCatching { searchOne(song, preferred) }
                        .onFailure { CLog.w(TAG, "batch switch failed for ${song.platform.id}:${song.id}", it) }
                        .getOrDefault(SwitchProposal(song, SwitchProposalState.NotFound))
                }
                lock.withLock {
                    ensureActive()
                    ordered[index] = proposal
                    processed++
                    if (proposal.state == SwitchProposalState.Confident) confident++
                    onProposal(proposal)
                    onProgress(BatchSwitchProgress(processed, songs.size, confident))
                }
            }
        }
        jobs.awaitAll()

        songs.indices.map { index ->
            ordered[index] ?: SwitchProposal(songs[index], SwitchProposalState.NotFound)
        }
    }

    /** 搜索一首歌并给出建议。 */
    private suspend fun searchOne(origin: Song, preferred: Platform?): SwitchProposal {
        val groups = switcher.findAlternativesGrouped(origin)
        if (groups.isEmpty()) return SwitchProposal(origin, SwitchProposalState.NotFound)
        val (target, state) = chooseTarget(origin, groups, preferred)
        return SwitchProposal(origin, state, groups, target)
    }

    /**
     * 从候选里挑默认推荐（见 [BatchSwitchPlanner.chooseTarget]）。
     *
     * 留在本类上是为了让调用点读起来自然：批量换源自己的规则，从批量换源对象上取。
     */
    internal fun chooseTarget(
        origin: Song,
        groups: List<SourceGroup>,
        preferred: Platform?,
    ): Pair<Song?, SwitchProposalState> = BatchSwitchPlanner.chooseTarget(origin, groups, preferred)

    /** 见 [BatchSwitchPlanner.isConfidentMatch]。 */
    internal fun isConfidentMatch(origin: Song, candidate: Song): Boolean =
        BatchSwitchPlanner.isConfidentMatch(origin, candidate)

    private companion object {
        const val TAG = "BatchSourceSwitcher"

        /** 同时在跑的搜索数。五平台各搜一次约 5 个请求，这里卡在 3 首并行。 */
        const val MAX_CONCURRENCY = 3
    }
}

/**
 * 批量换源的判定规则。
 *
 * 单独抽成无状态对象，是因为这些规则有两处调用方：搜索时给每首歌出建议，
 * 以及用户在页面上改「优先平台」后重算默认推荐。两处必须用**同一套**规则，
 * 否则会出现「搜索时判断是强证据、改一下优先平台就变弱候选」的怪现象。
 */
internal object BatchSwitchPlanner {

    /**
     * 从候选里挑默认推荐。
     *
     * 排序规则：优先平台的候选排在最前（用户选了「优先酷狗」时，每个平台都能找到这首歌
     * 就用酷狗那条），但**证据门槛对所有平台一视同仁**——先把强证据的挑出来，
     * 强证据里再优先平台；都没有强证据时，按同样的顺序取第一个弱候选作为「待确认」推荐。
     *
     * @return 推荐目标与它对应的档位；没有候选时返回 `null to NotFound`。
     */
    fun chooseTarget(
        origin: Song,
        groups: List<SourceGroup>,
        preferred: Platform?,
    ): Pair<Song?, SwitchProposalState> {
        // 优先平台置前，其余保持原本的平台顺序（与页签顺序一致，用户不会觉得跳来跳去）。
        val ordered = if (preferred == null) {
            groups
        } else {
            val hit = groups.filter { it.platform == preferred }
            hit + groups.filter { it.platform != preferred }
        }
        val candidates = ordered.flatMap { it.songs }
        if (candidates.isEmpty()) return null to SwitchProposalState.NotFound

        val confident = candidates.firstOrNull { isConfidentMatch(origin, it) }
        if (confident != null) return confident to SwitchProposalState.Confident
        return candidates.first() to SwitchProposalState.Weak
    }

    /**
     * 「这就是同一首歌」的门槛（比单曲模式展示给用户看的筛选更严）。
     *
     * 单曲模式里用户能看见时长、专辑、平台，弱匹配由人判断；批量模式里
     * 弱匹配会以「待确认」出现，只有过了这个门槛的才**默认勾选**。
     * 判定与同步的历史锚点回填共用同一套规则（[SongMatcher.isSameSong]），避免两处漂移。
     */
    fun isConfidentMatch(origin: Song, candidate: Song): Boolean {
        if (origin.platform == candidate.platform && origin.id == candidate.id) return false
        return SongMatcher.isSameSong(origin, candidate)
    }
}
