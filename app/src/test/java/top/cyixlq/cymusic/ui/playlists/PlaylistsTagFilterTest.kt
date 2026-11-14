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

    /** 分类页签在没选标签时不要请求：那会和「最新」返回同一份数据，看起来像重复。 */
    @Test
    fun tagsTabDoesNotFetchBeforePickingTag() = runTest {
        val calls = Calls()
        val vm = viewModel(calls)

        vm.ensureLoaded(PlaylistTab.Tags)
        advanceUntilIdle()

        assertTrue(calls.list.isEmpty())
        assertTrue(vm.state.value.stateOf(PlaylistTab.Tags).items.isEmpty())
    }

    /**
     * 回归：未选分类的分类页签在空列表上被「滚到底」触发补加载，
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

    /** 选回「全部」只清空分类页签，不再请求一份和「最新」一样的列表。 */
    @Test
    fun selectingAllClearsListWithoutFetching() = runTest {
        val calls = Calls()
        val vm = viewModel(
            calls,
            pages = mutableMapOf("366-10000@1" to PageResult(listOf(summary("sport-1")), null)),
        )
        vm.selectTag(sport)
        advanceUntilIdle()
        val count = calls.list.size

        vm.selectTag(null)
        advanceUntilIdle()

        assertEquals("不应再发请求", count, calls.list.size)
        assertNull(vm.state.value.stateOf(PlaylistTab.Tags).tag)
        assertTrue(vm.state.value.stateOf(PlaylistTab.Tags).items.isEmpty())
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

    /** 回归：选了「运动」后杀进程重进，页签不能退回「全部」。 */
    @Test
    fun tagSelectionSurvivesRestart() = runTest {
        val memory = MemoryStore()
        viewModel(Calls(), tagStore = memoryTagStore(memory)).selectTag(sport)
        advanceUntilIdle()

        // 新 ViewModel 实例模拟进程重启。
        val restartedCalls = Calls()
        val restarted = viewModel(restartedCalls, tagStore = memoryTagStore(memory))
        advanceUntilIdle()

        assertEquals(sport, restarted.state.value.stateOf(PlaylistTab.Tags).tag)
        restarted.ensureLoaded(PlaylistTab.Tags)
        advanceUntilIdle()
        // 恢复出的标签要带进首次请求，否则列表不是这个分类的。
        assertEquals(sport, restartedCalls.list.last().second)
    }

    /** 选回「全部」后重启，应当保持未选状态而不是又筛回旧标签。 */
    @Test
    fun clearingTagSurvivesRestart() = runTest {
        val memory = MemoryStore()
        val vm = viewModel(Calls(), tagStore = memoryTagStore(memory))
        vm.selectTag(sport)
        advanceUntilIdle()
        vm.selectTag(null)
        advanceUntilIdle()

        val restarted = viewModel(Calls(), tagStore = memoryTagStore(memory))
        assertNull(restarted.state.value.stateOf(PlaylistTab.Tags).tag)
    }
}
