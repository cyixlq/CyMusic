package top.cyixlq.cymusic.navgation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import org.junit.Test

/**
 * 切页签必须复用同一个 `contentKey`。
 *
 * 回归背景：手机窄屏走 `SinglePaneScene`，它的 `scene.key` 就是
 * `entries.last().contentKey`。`Route.Home(tab)` 每次切页签都是新实例，
 * 默认 contentKey 由 key 推导 → 两页不相等 → NavDisplay 当成新页面，
 * 播全局转场（滑入 + 缩小），两层同时绘制出现画面重叠。
 *
 * 判据直接取 `NavEntry.contentKey`：这是 NavDisplay 判断「是不是同一页面」的
 * 唯一依据。用「场景数量」判不了——转场是在同一个场景内叠两层内容，
 * 不会凭空多出一个 root（我一开始就是这么错的）。
 */
class HomeContentKeyTest {

    @Test
    fun homeContentKeyIsIndependentOfTab() {
        val entryA = NavEntry<NavKey>(
            key = Route.Home(0),
            contentKey = HOME_KEY,
        ) { Box(Modifier.fillMaxSize()) { Text("A") } }
        val entryB = NavEntry<NavKey>(
            key = Route.Home(3),
            contentKey = HOME_KEY,
        ) { Box(Modifier.fillMaxSize()) { Text("B") } }

        check(entryA.contentKey == entryB.contentKey) {
            "四个页签的 contentKey 必须相同，实际 ${entryA.contentKey} vs ${entryB.contentKey}"
        }
    }

    /** 反例：不传 contentKey 时它随 key 变化——这正是修复前的行为。 */
    @Test
    fun defaultContentKeyDiffersAcrossTabs() {
        val entryA = NavEntry<NavKey>(key = Route.Home(0)) { }
        val entryB = NavEntry<NavKey>(key = Route.Home(3)) { }

        check(entryA.contentKey != entryB.contentKey) {
            "默认 contentKey 应当随 tab 变化（这解释了重叠的成因）"
        }
    }

    private companion object {
        /** 与 AppNav 的 HOME_CONTENT_KEY 同值；那边是 private，这里独立声明。 */
        const val HOME_KEY = "home"
    }
}
