package top.cyixlq.cymusic.ui.batch

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.data.repository.BatchSourceSwitcher
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.SongSourceSwitcher
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.data.repository.SwitchProposalState
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformApi

/**
 * 批量换源页的状态机：默认勾选、全选、优先平台重算、只提交勾选的行。
 *
 * 这里验证的是「用户能看到并改」这层逻辑——真实的搜索由
 * [top.cyixlq.cymusic.data.repository.BatchSourceSwitcher] 负责，
 * 本测试只用一个固定返回的假接口驱动它。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BatchSwitchViewModelTest {

    private fun song(
        id: String,
        name: String = "晴天",
        artist: String = "周杰伦",
        durationSec: Long = 269L,
        platform: Platform = Platform.KW,
        localUri: String? = null,
    ) = Song(
        platform = platform,
        id = id,
        name = name,
        artist = artist,
        album = "叶惠美",
        duration = durationSec * 1000,
        cover = null,
        availableQualities = listOf(Quality.K320),
        localUri = localUri,
    )

    private class FakeApi(
        override val platform: Platform,
        private val result: List<Song>,
    ) : PlatformApi {
        override val playlistSorts: Set<PlaylistSort> get() = emptySet()

        override suspend fun playlists(sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> =
            PageResult(emptyList(), null)

        override suspend fun playlistTags(sort: PlaylistSort): List<PlaylistTag> = emptyList()

        override suspend fun playlistInfo(id: String): PlaylistSummary = error("not used")

        override suspend fun playlistSongs(id: String, page: Int): PageResult<Song> =
            PageResult(emptyList(), null)

        override suspend fun boards() = emptyList<top.cyixlq.cymusic.model.bean.Board>()

        override suspend fun boardSongs(id: String, page: Int): PageResult<Song> =
            PageResult(emptyList(), null)

        override suspend fun searchSongs(keyword: String, page: Int): PageResult<Song> =
            PageResult(result, null)

        override suspend fun searchPlaylists(keyword: String, page: Int): PageResult<PlaylistSummary> =
            PageResult(emptyList(), null)

        override suspend fun lyric(song: Song): String? = null

        override suspend fun comments(
            song: Song,
            kind: top.cyixlq.cymusic.model.bean.CommentKind,
            page: Int,
        ): PageResult<top.cyixlq.cymusic.model.bean.Comment> = PageResult(emptyList(), null)
    }

    private object EmptyStore : StringStore {
        override fun getString(key: String): String? = null
        override fun putString(key: String, value: String) = Unit
    }

    private lateinit var applied: MutableList<List<Pair<Song, Song>>>

    private fun viewModel(songs: List<Song>, vararg apis: FakeApi): BatchSwitchViewModel {
        val byPlatform = apis.associateBy { it.platform }
        val switcher = BatchSourceSwitcher(
            SongSourceSwitcher(
                PlatformRepository(registry = { platform -> byPlatform[platform] }, cache = ListCache(EmptyStore)),
            ),
        )
        return BatchSwitchViewModel(
            playlistId = 1L,
            songs = songs,
            switcher = switcher,
            replaceSongs = { _, pairs ->
                applied += pairs
                pairs.size
            },
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        applied = mutableListOf()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** 强证据候选默认勾选：用户什么都不做就能直接应用。 */
    @Test
    fun confidentCandidateIsEnabledByDefault() {
        val vm = viewModel(
            listOf(song("1")),
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
        )

        val row = vm.state.value.rows.single()

        assertEquals(SwitchProposalState.Confident, row.state)
        assertTrue("强证据应默认勾选", row.enabled)
        assertEquals(1, vm.state.value.enabledRows.size)
    }

    /** 弱候选默认不勾：批量模式下这一批必须由人确认。 */
    @Test
    fun weakCandidateIsNotEnabledByDefault() {
        val vm = viewModel(
            listOf(song("1")),
            FakeApi(Platform.KG, listOf(song("10", artist = "某翻唱者", platform = Platform.KG))),
        )

        val row = vm.state.value.rows.single()

        assertEquals(SwitchProposalState.Weak, row.state)
        assertFalse("弱候选不能默认勾选", row.enabled)
        assertEquals(0, vm.state.value.enabledRows.size)
    }

    /** 未找到的行不可勾选，点它也不该改变状态。 */
    @Test
    fun notFoundRowCannotBeToggled() {
        val vm = viewModel(listOf(song("1")), FakeApi(Platform.KG, emptyList()))

        val row = vm.state.value.rows.single()
        vm.toggle(row)

        assertFalse(row.selectable)
        assertFalse(vm.state.value.rows.single().enabled)
    }

    /** 本地文件：跳过，且不参与应用。 */
    @Test
    fun localFileIsSkipped() {
        val vm = viewModel(
            listOf(song("1", localUri = "file:///a.mp3")),
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
        )

        val row = vm.state.value.rows.single()

        assertEquals(SwitchProposalState.Skipped, row.state)
        assertFalse(row.selectable)
    }

    /** 「全不选」之后应用按钮没有可提交的项。 */
    @Test
    fun clearAllLeavesNothingToApply() {
        val vm = viewModel(
            listOf(song("1"), song("2")),
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
        )
        assertEquals(2, vm.state.value.enabledRows.size)

        vm.clearAll()

        assertEquals(0, vm.state.value.enabledRows.size)
    }

    /** 只提交勾选的行：用户关掉的那些不能被悄悄写进歌单。 */
    @Test
    fun applyCommitsOnlyEnabledRows() {
        val vm = viewModel(
            listOf(song("1"), song("2")),
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
        )
        val first = vm.state.value.rows.first()
        vm.disable(first)

        var reported = -1
        vm.apply { reported = it }

        assertEquals("只应提交剩下那一首", 1, reported)
        assertEquals(1, applied.single().size)
        assertEquals("kw:2", "${applied.single().single().first.platform.id}:${applied.single().single().first.id}")
    }

    /** 没有勾选项时不会调用落库，避免空事务。 */
    @Test
    fun applyWithNothingEnabledDoesNotTouchDatabase() {
        val vm = viewModel(listOf(song("1")), FakeApi(Platform.KG, emptyList()))

        var reported = -1
        vm.apply { reported = it }

        assertEquals(0, reported)
        assertTrue(applied.isEmpty())
    }

    /**
     * 改「优先平台」只重算自动推荐的行，不动用户亲手挑过的行。
     *
     * 否则用户辛苦逐个选好的目标会被一次点击全部重置。
     */
    @Test
    fun preferredDoesNotOverrideManualPick() {
        val kwTarget = song("99", platform = Platform.KW)
        val vm = viewModel(
            listOf(song("1")),
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
        )
        val row = vm.state.value.rows.single()
        vm.pickTarget(row, kwTarget)

        vm.setPreferred(Platform.KG)

        val after = vm.state.value.rows.single()
        assertEquals("手动选择不能被覆盖", kwTarget, after.target)
        assertTrue(after.manual)
    }

    /** 改「优先平台」会重算尚未手动改过的行。 */
    @Test
    fun preferredRecomputesAutomaticRows() {
        val vm = viewModel(
            listOf(song("1")),
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
            FakeApi(Platform.TX, listOf(song("20", platform = Platform.TX))),
        )
        assertEquals(Platform.KG, vm.state.value.rows.single().target?.platform)

        vm.setPreferred(Platform.TX)

        assertEquals(Platform.TX, vm.state.value.rows.single().target?.platform)
    }

    /** 筛选后只显示对应状态的行：列表本身不变，只是视图被收窄。 */
    @Test
    fun filterShowsOnlyMatchingRows() {
        // 假接口只回「晴天」，所以「七里香」必然搜不到。
        val vm = viewModel(
            listOf(song("1"), song("2", name = "七里香")),
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
        )

        vm.setFilter(BatchSwitchFilter.NotFound)

        val visible = vm.state.value.visibleRows
        assertEquals("只有七里香搜不到", 1, visible.size)
        assertEquals("kw:2", visible.single().key)
        assertEquals("筛选不改变整张列表", 2, vm.state.value.rows.size)
    }

    /** 搜索结束后 searching 必须归位，否则界面一直显示进度条。 */
    @Test
    fun searchingEndsAfterAllProposals() {
        val vm = viewModel(
            listOf(song("1")),
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
        )

        assertFalse(vm.state.value.searching)
        assertEquals(1, vm.state.value.processed)
    }

    /** 全部搜完就没有「继续搜索」可点了。 */
    @Test
    fun hasPendingIsFalseOnceEverythingIsSearched() {
        val vm = viewModel(
            listOf(song("1")),
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
        )

        assertFalse(vm.state.value.hasPending)
    }

    /**
     * 继续搜索只补未完成的行，已出结果的行（用户可能已经改过）必须原样保留。
     *
     * 假设这一步被打破，用户点了「停止搜索」再「继续」，辛苦挑好的目标会被重搜冲掉。
     */
    @Test
    fun resumeKeepsAlreadyResolvedRows() {
        val vm = viewModel(
            listOf(song("1")),
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
        )
        val manual = song("99", platform = Platform.KW)
        vm.pickTarget(vm.state.value.rows.single(), manual)

        vm.search()

        val after = vm.state.value.rows.single()
        assertEquals("重搜不能覆盖已确认的行", manual, after.target)
        assertTrue(after.manual)
    }
}
