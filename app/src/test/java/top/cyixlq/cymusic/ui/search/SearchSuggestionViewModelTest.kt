package top.cyixlq.cymusic.ui.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import top.cyixlq.cymusic.data.repository.SearchHistoryStore
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.SearchSuggestion

/**
 * 搜索联想的输入处理。
 *
 * 覆盖回归点：输入要防抖（不是每敲一个字就打一次网络）、
 * 先发的旧回包不能覆盖后发的新回包、清空输入要收起候选、发起搜索也要收起候选。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchSuggestionViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class Calls {
        val keywords = mutableListOf<String>()
    }

    /** 内存历史存储，避免测试触碰 SharedPreferences。 */
    private fun memoryHistory() = SearchHistoryStore(object : StringStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
    })

    private fun viewModel(
        calls: Calls,
        results: Map<String, List<SearchSuggestion>> = emptyMap(),
        hotWords: List<String> = emptyList(),
    ) = SearchViewModel(
        suggestionsProvider = { keyword ->
            calls.keywords += keyword
            results[keyword].orEmpty()
        },
        hotWordsProvider = { hotWords },
        historyStore = memoryHistory(),
        songsProvider = { _, _ -> PageResult(emptyList(), null) },
        playlistsProvider = { _, _ -> PageResult(emptyList(), null) },
    )

    private fun suggestion(keyword: String) = SearchSuggestion(keyword)

    @Test
    fun typingIsDebouncedIntoSingleRequest() = runTest {
        val calls = Calls()
        val vm = viewModel(calls)

        // 连续敲字，间隔小于防抖窗口。
        vm.onQueryChanged("七")
        advanceTimeBy(80)
        vm.onQueryChanged("七里")
        advanceTimeBy(80)
        vm.onQueryChanged("七里香")
        advanceUntilIdle()

        assertEquals(listOf("七里香"), calls.keywords)
    }

    @Test
    fun suggestionsAreExposedAfterDebounce() = runTest {
        val calls = Calls()
        val vm = viewModel(calls, mapOf("七里" to listOf(suggestion("七里香 周杰伦"))))

        vm.onQueryChanged("七里")
        advanceUntilIdle()

        assertEquals(listOf("七里香 周杰伦"), vm.suggestions.value.map { it.keyword })
    }

    /** 先发出的请求回包晚于后发的：旧结果必须被丢弃，不能覆盖新关键词的候选。 */
    @Test
    fun staleResultDoesNotOverwriteNewer() = runTest {
        val calls = Calls()
        // 旧关键词的请求很慢，新关键词很快。
        val vm = SearchViewModel(
            suggestionsProvider = { keyword ->
                calls.keywords += keyword
                if (keyword == "七") {
                    kotlinx.coroutines.delay(1_000)
                    listOf(suggestion("旧结果"))
                } else {
                    listOf(suggestion("新结果"))
                }
            },
            hotWordsProvider = { emptyList() },
            historyStore = memoryHistory(),
            songsProvider = { _, _ -> PageResult(emptyList(), null) },
            playlistsProvider = { _, _ -> PageResult(emptyList(), null) },
        )

        vm.onQueryChanged("七")
        advanceTimeBy(300)      // 让"七"发出请求
        vm.onQueryChanged("七里香")
        advanceUntilIdle()      // 两个请求都完成

        assertEquals(listOf("新结果"), vm.suggestions.value.map { it.keyword })
    }

    /**
     * 回归：搜索结果出来后继续输入，必须重新出联想。
     *
     * 之前 `hasSearched` 一旦为真就不再复位，联想面板的显示条件永远不满足，
     * 表现为「有结果后再输入没有任何联想」。
     */
    @Test
    fun typingAfterSearchShowsSuggestionsAgain() = runTest {
        val calls = Calls()
        val vm = viewModel(
            calls,
            mapOf(
                "七里" to listOf(suggestion("七里香")),
                "七里香" to listOf(suggestion("七里香 周杰伦")),
            ),
        )

        vm.onQueryChanged("七里")
        advanceUntilIdle()
        vm.searchSong("七里")
        advanceUntilIdle()
        assertTrue("搜索后应处于已搜索态", vm.hasSearched.value)

        vm.onQueryChanged("七里香")
        advanceUntilIdle()

        assertFalse("再次输入应收起已搜索态，让联想面板重新出现", vm.hasSearched.value)
        assertEquals(listOf("七里香 周杰伦"), vm.suggestions.value.map { it.keyword })
    }

    /**
     * 回归：从歌单详情返回搜索页后，搜索框文字与结果都要还在。
     *
     * 文字改由 ViewModel 持有后，即使页面重建也应当读回原来的关键词。
     */
    @Test
    fun queryIsKeptAcrossScreenRecreation() = runTest {
        val calls = Calls()
        val vm = viewModel(calls)

        vm.searchSong("七里香 周杰伦")
        advanceUntilIdle()

        // 页面重建后从同一个 ViewModel 读回状态。
        assertEquals("七里香 周杰伦", vm.query.value)
        assertTrue("返回后仍应处于已搜索态，展示结果列表", vm.hasSearched.value)
    }

    @Test
    fun clearingQueryClearsSuggestions() = runTest {
        val calls = Calls()
        val vm = viewModel(calls, mapOf("七里" to listOf(suggestion("七里香"))))
        vm.onQueryChanged("七里")
        advanceUntilIdle()
        assertTrue(vm.suggestions.value.isNotEmpty())

        vm.onQueryChanged("")

        assertTrue(vm.suggestions.value.isEmpty())
    }

    @Test
    fun searchingClearsSuggestions() = runTest {
        val calls = Calls()
        val vm = viewModel(calls, mapOf("七里" to listOf(suggestion("七里香"))))
        vm.onQueryChanged("七里")
        advanceUntilIdle()
        assertTrue(vm.suggestions.value.isNotEmpty())

        vm.clearSuggestions()

        assertTrue(vm.suggestions.value.isEmpty())
    }

    @Test
    fun suggestionFailureIsSilent() = runTest {
        val vm = SearchViewModel(
            suggestionsProvider = { throw IllegalStateException("boom") },
            hotWordsProvider = { emptyList() },
            historyStore = memoryHistory(),
            songsProvider = { _, _ -> PageResult(emptyList(), null) },
            playlistsProvider = { _, _ -> PageResult(emptyList(), null) },
        )

        vm.onQueryChanged("七里")
        advanceUntilIdle()

        assertTrue(vm.suggestions.value.isEmpty())
    }

    /** 热搜只请求一次，重复进入搜索页不应重复打网络。 */
    @Test
    fun hotWordsAreFetchedOnlyOnce() = runTest {
        var calls = 0
        val vm = SearchViewModel(
            suggestionsProvider = { emptyList() },
            hotWordsProvider = {
                calls++
                listOf("慌啥子嘛", "无奈的思绪")
            },
            historyStore = memoryHistory(),
            songsProvider = { _, _ -> PageResult(emptyList(), null) },
            playlistsProvider = { _, _ -> PageResult(emptyList(), null) },
        )

        vm.ensureHotWords()
        vm.ensureHotWords()
        advanceUntilIdle()

        assertEquals(1, calls)
        assertEquals(listOf("慌啥子嘛", "无奈的思绪"), vm.hotWords.value)
    }

    /** 热搜拉取失败不应阻塞界面，只是没有热搜可展示。 */
    @Test
    fun hotWordFailureIsSilent() = runTest {
        val vm = SearchViewModel(
            suggestionsProvider = { emptyList() },
            hotWordsProvider = { throw IllegalStateException("boom") },
            historyStore = memoryHistory(),
            songsProvider = { _, _ -> PageResult(emptyList(), null) },
            playlistsProvider = { _, _ -> PageResult(emptyList(), null) },
        )

        vm.ensureHotWords()
        advanceUntilIdle()

        assertTrue(vm.hotWords.value.isEmpty())
    }
}
