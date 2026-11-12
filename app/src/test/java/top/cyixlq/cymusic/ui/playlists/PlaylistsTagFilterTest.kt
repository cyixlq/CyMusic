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
 * 歌单页的标签筛选。
 *
 * 覆盖回归点：换标签要清空当前列表并从第 1 页重拉、标签要带进请求、
 * 选回「全部」要传 null、旧请求的回包不能覆盖新标签的数据、标签只拉一次。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistsTagFilterTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val sport = PlaylistTag(id = "366-10000", name = "运动", group = "场景")
    private val night = PlaylistTag(id = "354-10000", name = "睡眠", group = "场景")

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

    @Test
    fun selectingTagRefetchesFromFirstPageWithTag() = runTest {
        val calls = Calls()
        val vm = viewModel(
            calls,
            pages = mutableMapOf("366-10000@1" to PageResult(listOf(summary("sport-1")), null)),
        )
        vm.refresh(PlaylistSort.NEW)
        advanceUntilIdle()

        vm.selectTag(PlaylistSort.NEW, sport)
        advanceUntilIdle()

        assertEquals(Triple(PlaylistSort.NEW, sport, 1), calls.list.last())
        assertEquals(listOf("sport-1"), vm.state.value.stateOf(PlaylistSort.NEW).items.map { it.id })
        assertEquals(sport, vm.state.value.stateOf(PlaylistSort.NEW).tag)
    }

    @Test
    fun selectingAllPassesNullTag() = runTest {
        val calls = Calls()
        val vm = viewModel(calls)
        vm.selectTag(PlaylistSort.NEW, sport)
        advanceUntilIdle()
        vm.selectTag(PlaylistSort.NEW, null)
        advanceUntilIdle()

        assertNull(calls.list.last().second)
        assertNull(vm.state.value.stateOf(PlaylistSort.NEW).tag)
    }

    @Test
    fun selectingSameTagTwiceDoesNotRefetch() = runTest {
        val calls = Calls()
        val vm = viewModel(calls)
        vm.selectTag(PlaylistSort.NEW, sport)
        advanceUntilIdle()
        val count = calls.list.size
        vm.selectTag(PlaylistSort.NEW, sport)
        advanceUntilIdle()

        assertEquals(count, calls.list.size)
    }

    @Test
    fun tagsAreFetchedOnlyOnce() = runTest {
        val calls = Calls()
        val vm = viewModel(calls, tags = listOf(sport, night))
        vm.ensureTags(PlaylistSort.NEW)
        advanceUntilIdle()
        vm.ensureTags(PlaylistSort.NEW)
        advanceUntilIdle()

        assertEquals(1, calls.tagCalls)
        assertEquals(listOf(sport, night), vm.state.value.tagsOf(PlaylistSort.NEW))
        assertTrue(vm.state.value.tagsLoaded(PlaylistSort.NEW))
    }

    @Test
    fun tagSelectionIsPerSortAndDoesNotLeakToOtherTab() = runTest {
        val calls = Calls()
        val vm = viewModel(calls)
        vm.selectTag(PlaylistSort.NEW, sport)
        advanceUntilIdle()

        assertNull(vm.state.value.stateOf(PlaylistSort.HOT).tag)
        assertTrue(vm.state.value.stateOf(PlaylistSort.HOT).items.isEmpty())
    }

    @Test
    fun selectingTagResetsPreviousItemsImmediately() = runTest {
        val calls = Calls()
        val vm = viewModel(
            calls,
            pages = mutableMapOf("@1" to PageResult(listOf(summary("all-1")), null)),
        )
        vm.refresh(PlaylistSort.NEW)
        advanceUntilIdle()
        assertEquals(listOf("all-1"), vm.state.value.stateOf(PlaylistSort.NEW).items.map { it.id })

        // 换标签后旧列表必须立刻清空，避免用户看到上一个标签的数据。
        vm.selectTag(PlaylistSort.NEW, sport)
        assertTrue(vm.state.value.stateOf(PlaylistSort.NEW).items.isEmpty())
    }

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
        vm.selectTag(PlaylistSort.NEW, sport)
        advanceUntilIdle()
        vm.loadMore(PlaylistSort.NEW)
        advanceUntilIdle()

        assertEquals(Triple(PlaylistSort.NEW, sport, 2), calls.list.last())
        assertEquals(listOf("s1", "s2"), vm.state.value.stateOf(PlaylistSort.NEW).items.map { it.id })
    }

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
        vm.selectTag(PlaylistSort.NEW, sport)
        advanceUntilIdle()
        assertEquals(sport, vm.state.value.stateOf(PlaylistSort.NEW).tag)

        vm.refresh(PlaylistSort.NEW)
        advanceUntilIdle()

        assertEquals(sport, calls.list.last().second)
        assertEquals(listOf("ok"), vm.state.value.stateOf(PlaylistSort.NEW).items.map { it.id })
    }

    /** 回归：选了「最新-跑步」后杀进程重进，页签不能退回「最新」。 */
    @Test
    fun tagSelectionSurvivesRestart() = runTest {
        val memory = MemoryStore()
        val calls = Calls()
        viewModel(calls, tagStore = memoryTagStore(memory))
            .selectTag(PlaylistSort.NEW, sport)
        advanceUntilIdle()

        // 新 ViewModel 实例模拟进程重启。
        val restartedCalls = Calls()
        val restarted = viewModel(restartedCalls, tagStore = memoryTagStore(memory))
        advanceUntilIdle()

        assertEquals(sport, restarted.state.value.stateOf(PlaylistSort.NEW).tag)
        restarted.ensureLoaded(PlaylistSort.NEW)
        advanceUntilIdle()
        // 恢复出的标签要带进首次请求，否则列表还是全量数据。
        assertEquals(Triple(PlaylistSort.NEW, sport, 1), restartedCalls.list.last())
    }

    /** 选回「全部」后重启，应当保持「最新」而不是又筛回旧标签。 */
    @Test
    fun clearingTagSurvivesRestart() = runTest {
        val memory = MemoryStore()
        val calls = Calls()
        val vm = viewModel(calls, tagStore = memoryTagStore(memory))
        vm.selectTag(PlaylistSort.NEW, sport)
        advanceUntilIdle()
        vm.selectTag(PlaylistSort.NEW, null)
        advanceUntilIdle()

        val restarted = viewModel(Calls(), tagStore = memoryTagStore(memory))
        assertNull(restarted.state.value.stateOf(PlaylistSort.NEW).tag)
    }
}
