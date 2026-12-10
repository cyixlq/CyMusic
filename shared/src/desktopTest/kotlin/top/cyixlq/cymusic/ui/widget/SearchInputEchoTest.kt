package top.cyixlq.cymusic.ui.widget

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.runSkikoComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 回归守卫：外部改变 `query` 时，不能把这次改动回传给 `onQueryChange`。
 *
 * ## 真实缺陷（QA #21）
 *
 * 点搜索历史 / 热搜会调 `searchSong(word)`，它把查询词写进 ViewModel；
 * `SearchInput` 收到新的 `query` 后把文字同步进内部的 `TextFieldState`。
 * 迁移到 `TextFieldState` 之后，这一步会触发 `snapshotFlow`，
 * 把**外部**的改动当成用户输入回传，调用方随即重新请求联想——
 * 刚收起的联想列表又冒出来盖住搜索结果。
 *
 * 修复思路：外部同步前记下「待确认的外部值」，`snapshotFlow` 收到相同值时跳过回调。
 * 本测试用真实 Compose 运行验证这条语义。
 */
@OptIn(ExperimentalTestApi::class)
class SearchInputEchoTest {

    @Test
    fun externalQueryChangeDoesNotEchoBack() = runSkikoComposeUiTest {
        var query by mutableStateOf("")
        val changes = mutableListOf<String>()

        setContent {
            SearchInput(
                query = query,
                onQueryChange = { changes += it },
                placeholder = "搜索",
            )
        }
        waitForIdle()
        changes.clear()

        // 模拟「点了搜索历史里的词」：外部直接把 query 设成新词。
        query = "七里香"
        waitForIdle()

        assertEquals(
            emptyList(),
            changes,
            "外部改变 query 不应回传 onQueryChange（否则会重新触发联想请求）",
        )
    }

    @Test
    fun externalChangeStillUpdatesDisplayedText() = runSkikoComposeUiTest {
        // 负向保护：修复不能把「外部同步文字」本身弄坏——
        // 点历史词后输入框必须显示那个词。
        var query by mutableStateOf("")
        setContent {
            SearchInput(
                query = query,
                onQueryChange = {},
                placeholder = "搜索",
            )
        }
        waitForIdle()
        query = "七里香"
        waitForIdle()

        // 输入框里应该能看到这个词。
        val nodes = onAllNodesWithText("七里香").fetchSemanticsNodes()
        kotlin.test.assertTrue(
            nodes.isNotEmpty(),
            "外部设置的查询词应显示在输入框里",
        )
    }
}
