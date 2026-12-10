package top.cyixlq.cymusic.ui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import top.cyixlq.cymusic.ui.home.shouldReportSwipe

/**
 * 滑动分页 → 路由回报的判定。
 *
 * 真实缺陷：`snapshotFlow` 的 effect 以 `pagerState` 为 key（稳定对象），只启动一次，
 * 闭包捕获的是首次组合时的 `tab`。首次停在搜索页（2）时，滑到我的（3）能回报，
 * 再滑回搜索（2）却因 `2 != 2` 为 false 而不回报 —— 导航栏高亮就卡在「我的」。
 *
 * 修复用 `rememberUpdatedState` 让闭包读到最新 `tab`；这里钉住判定本身：
 * 只要目标页与当前页签不同就必须回报。
 */
class HomeTabSyncTest {

    @Test
    fun reportsWhenSwipeLandsOnDifferentTab() {
        // 当前高亮搜索(2)，滑到我的(3) → 必须回报。
        assertTrue(shouldReportSwipe(page = 3, currentTab = 2))
    }

    @Test
    fun reportsWhenSwipeReturnsToTheInitiallySelectedTab() {
        // 这是原缺陷的精确形态：首次 tab=2，滑走后再滑回 2。
        // 若要「滑回时也回报」，判定必须基于**最新** tab。
        // 当前 tab 是 3（刚从 2 滑过来并已回报），再滑回 2 时 2 != 3 → 回报。
        assertTrue(shouldReportSwipe(page = 2, currentTab = 3))
    }

    @Test
    fun doesNotReportWhenAlreadyOnThatTab() {
        // 防止无意义的重组与路由写入。
        assertFalse(shouldReportSwipe(page = 2, currentTab = 2))
    }
}
