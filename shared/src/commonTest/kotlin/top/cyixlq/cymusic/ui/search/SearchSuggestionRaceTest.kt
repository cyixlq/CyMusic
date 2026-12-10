package top.cyixlq.cymusic.ui.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import top.cyixlq.cymusic.data.repository.SearchHistoryStore
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.SearchSuggestion

/**
 * 回归守卫：点搜索历史 / 热门搜索的词条后，**不能**再冒出联想列表。
 *
 * 真实缺陷形态：用户先输入「七」，防抖 250ms 后发出联想请求；请求在途时
 * 用户直接点了历史词「七里香」发起搜索。若这次在途的联想回包没被作废，
 * 它会把 `_suggestions` 重新填上，界面于是又弹回联想列表盖住结果。
 *
 * 因此 [SearchViewModel.searchSong] 必须让**所有在途联想**失效——不只是清空当前值。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchSuggestionRaceTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(
        suggestions: suspend (String) -> List<SearchSuggestion> = { kw ->
            listOf(SearchSuggestion(kw))
        },
    ) = SearchViewModel(
        suggestionsProvider = suggestions,
        hotWordsProvider = { emptyList() },
        historyStore = SearchHistoryStore(InMemoryStore()),
        songsProvider = { _, _ -> PageResult(emptyList(), null) },
        playlistsProvider = { _, _ -> PageResult(emptyList(), null) },
    )

    @Test
    fun clickingHistoryWordDropsInFlightSuggestions() = runTest(dispatcher) {
        val vm = viewModel()
        vm.ensureHotWords()

        // 1) 用户输入「七」→ 联想请求即将发出（防抖 250ms）。
        vm.onQueryChanged("七")
        // 只推进到防抖**已触发**、但请求结果尚未返回的时刻。
        advanceTimeBy(SearchViewModel.SUGGEST_DEBOUNCE_MILLIS + 1)

        // 2) 此刻点历史词发起搜索（模拟用户没等联想出结果）。
        vm.searchSong("七里香")

        // 3) 让所有挂起的协程跑完。
        advanceUntilIdle()

        assertEquals(
            emptyList(),
            vm.suggestions.value,
            "点历史词发起搜索后，联想列表必须保持为空（在途回包不能把它填回来）",
        )
        assertTrue(vm.hasSearched.value, "搜索后应处于「已搜索」态")
    }

    @Test
    fun clickingHotWordDropsInFlightSuggestions() = runTest(dispatcher) {
        val vm = viewModel()
        vm.ensureHotWords()

        vm.onQueryChanged("周杰")
        advanceTimeBy(SearchViewModel.SUGGEST_DEBOUNCE_MILLIS + 1)
        // 热搜词与历史词走同一个入口。
        vm.searchSong("周杰伦")
        advanceUntilIdle()

        assertEquals(emptyList(), vm.suggestions.value)
    }

    @Test
    fun suggestionsStillWorkForPlainTyping() = runTest(dispatcher) {
        // 负向保护：修复不能把正常的输入联想也干掉。
        val vm = viewModel()
        vm.onQueryChanged("七")
        advanceUntilIdle()
        assertTrue(
            vm.suggestions.value.isNotEmpty(),
            "普通输入（未发起搜索）仍应展示联想",
        )
    }

    private class InMemoryStore : top.cyixlq.cymusic.data.repository.StringStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
    }
}
