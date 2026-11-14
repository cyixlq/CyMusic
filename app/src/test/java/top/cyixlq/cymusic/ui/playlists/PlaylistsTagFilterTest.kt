package top.cyixlq.cymusic.ui.playlists

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import top.cyixlq.cymusic.data.repository.PlaylistTagStore
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag

/**
 * 歌单页的分类页签。
 *
 * 分类是**独立页签**：标签筛出来的是一份自己的列表，不挂在「最新 / 最热」下面
 * （酷我的 `getTagPlayList` 对排序不敏感、QQ 音乐的 titleid 与标签互斥，
 * 选定标签后确实只有一份数据）。这里覆盖该语义下的状态流转。
 *
 * 分类页签不提供「全部」：不筛选的列表与「最新」是同一份数据，
 * 所以默认选中第一个分类，进页签就有歌单可看。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistsTagFilterTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val sport = PlaylistTag(id = "366-10000", name = "运动", group = "场景")
    private val sleep = PlaylistTag(id = "354-10000", name = "睡眠", group = "场景")
    private val allTags = listOf(sport, sleep)

    private fun summary(id: String) = PlaylistSummary(
        platform = Platform.KW,
        id = id,
        name = id,
        cover = null,
        author = "",
        playCount = 0,
        favoriteCount = null,
        songCount = 0,
        description = null,
    )

    private class Calls {
        val list = mutableListOf<Triple<PlaylistSort, PlaylistTag?, Int>>()
        var tagCalls = 0
    }

    private fun viewModel(
        calls: Calls,
        pages: MutableMap<String, PageResult<PlaylistSummary>> = mutableMapOf(),
        tags: List<PlaylistTag> = emptyList(),
        tagStore: PlaylistTagStore = memoryTagStore(),
    ) = PlaylistsViewModel(
        fixedPlatform = Platform.KW,
        playlistsProvider = { _, sort, tag, page ->
            calls.list += Triple(sort, tag, page)
            pages["${tag?.id.orEmpty()}@$page"] ?: PageResult(emptyList(), null)
        },
        tagsProvider = { _, _ ->
            calls.tagCalls++
            tags
        },
        sortsProvider = { listOf(PlaylistSort.NEW, PlaylistSort.HOT) },
        tagStore = tagStore,
    )

    /** 默认走内存存储，避免单测碰到真实的 SharedPreferences。 */
    private fun memoryTagStore(memory: MemoryStore = MemoryStore()) = PlaylistTagStore(memory)

    private class MemoryStore : StringStore {
        val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
    }

    /** 分类页签必须排在所有排序页签后面，且只有一个。 */
    @Test
    fun tagsTabIsAppendedAfterSortTabs() {
        val vm = viewModel(Calls())
        assertEquals(
            listOf(PlaylistTab.Sort(PlaylistSort.NEW), PlaylistTab.Sort(PlaylistSort.HOT), PlaylistTab.Tags),
            vm.state.value.tabs,
        )
        assertTrue(vm.state.value.hasTagsTab)
    }

    /** 选了标签就从第 1 页拉一份带标签的列表。 */
    @Test
    fun selectingTagFetchesTaggedListFromFirstPage() = runTest {
        val calls = Calls()
        val vm = viewModel(
            calls,
            pages = mutableMapOf("366-10000@1" to PageResult(listOf(summary("sport-1")), null)),
        )

        vm.selectTag(sport)
        advanceUntilIdle()

        assertEquals(sport, calls.list.last().second)
        assertEquals(1, calls.list.last().third)
        assertEquals(listOf("sport-1"), vm.state.value.stateOf(PlaylistTab.Tags).items.map { it.id })
        assertEquals(sport, vm.state.value.stateOf(PlaylistTab.Tags).tag)
    }

    /**
     * 进入分类页签时默认选中第一个分类并直接拉列表。
     *
     * 分类页签不提供「全部」（不筛选的列表与「最新」是同一份数据），
     * 所以不能等用户选：一进来就得有歌单可看。
     */
    @Test
    fun enteringTagsTabPicksFirstTagAndFetchesList() = runTest {
        val calls = Calls()
        val vm = viewModel(
            calls,
            tags = allTags,
            pages = mutableMapOf("366-10000@1" to PageResult(listOf(summary("sport-1")), null)),
        )

        vm.ensureLoaded(PlaylistTab.Tags)
        advanceUntilIdle()

        assertEquals(1, calls.tagCalls)
        assertEquals(sport, vm.state.value.stateOf(PlaylistTab.Tags).tag)
        assertEquals(sport, calls.list.last().second)
        assertEquals(listOf("sport-1"), vm.state.value.stateOf(PlaylistTab.Tags).items.map { it.id })
    }

    /** 平台没有分类时不要退化去拉不筛选的列表。 */
    @Test
    fun tagsTabStaysEmptyWhenPlatformHasNoTags() = runTest {
        val calls = Calls()
        val vm = viewModel(calls, tags = emptyList())

        vm.ensureLoaded(PlaylistTab.Tags)
        advanceUntilIdle()

        assertTrue("没有分类时不该发列表请求", calls.list.isEmpty())
        assertNull(vm.state.value.stateOf(PlaylistTab.Tags).tag)
        assertTrue(vm.state.value.tagsLoaded)
    }

    /**
     * 回归：分类还没定下来时被「滚到底」触发补加载，
     * 会拉回一份不带标签的列表（与「最新」完全一样），让人以为分类没生效。
     */
    @Test
    fun loadMoreOnUnpickedTagsTabDoesNothing() = runTest {
        val calls = Calls()
        val vm = viewModel(calls)

        vm.loadMore(PlaylistTab.Tags)
        advanceUntilIdle()

        assertTrue("未选分类时不该发任何请求", calls.list.isEmpty())
        assertTrue(vm.state.value.stateOf(PlaylistTab.Tags).items.isEmpty())
    }

    /** 标签接口失败要能重试，而不是一直显示加载中。 */
    @Test
    fun tagLoadFailureIsRecordedAndRetryable() = runTest {
        val calls = Calls()
        var failOnce = true
        val vm = PlaylistsViewModel(
            fixedPlatform = Platform.KW,
            playlistsProvider = { _, sort, tag, page ->
                calls.list += Triple(sort, tag, page)
                PageResult(listOf(summary("sport-1")), null)
            },
            tagsProvider = { _, _ ->
                calls.tagCalls++
                if (failOnce) {
                    failOnce = false
                    throw IllegalStateException("boom")
                }
                allTags
            },
            sortsProvider = { listOf(PlaylistSort.NEW, PlaylistSort.HOT) },
            tagStore = memoryTagStore(),
        )

        vm.ensureTags()
        advanceUntilIdle()
        assertTrue(vm.state.value.tagsError != null)

        vm.ensureTags()
        advanceUntilIdle()

        assertNull(vm.state.value.tagsError)
        assertEquals(sport, vm.state.value.stateOf(PlaylistTab.Tags).tag)
        assertEquals(sport, calls.list.last().second)
    }

    /** 重复选同一个标签不重复请求。 */
    @Test
    fun selectingSameTagTwiceDoesNotRefetch() = runTest {
        val calls = Calls()
        val vm = viewModel(calls)
        vm.selectTag(sport)
        advanceUntilIdle()
        val count = calls.list.size
        vm.selectTag(sport)
        advanceUntilIdle()

        assertEquals(count, calls.list.size)
    }

    /** 标签列表只拉一次。 */
    @Test
    fun tagsAreFetchedOnlyOnce() = runTest {
        val calls = Calls()
        val vm = viewModel(calls, tags = listOf(sport, sleep))
        vm.ensureTags()
        advanceUntilIdle()
        vm.ensureTags()
        advanceUntilIdle()

        assertEquals(1, calls.tagCalls)
        assertEquals(listOf(sport, sleep), vm.state.value.tags)
        assertTrue(vm.state.value.tagsLoaded)
    }

    /** 分类页签与排序页签是各一份数据：换标签不影响「最新」，反之亦然。 */
    @Test
    fun tagsTabIsIndependentFromSortTabs() = runTest {
        val calls = Calls()
        val vm = viewModel(
            calls,
            pages = mutableMapOf(
                "@1" to PageResult(listOf(summary("new-1")), null),
                "366-10000@1" to PageResult(listOf(summary("sport-1")), null),
            ),
        )
        vm.refresh(PlaylistTab.Sort(PlaylistSort.NEW))
        advanceUntilIdle()
        vm.selectTag(sport)
        advanceUntilIdle()

        assertEquals(listOf("new-1"), vm.state.value.stateOf(PlaylistTab.Sort(PlaylistSort.NEW)).items.map { it.id })
        assertEquals(listOf("sport-1"), vm.state.value.stateOf(PlaylistTab.Tags).items.map { it.id })
        assertNull(vm.state.value.stateOf(PlaylistTab.Sort(PlaylistSort.NEW)).tag)
    }

    /** 换标签立刻清空旧列表，不能先看到上一个标签的数据。 */
    @Test
    fun selectingAnotherTagResetsItemsImmediately() = runTest {
        val calls = Calls()
        val vm = viewModel(
            calls,
            pages = mutableMapOf("366-10000@1" to PageResult(listOf(summary("sport-1")), null)),
        )
        vm.selectTag(sport)
        advanceUntilIdle()
        assertEquals(1, vm.state.value.stateOf(PlaylistTab.Tags).items.size)

        vm.selectTag(sleep)
        assertTrue(vm.state.value.stateOf(PlaylistTab.Tags).items.isEmpty())
    }

    /** 加载更多要带上当前标签。 */
    @Test
    fun loadMoreCarriesCurrentTag() = runTest {
        val calls = Calls()
        val vm = viewModel(
            calls,
            pages = mutableMapOf(
                "366-10000@1" to PageResult(listOf(summary("s1")), nextPage = 2),
                "366-10000@2" to PageResult(listOf(summary("s2")), nextPage = null),
            ),
        )
        vm.selectTag(sport)
        advanceUntilIdle()
        vm.loadMore(PlaylistTab.Tags)
        advanceUntilIdle()

        assertEquals(2, calls.list.last().third)
        assertEquals(sport, calls.list.last().second)
        assertEquals(listOf("s1", "s2"), vm.state.value.stateOf(PlaylistTab.Tags).items.map { it.id })
    }

    /** 请求失败要留住标签，重试仍按该标签拉。 */
    @Test
    fun failureKeepsTagSoRetryUsesIt() = runTest {
        val calls = Calls()
        var failOnce = true
        val vm = PlaylistsViewModel(
            fixedPlatform = Platform.KW,
            playlistsProvider = { _, sort, tag, page ->
                calls.list += Triple(sort, tag, page)
                if (failOnce) {
                    failOnce = false
                    throw IllegalStateException("boom")
                }
                PageResult(listOf(summary("ok")), null)
            },
            tagsProvider = { _, _ -> emptyList() },
            sortsProvider = { listOf(PlaylistSort.NEW) },
            tagStore = memoryTagStore(),
        )
        vm.selectTag(sport)
        advanceUntilIdle()
        assertEquals(sport, vm.state.value.stateOf(PlaylistTab.Tags).tag)

        vm.refresh(PlaylistTab.Tags)
        advanceUntilIdle()

        assertEquals(sport, calls.list.last().second)
        assertEquals(listOf("ok"), vm.state.value.stateOf(PlaylistTab.Tags).items.map { it.id })
    }

    /** 回归：选了「运动」后杀进程重进，页签不能退回默认分类。 */
    @Test
    fun tagSelectionSurvivesRestart() = runTest {
        val memory = MemoryStore()
        viewModel(Calls(), tags = allTags, tagStore = memoryTagStore(memory)).selectTag(sleep)
        advanceUntilIdle()

        // 新 ViewModel 实例模拟进程重启。
        val restartedCalls = Calls()
        val restarted = viewModel(
            restartedCalls,
            tags = allTags,
            pages = mutableMapOf("354-10000@1" to PageResult(listOf(summary("sleep-1")), null)),
            tagStore = memoryTagStore(memory),
        )
        advanceUntilIdle()
        assertEquals(sleep, restarted.state.value.stateOf(PlaylistTab.Tags).tag)

        restarted.ensureLoaded(PlaylistTab.Tags)
        advanceUntilIdle()
        // 恢复出的标签要带进首次请求，否则列表不是这个分类的。
        assertEquals(sleep, restartedCalls.list.last().second)
        assertEquals(listOf("sleep-1"), restarted.state.value.stateOf(PlaylistTab.Tags).items.map { it.id })
    }

    /** 记忆里的分类被平台下线后，退回第一个分类而不是空着。 */
    @Test
    fun staleSavedTagFallsBackToFirstTag() = runTest {
        val memory = MemoryStore()
        viewModel(Calls(), tags = allTags, tagStore = memoryTagStore(memory)).selectTag(sleep)
        advanceUntilIdle()

        // 平台调整了分类，只剩「运动」。
        val restarted = viewModel(Calls(), tags = listOf(sport), tagStore = memoryTagStore(memory))
        restarted.ensureTags()
        advanceUntilIdle()

        assertEquals(sport, restarted.state.value.stateOf(PlaylistTab.Tags).tag)
    }
}
