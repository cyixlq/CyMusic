package top.cyixlq.cymusic.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 为「冷启动 + 关键用户旅程」生成 Baseline Profile。
 *
 * ## 覆盖哪些路径
 *
 * 只挑**每次启动都会走**或**高频交互**的路径——profile 的价值在于预热这些代码，
 * 把冷门路径也塞进去只会稀释收益（还受 1.5MB 上限约束）：
 *
 * 1. 冷启动到首页
 * 2. 四个页签切换 + 各滚一屏（`LazyColumn` 的测量与复用路径）
 * 3. 搜索页（输入框 + 历史/热搜区）
 *
 * ## 为什么不像以前那样「打开搜索页再返回」
 *
 * 搜索已经是**首页的一个页签**（`HomeTab.SEARCH`，见 `HomeScreen` 的 `HorizontalPager`），
 * 不再是压进返回栈的独立页面。因此：
 * - 没有「返回」可言——`pressBack` 在首页会直接结束 Activity，把后续旅程全打断；
 * - 进入方式与其它页签完全一样，就是点导航区的「搜索」。
 *
 * 脚本现在的做法是「点页签 → 滚一屏 → 点下一个页签」，全程不依赖返回栈。
 *
 * ## 为什么不点「播放」
 *
 * 播放链路依赖网络（音源解析）与音频设备，在 CI/无网环境下会超时，
 * 让 profile 生成变得不稳定。播放页的 composable 通过导航即可预热，
 * 真正的播放路径不纳入——收益不足以抵消不稳定。
 *
 * ## 前置条件（官方要求）
 *
 * - 设备须 **API 33+**，或已 root
 * - 生成时自动使用 `nonMinifiedRelease` 变体（插件处理，不受 debug 影响）
 *
 * 运行：
 * ```
 * ./gradlew :app:generateProReleaseBaselineProfile
 * ```
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startupAndCoreJourneys() = baselineProfileRule.collect(
        packageName = PACKAGE_NAME,
        // 启动路径纳入 Startup Profile：影响 DEX 布局，进一步加快冷启动。
        includeInStartupProfile = true,
        profileBlock = {
            // 冷启动到首帧。
            startActivityAndWait()
            device.wait(Until.hasObject(By.pkg(PACKAGE_NAME).depth(0)), TIMEOUT_MS)

            scrollEachTab()
        },
    )

    /**
     * 四个页签（歌单 / 榜单 / 搜索 / 我的）各切一次并滚一屏。
     *
     * 文案取自 `shared/src/commonMain/composeResources/values/strings.xml`
     * （`tab_playlists` / `tab_boards` / `search` / `tab_mine`），
     * 改 UI 文案时要同步这里——找不到元素不会让生成失败（下面都是可空调用），
     * 但那条路径就不会进入 profile。
     *
     * 顺序按导航区的排列走（歌单、榜单、搜索、我的），少一次横向跨页。
     */
    private fun MacrobenchmarkScope.scrollEachTab() {
        listOf(TAB_PLAYLISTS, TAB_BOARDS, TAB_SEARCH, TAB_MINE).forEach { tab ->
            if (!selectTab(tab)) return@forEach
            flingCurrentList()
        }
    }

    /**
     * 点导航区里的某个页签，并等该页内容出现。
     *
     * 搜索页要等占位文案（输入框在空查询时显示它）——只 `waitForIdle` 不够：
     * `HorizontalPager` 的相邻页会同时被组合，光看「页面不卡」无法确认已经真的切过去了。
     *
     * @return 是否点到了该页签。
     */
    private fun MacrobenchmarkScope.selectTab(label: String): Boolean {
        val node = device.findObject(By.text(label)) ?: return false
        node.click()
        device.waitForIdle()
        if (label == TAB_SEARCH) {
            // 搜索页首帧的标志就是那个自绘输入框的占位文案。
            device.wait(Until.hasObject(By.text(SEARCH_PLACEHOLDER)), TIMEOUT_MS)
            device.waitForIdle()
        }
        return true
    }

    /**
     * 滚一屏，让 `LazyColumn` / 竖向滚动容器的测量、复用与预取路径进入 profile。
     *
     * 不做 fling 回顶部：下一个页签的内容本来就从顶部开始渲染，
     * 回滚一次只是多走一遍相同的代码路径。
     */
    private fun MacrobenchmarkScope.flingCurrentList() {
        val list = device.findObject(By.scrollable(true)) ?: return
        list.fling(Direction.DOWN)
        device.waitForIdle()
    }

    private companion object {
        /** 与 `:app` 的 `applicationId` 一致（两个渠道共用同一个）。 */
        const val PACKAGE_NAME = "top.cyixlq.cymusic"

        /** 导航区文案，对应 `Res.string.tab_playlists` / `tab_boards` / `search` / `tab_mine`。 */
        const val TAB_PLAYLISTS = "歌单"
        const val TAB_BOARDS = "榜单"
        const val TAB_SEARCH = "搜索"
        const val TAB_MINE = "我的"

        /** `Res.string.pls_enter_song_name_to_search`，空查询时作为占位文案显示。 */
        const val SEARCH_PLACEHOLDER = "请输入歌曲名称进行搜索"

        const val TIMEOUT_MS = 5_000L
    }
}
