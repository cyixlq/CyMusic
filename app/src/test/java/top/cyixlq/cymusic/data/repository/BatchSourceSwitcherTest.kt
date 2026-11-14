package top.cyixlq.cymusic.data.repository

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformApi

/**
 * 批量换源：可信度门槛、建议产出、优先平台。
 *
 * 关键语义变化：本类**不再写库也不替用户拍板**，只产出 [SwitchProposal]。
 * 强证据默认勾选，弱候选以「待确认」展示（旧版本会直接丢弃它们）。
 *
 * 跑在 Robolectric 上：假接口只实现了部分平台，访问其余平台会走失败分支的 CLog，
 * 而纯 JVM 下 `android.util.Log` 未实现会抛异常（与 [SongSourceSwitcherTest] 同样的原因）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BatchSourceSwitcherTest {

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

    /** 每个平台返回固定候选的假接口；[PlatformApi] 只用到 searchSongs。 */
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

    private fun switcher(vararg apis: FakeApi): BatchSourceSwitcher {
        val byPlatform = apis.associateBy { it.platform }
        return BatchSourceSwitcher(
            SongSourceSwitcher(
                PlatformRepository(registry = { platform -> byPlatform[platform] }, cache = ListCache(EmptyStore)),
            ),
        )
    }

    private val origin = song("1")

    private fun groupsOf(vararg entries: Pair<Platform, List<Song>>): List<SourceGroup> =
        entries.map { (platform, songs) -> SourceGroup(platform, songs) }

    // ---- 可信度门槛 ----

    /** 歌名与歌手完全一致 —— 最强证据，允许默认勾选。 */
    @Test
    fun exactNameAndSingerIsConfident() {
        assertTrue(BatchSwitchPlanner.isConfidentMatch(origin, song("10", platform = Platform.KG)))
    }

    /** 歌名一致但歌手不同：不算强证据（可能是翻唱或同名不同曲）。 */
    @Test
    fun sameNameDifferentSingerIsNotConfident() {
        assertFalse(
            BatchSwitchPlanner.isConfidentMatch(origin, song("10", artist = "某翻唱者", platform = Platform.KG)),
        )
    }

    /** 只有时长一致、歌名完全不同：真机上《偷情》配到《一生所爱》的情况。 */
    @Test
    fun sameDurationDifferentNameIsNotConfident() {
        assertFalse(
            BatchSwitchPlanner.isConfidentMatch(
                origin,
                song("10", name = "一生所爱", artist = "卢冠廷", platform = Platform.KG),
            ),
        )
    }

    /** 时长完全一致 + 歌名互含（各平台常见后缀）+ 歌手对得上，算可信。 */
    @Test
    fun exactDurationWithContainedNameIsConfident() {
        assertTrue(
            BatchSwitchPlanner.isConfidentMatch(origin, song("10", name = "晴天 电影版", platform = Platform.KG)),
        )
    }

    /** 歌手写法多了合作者（互含）时仍算可信，不能因为写法差异漏换。 */
    @Test
    fun singerContainmentIsEnough() {
        assertTrue(
            BatchSwitchPlanner.isConfidentMatch(origin, song("10", artist = "周杰伦、方文山", platform = Platform.KG)),
        )
    }

    /** 时长差 1 秒就不算「完全一致」，只剩歌名互含，不足以默认勾选。 */
    @Test
    fun nearDurationIsNotEnoughAlone() {
        assertFalse(
            BatchSwitchPlanner.isConfidentMatch(
                origin,
                song("10", name = "晴天 电影版", durationSec = 270L, platform = Platform.KG),
            ),
        )
    }

    /** 换成自己（同平台同 ID）不算有效换源。 */
    @Test
    fun sameSongIsNotConfident() {
        assertFalse(BatchSwitchPlanner.isConfidentMatch(origin, origin))
    }

    /** 原曲歌名为空时不能靠空串匹配到任何歌。 */
    @Test
    fun blankOriginNameNeverMatches() {
        assertFalse(
            BatchSwitchPlanner.isConfidentMatch(song("1", name = ""), song("10", name = "", platform = Platform.KG)),
        )
    }

    /** 多歌手顺序不同视为同一批人。 */
    @Test
    fun singerOrderDoesNotBreakMatch() {
        val multi = song("1", artist = "周杰伦、方文山")

        assertTrue(
            BatchSwitchPlanner.isConfidentMatch(multi, song("10", artist = "方文山、周杰伦", platform = Platform.KG)),
        )
    }

    // ---- 默认推荐 ----

    /** 有强证据时推荐它，状态为「已配对」，默认勾选。 */
    @Test
    fun confidentCandidateBecomesDefaultTarget() {
        val kg = song("10", platform = Platform.KG)

        val (target, state) = BatchSwitchPlanner.chooseTarget(origin, groupsOf(Platform.KG to listOf(kg)), null)

        assertEquals(kg, target)
        assertEquals(SwitchProposalState.Confident, state)
        assertTrue(SwitchProposal(origin, state, target = target).defaultEnabled)
    }

    /**
     * 只有弱候选时不再丢弃，而是给出「待确认」推荐。
     *
     * 旧实现在这种情况下直接判为未找到，用户根本不知道其实有候选。
     */
    @Test
    fun weakCandidateIsSurfacedAsPendingNotDropped() {
        val weak = song("10", artist = "某翻唱者", platform = Platform.KG)

        val (target, state) = BatchSwitchPlanner.chooseTarget(origin, groupsOf(Platform.KG to listOf(weak)), null)

        assertEquals("弱候选也要展示出来让人判断", weak, target)
        assertEquals(SwitchProposalState.Weak, state)
        assertFalse("弱候选不能默认勾选", SwitchProposal(origin, state, target = target).defaultEnabled)
    }

    /** 完全没有候选：状态为未找到，推荐目标为空（界面没有可挑选的东西）。 */
    @Test
    fun emptyGroupsGiveNotFound() {
        val (target, state) = BatchSwitchPlanner.chooseTarget(origin, emptyList(), null)

        assertNull(target)
        assertEquals(SwitchProposalState.NotFound, state)
    }

    /** 优先平台只改默认推荐，不改证据档位。 */
    @Test
    fun preferredPlatformWinsAmongEqualEvidence() {
        val kg = song("10", platform = Platform.KG)
        val tx = song("20", platform = Platform.TX)
        val groups = groupsOf(Platform.KG to listOf(kg), Platform.TX to listOf(tx))

        val (plain, _) = BatchSwitchPlanner.chooseTarget(origin, groups, null)
        val (preferred, state) = BatchSwitchPlanner.chooseTarget(origin, groups, Platform.TX)

        assertEquals("不指定优先平台时按页签顺序", kg, plain)
        assertEquals("指定优先平台后取它的候选", tx, preferred)
        assertEquals("优先级不降低证据要求", SwitchProposalState.Confident, state)
    }

    /** 优先平台没有候选时回落到其它平台，不能因此变成「未找到」。 */
    @Test
    fun missingPreferredPlatformFallsBack() {
        val kg = song("10", platform = Platform.KG)

        val (target, state) = BatchSwitchPlanner.chooseTarget(
            origin,
            groupsOf(Platform.KG to listOf(kg)),
            Platform.TX,
        )

        assertEquals(kg, target)
        assertEquals(SwitchProposalState.Confident, state)
    }

    /** 跨平台的强证据优先于同一平台的弱候选：不能因为某平台排在前面就选它。 */
    @Test
    fun confidentCandidateBeatsEarlierWeakOne() {
        val weak = song("10", artist = "某翻唱者", platform = Platform.KG)
        val strong = song("20", platform = Platform.TX)
        val groups = groupsOf(Platform.KG to listOf(weak), Platform.TX to listOf(strong))

        val (target, state) = BatchSwitchPlanner.chooseTarget(origin, groups, null)

        assertEquals(strong, target)
        assertEquals(SwitchProposalState.Confident, state)
    }

    // ---- 建议产出 ----

    /** 本地文件直接给「跳过」，不打任何接口。 */
    @Test
    fun localFilesAreSkipped() = runBlocking {
        val local = song("2", localUri = "file:///sdcard/a.mp3")

        val proposals = switcher(
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
        ).propose(listOf(local))

        assertEquals(SwitchProposalState.Skipped, proposals.single().state)
        assertNull(proposals.single().target)
        assertFalse(proposals.single().defaultEnabled)
    }

    /** 进度要覆盖跳过的本地文件，否则界面显示的「已完成」会比实际少。 */
    @Test
    fun progressCountsSkippedFiles() = runBlocking {
        val calls = mutableListOf<BatchSwitchProgress>()

        switcher(FakeApi(Platform.KG, emptyList())).propose(
            songs = listOf(song("1", localUri = "file:///a.mp3"), song("2", localUri = "file:///b.mp3")),
            onProgress = { calls += it },
        )

        assertEquals("两个本地文件处理完应报 2/2", 2, calls.last().processed)
        assertEquals(2, calls.last().total)
    }

    /** 每首歌都要回调一次建议，界面才能逐行填结果。 */
    @Test
    fun everySongYieldsExactlyOneProposal() = runBlocking {
        val seen = mutableListOf<String>()

        val proposals = switcher(
            FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG))),
        ).propose(
            songs = listOf(song("1"), song("2"), song("3", localUri = "file:///a.mp3")),
            onProposal = { seen += "${it.origin.platform.id}:${it.origin.id}" },
        )

        assertEquals(3, proposals.size)
        assertEquals("回调次数必须与歌曲数一致", 3, seen.size)
        assertEquals("返回顺序应与传入一致", listOf("kw:1", "kw:2", "kw:3"), proposals.map { "${it.origin.platform.id}:${it.origin.id}" })
    }

    /** 搜索失败的单首不能拖垮整批：降级为「未找到」。 */
    @Test
    fun failedSearchDegradesToNotFound() = runBlocking {
        val proposals = switcher(
            FakeApi(Platform.KG, emptyList()),
        ).propose(listOf(song("1")))

        assertEquals(SwitchProposalState.NotFound, proposals.single().state)
    }

    /** 全空输入不应抛异常。 */
    @Test
    fun emptyInputReturnsEmptyList() = runBlocking {
        assertTrue(switcher(FakeApi(Platform.KG, emptyList())).propose(emptyList()).isEmpty())
    }

    /** 已配对数在进度里可读，用于顶部「已配对 N」的即时更新。 */
    @Test
    fun progressReportsConfidentCount() = runBlocking {
        val last = mutableListOf<BatchSwitchProgress>()

        switcher(FakeApi(Platform.KG, listOf(song("10", platform = Platform.KG)))).propose(
            songs = listOf(song("1")),
            onProgress = { last += it },
        )

        assertEquals(1, last.last().confident)
    }
}
