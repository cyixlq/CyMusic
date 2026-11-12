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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import top.cyixlq.cymusic.data.repository.SearchHistoryStore
import top.cyixlq.cymusic.data.repository.StringStore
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

    private fun viewModel(calls: Calls, results: Map<String, List<SearchSuggestion>> = emptyMap()) =
        SearchViewModel(
            suggestionsProvider = { keyword ->
                calls.keywords += keyword
                results[keyword].orEmpty()
            },
            historyStore = memoryHistory(),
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
            historyStore = memoryHistory(),
        )

        vm.onQueryChanged("七")
        advanceTimeBy(300)      // 让"七"发出请求
        vm.onQueryChanged("七里香")
        advanceUntilIdle()      // 两个请求都完成

        assertEquals(listOf("新结果"), vm.suggestions.value.map { it.keyword })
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
            historyStore = memoryHistory(),
        )

        vm.onQueryChanged("七里")
        advanceUntilIdle()

        assertTrue(vm.suggestions.value.isEmpty())
    }
}
