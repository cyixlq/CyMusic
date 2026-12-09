package top.cyixlq.cymusic.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.MacrobenchmarkScope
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
 * 2. 三个页签切换 + 各滚一屏（`LazyColumn` 的测量与复用路径）
 * 3. 搜索页（输入框 + 建议列表）
 * 4. 返回栈（保证返回路径也被记录）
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
            openSearchAndBack()
        },
    )

    /**
     * 三个页签各切一次并滚一屏。
     *
     * 文案取自 `shared/src/commonMain/composeResources/values/strings.xml`，
     * 改 UI 文案时要同步这里——找不到元素不会让生成失败（下面都是可空调用），
     * 但那条路径就不会进入 profile。
     */
    private fun MacrobenchmarkScope.scrollEachTab() {
        listOf("榜单", "我的", "歌单").forEach { tab ->
            val node = device.findObject(By.text(tab)) ?: return@forEach
            node.click()
            device.waitForIdle()

            // 滚一屏，让 LazyColumn 的测量/复用/预取路径进入 profile。
            device.findObject(By.scrollable(true))?.let { list ->
                list.fling(Direction.DOWN)
                device.waitForIdle()
                list.fling(Direction.UP)
                device.waitForIdle()
            }
        }
    }

    /** 打开搜索页再返回——覆盖导航与输入框构建路径。 */
    private fun MacrobenchmarkScope.openSearchAndBack() {
        val searchEntry = device.findObject(By.text("搜索")) ?: return
        searchEntry.click()
        device.waitForIdle()
        // 等搜索页真正出现（输入框可交互），再返回。
        device.wait(Until.hasObject(By.clazz("android.widget.EditText")), TIMEOUT_MS)

        device.pressBack()
        device.waitForIdle()
    }

    private companion object {
        /** 与 `:app` 的 `applicationId` 一致（两个渠道共用同一个）。 */
        const val PACKAGE_NAME = "top.cyixlq.cymusic"

        const val TIMEOUT_MS = 5_000L
    }
}
