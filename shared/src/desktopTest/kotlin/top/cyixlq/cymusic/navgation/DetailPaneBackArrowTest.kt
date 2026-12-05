package top.cyixlq.cymusic.navgation

import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import org.junit.Test

/**
 * `isDetailPane()` 的唯一职责：**双窗格时详情页不显示返回箭头**。
 *
 * 直接用真实的 `ListDetailSceneStrategy` + `NavDisplay` 搭一个最小场景，
 * 不渲染任何真实页面——真实页面依赖十几个 CompositionLocal，搭全套代价过高，
 * 而这里要钉的是「场景作用域在不在、窗格是不是两栏」，与页面内容无关。
 *
 * 探针 Composable 把 `isDetailPane()` 的结果渲染成文本，按窗口宽度断言：
 * - 宽屏（1280px，`maxHorizontalPartitions >= 2`）→ 两个窗格都展开 → 详情窗格
 * - 窄屏（360px，单栏）→ false → 详情页就是整屏，箭头必须留着
 *
 * 这是「窄屏仍显示返回箭头」这条产品规则的回归闸门：把 `isDetailPane()` 改成
 * 恒 true、或让它按窗口宽度而不是窗格状态判断，窄屏那条会失败。
 */
@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3AdaptiveApi::class)
class DetailPaneBackArrowTest {

    /** 探针内容：把 `isDetailPane()` 的结果写成文本，供语义断言读取。 */
    @Composable
    private fun Probe() {
        Text(if (isDetailPane()) "detail-pane" else "single-pane")
    }

    /** 组合一个「列表 + 详情」的栈，详情窗格里放探针，返回探针渲染出的文本。 */
    private fun ComposeUiTest.probe(): String {
        setContent {
            // 用朴素构造器而不是 `rememberNavBackStack`：后者在非 Android 端要求
            // 手写 `SavedStateConfiguration`（见 `AppNav.routeSavedStateConfiguration`），
            // 而这里只需要一个能挂两页的栈，不涉及进程重建。
            val backStack = remember { NavBackStack<NavKey>(Route.Home(), Route.Settings) }
            val strategy = rememberListDetailSceneStrategy<NavKey>()
            NavDisplay<NavKey>(
                backStack = backStack,
                sceneStrategies = listOf(strategy),
                onBack = {},
                entryProvider = { key ->
                    when (key) {
                        is Route.Home -> NavEntry(
                            key = key,
                            metadata = ListDetailSceneStrategy.listPane(),
                        ) { Text("list") }

                        else -> NavEntry(
                            key = key,
                            metadata = ListDetailSceneStrategy.detailPane(),
                        ) { Probe() }
                    }
                },
            )
        }
        waitForIdle()
        val detail = onAllNodes(hasText("detail-pane")).fetchSemanticsNodes().isNotEmpty()
        return if (detail) "detail-pane" else "single-pane"
    }

    /** 宽屏：列表与详情并排，返回箭头多余。 */
    @Test
    fun wideWindowIsDetailPane() {
        runSkikoComposeUiTest(size = androidx.compose.ui.geometry.Size(1280f, 800f)) {
            val result = probe()
            check(result == "detail-pane") { "宽屏双窗格应判定为详情窗格，实际：$result" }
        }
    }

    /** 窄屏：详情页占满整屏，`isDetailPane()` 必须是 false（箭头留着）。 */
    @Test
    fun narrowWindowIsNotDetailPane() {
        runSkikoComposeUiTest(size = androidx.compose.ui.geometry.Size(360f, 800f)) {
            val result = probe()
            check(result == "single-pane") { "窄屏单栏不应判定为详情窗格，实际：$result" }
        }
    }
}
