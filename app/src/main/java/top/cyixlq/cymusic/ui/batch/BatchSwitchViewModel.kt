package top.cyixlq.cymusic.ui.batch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.repository.BatchSourceSwitcher
import top.cyixlq.cymusic.data.repository.BatchSwitchPlanner
import top.cyixlq.cymusic.data.repository.SourceGroup
import top.cyixlq.cymusic.data.repository.SwitchProposal
import top.cyixlq.cymusic.data.repository.SwitchProposalState
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformRegistry

/** 批量换源页的筛选项。 */
enum class BatchSwitchFilter {
    /** 全部歌曲。 */
    All,

    /** 有强证据、已默认勾选的。 */
    Confident,

    /** 弱候选，需要人看一眼再决定。 */
    Weak,

    /** 完全没有候选。 */
    NotFound,

    /** 本地文件，换源无意义。 */
    Skipped,
}

/**
 * 列表中的一行。整行状态由 ViewModel 持有，界面只读。
 *
 * [manual] 记录用户是否亲手挑过目标：改全局「优先平台」时不能覆盖用户的选择，
 * 只重算那些仍在自动推荐状态的行。
 */
data class BatchSwitchRow(
    val origin: Song,
    val state: SwitchProposalState,
    val groups: List<SourceGroup> = emptyList(),
    val target: Song? = null,
    val enabled: Boolean = false,
    val manual: Boolean = false,
    val selectedPlatform: Platform? = null,
) {
    val key: String get() = "${origin.platform.id}:${origin.id}"

    /** 能否被用户勾选：只有真的换得动、且有目标的行才可勾。 */
    val selectable: Boolean
        get() = state == SwitchProposalState.Confident || state == SwitchProposalState.Weak
}

data class BatchSwitchUiState(
    val rows: List<BatchSwitchRow> = emptyList(),
    val searching: Boolean = true,
    val processed: Int = 0,
    val total: Int = 0,
    val preferred: Platform? = null,
    val filter: BatchSwitchFilter = BatchSwitchFilter.All,
    val applying: Boolean = false,
) {
    val confidentCount: Int get() = rows.count { it.state == SwitchProposalState.Confident }

    /** 还有没搜完的行：停止搜索后用它决定要不要给「继续搜索」。 */
    val hasPending: Boolean get() = rows.any { it.state == SwitchProposalState.Searching }
    val weakCount: Int get() = rows.count { it.state == SwitchProposalState.Weak }
    val notFoundCount: Int get() = rows.count { it.state == SwitchProposalState.NotFound }
    val skippedCount: Int get() = rows.count { it.state == SwitchProposalState.Skipped }

    /** 已勾选且确实有目标的行。 */
    val enabledRows: List<BatchSwitchRow>
        get() = rows.filter { it.enabled && it.target != null && it.selectable }

    val visibleRows: List<BatchSwitchRow>
        get() = when (filter) {
            BatchSwitchFilter.All -> rows
            BatchSwitchFilter.Confident -> rows.filter { it.state == SwitchProposalState.Confident }
            BatchSwitchFilter.Weak -> rows.filter { it.state == SwitchProposalState.Weak }
            BatchSwitchFilter.NotFound -> rows.filter { it.state == SwitchProposalState.NotFound }
            BatchSwitchFilter.Skipped -> rows.filter { it.state == SwitchProposalState.Skipped }
        }

    /** 可选的平台（用于「优先平台」选择器）。 */
    val platformChoices: List<Platform> get() = PlatformRegistry.playable

    /**
     * 勾选项里有多少首会因为「换到同一个目标」而被合并掉。
     *
     * [LibraryRepository.replaceSongs] 在目标重复时只保留一条——这是既有语义，
     * 但用户需要知情，否则「换了 10 首、歌单少了 2 首」看起来像丢了数据。
     */
    val mergedCount: Int
        get() {
            val targets = enabledRows.mapNotNull { row -> row.target?.let { "${it.platform.id}:${it.id}" } }
            return targets.size - targets.toSet().size
        }
}

/**
 * 批量换源页：先搜索、再复核、最后一次性写库。
 *
 * 与旧实现的根本区别是这里**保留了人工复核环节**：搜索只产出建议
 * （[BatchSourceSwitcher.propose]），真正写库发生在 [apply]，
 * 中间由用户逐条确认或改选。
 */
class BatchSwitchViewModel(
    private val playlistId: Long,
    songs: List<Song>,
    /** 搜索器；测试注入假实现，生产走 [AppContainer]。 */
    private val switcher: BatchSourceSwitcher = BatchSourceSwitcher(AppContainer.sourceSwitcher()),
    /** 落库入口；抽成函数是为了让测试能验证「只提交勾选的行」而不碰数据库。 */
    private val replaceSongs: suspend (Long, List<Pair<Song, Song>>) -> Int = { id, pairs ->
        AppContainer.library().replaceSongs(id, pairs)
    },
) : ViewModel() {

    private var searchJob: Job? = null

    private val _state = MutableStateFlow(
        BatchSwitchUiState(
            // 一开始全部放在「搜索中」：界面立刻就能画出整张列表，
            // 结果一行行填进来，用户不必面对一个空白转圈。
            rows = songs.map { BatchSwitchRow(it, SwitchProposalState.Searching) },
            total = songs.size,
        ),
    )
    val state: StateFlow<BatchSwitchUiState> = _state

    init {
        search()
    }

    /**
     * 开始（或重新开始）搜索。
     *
     * 只搜仍停在「搜索中」的行：用户点过「停止搜索」后再点继续时，
     * 已经出结果的行必须保持原样——否则重搜会把用户刚改好的选择冲掉。
     */
    fun search() {
        searchJob?.cancel()
        val songs = _state.value.rows
            .filter { it.state == SwitchProposalState.Searching }
            .map { it.origin }
        if (songs.isEmpty()) {
            _state.value = _state.value.copy(searching = false)
            return
        }
        searchJob = viewModelScope.launch {
            _state.value = _state.value.copy(searching = true)
            switcher.propose(
                songs = songs,
                preferred = _state.value.preferred,
                onProgress = { applyProgress() },
                onProposal = { proposal -> mergeProposal(proposal) },
            )
            _state.value = _state.value.copy(searching = false)
        }
    }

    /** 中途停止：已得到的结果保留，未完成的行回到「搜索中」以待下次继续。 */
    fun stop() {
        searchJob?.cancel()
        _state.value = _state.value.copy(searching = false)
    }

    /**
     * 进度按「已出结果的行数」重算，而不是直接用搜索器给的分母。
     *
     * 搜索可能分多次进行（停止后再继续，或只补搜未完成的行），
     * 用子集的分母会让顶部显示「3 / 3」而实际还有一半没搜。
     */
    private fun applyProgress() {
        val rows = _state.value.rows
        _state.value = _state.value.copy(
            processed = rows.count { it.state != SwitchProposalState.Searching },
            total = rows.size,
        )
    }

    private fun mergeProposal(proposal: SwitchProposal) {
        val key = "${proposal.origin.platform.id}:${proposal.origin.id}"
        _state.value = _state.value.copy(
            rows = _state.value.rows.map { row ->
                if (row.key != key) {
                    row
                } else {
                    row.copy(
                        state = proposal.state,
                        groups = proposal.groups,
                        target = proposal.target,
                        enabled = proposal.defaultEnabled,
                        selectedPlatform = proposal.groups.firstOrNull()?.platform,
                    )
                }
            },
        )
    }

    fun toggle(row: BatchSwitchRow) {
        if (!row.selectable) return
        updateRow(row.key) { it.copy(enabled = !it.enabled) }
    }

    fun selectAll() {
        _state.value = _state.value.copy(
            rows = _state.value.rows.map {
                if (it.selectable) it.copy(enabled = true) else it
            },
        )
    }

    fun clearAll() {
        _state.value = _state.value.copy(
            rows = _state.value.rows.map { it.copy(enabled = false) },
        )
    }

    /** 切换筛选页签。 */
    fun setFilter(filter: BatchSwitchFilter) {
        _state.value = _state.value.copy(filter = filter)
    }

    /**
     * 改「优先平台」。
     *
     * 只影响默认推荐：已经由用户亲手挑过的行（[BatchSwitchRow.manual]）保持不变，
     * 否则用户辛苦选的 20 首会被一次点击全部重置。
     */
    fun setPreferred(platform: Platform?) {
        _state.value = _state.value.copy(
            preferred = platform,
            rows = _state.value.rows.map { row ->
                if (row.manual || row.groups.isEmpty()) {
                    row
                } else {
                    val (target, state) = BatchSwitchPlanner.chooseTarget(row.origin, row.groups, platform)
                    row.copy(
                        target = target,
                        state = state,
                        enabled = state == SwitchProposalState.Confident,
                    )
                }
            },
        )
    }

    /** 用户在某一行里挑定了某个候选（来自逐首挑选弹窗）。 */
    fun pickTarget(row: BatchSwitchRow, candidate: Song) {
        updateRow(row.key) {
            it.copy(
                target = candidate,
                state = SwitchProposalState.Confident,
                enabled = true,
                manual = true,
                selectedPlatform = candidate.platform,
            )
        }
    }

    /** 关掉某一行的换源（保留它的候选，便于用户反悔）。 */
    fun disable(row: BatchSwitchRow) {
        updateRow(row.key) { it.copy(enabled = false) }
    }

    /** 记录行的页签选择，重开挑选弹窗时停在原位。 */
    fun selectPlatform(row: BatchSwitchRow, platform: Platform) {
        updateRow(row.key) { it.copy(selectedPlatform = platform) }
    }

    /**
     * 应用用户确认的换源，一次性写库。
     *
     * 走的是 [top.cyixlq.cymusic.data.repository.LibraryRepository.replaceSongs]，
     * 单事务整表重写：中途不会让歌单闪出「换了一半」的样子，锚点也会一并继承。
     *
     * @return 实际提交的条数；0 表示没有可应用的项。
     */
    fun apply(onDone: (applied: Int) -> Unit) {
        val pairs = _state.value.enabledRows.mapNotNull { row ->
            row.target?.let { row.origin to it }
        }
        if (pairs.isEmpty()) {
            onDone(0)
            return
        }
        _state.value = _state.value.copy(applying = true)
        viewModelScope.launch {
            val done = runCatching { replaceSongs(playlistId, pairs) }.getOrDefault(0)
            _state.value = _state.value.copy(applying = false)
            onDone(done)
        }
    }

    private fun updateRow(key: String, transform: (BatchSwitchRow) -> BatchSwitchRow) {
        _state.value = _state.value.copy(
            rows = _state.value.rows.map { if (it.key == key) transform(it) else it },
        )
    }
}
