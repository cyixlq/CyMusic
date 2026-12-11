package top.cyixlq.cymusic.update

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 回归守卫：一次「应用进入」只请求一次更新接口。
 *
 * 真实缺陷形态（Android）：`MainActivity` 没有声明 `configChanges`，转屏会重建
 * Activity、整套 Compose 组合重跑。检查更新原本写成
 * `LaunchedEffect(Unit) { checkUpdate() }`，于是**每转一次屏就再请求一次接口**，
 * 有更新就再弹一次弹框。用户要求「只在应用进入的时候检测一次」。
 *
 * 修复：会话（是否已请求 + 结果）放到进程级对象上，组合重建不会重置它。
 */
class UpdateCheckSessionTest {

    /** 模拟「转屏重建 Activity」：用同一个会话对象重新走一遍挂载逻辑。 */
    @Test
    fun repeatedMountOnlyRequestsOnce() = runTest {
        val session = UpdateCheckSession()
        var requests = 0
        val load: suspend () -> UpdateCheckResult? = {
            requests++
            UpdateCheckResult.UpToDate
        }

        // 首次进入。
        session.ensureChecked(load)
        // 转屏 → Activity 重建 → 组合重跑 → 再挂一次。
        session.ensureChecked(load)
        session.ensureChecked(load)

        assertEquals(1, requests, "同一进程内无论重建多少次，都只能请求一次更新接口")
    }

    /**
     * 转屏回到前台时，用户**还没处理**的弹框要保留（这是同一份结果，不是新请求）。
     */
    @Test
    fun resultSurvivesRemount() = runTest {
        val session = UpdateCheckSession()
        val result = UpdateCheckResult.UpdateAvailable(
            version = "2.1.0",
            desc = "有更新",
            url = UpdateFallback.url,
            must = false,
        )
        session.ensureChecked { result }

        // 重建后仍然读同一份结果，请求不会重发。
        var requests = 0
        session.ensureChecked { requests++; null }

        assertEquals(0, requests)
        assertEquals(result, session.result, "未处理的更新结果在重建后应保持可见")
    }

    /** 用户关掉弹框后，转屏回来不能再弹（否则等于「一转屏就出现一次」）。 */
    @Test
    fun dismissedResultStaysGoneAfterRemount() = runTest {
        val session = UpdateCheckSession()
        session.ensureChecked {
            UpdateCheckResult.UpdateAvailable("2.1.0", "有更新", UpdateFallback.url, false)
        }
        session.dismiss()
        assertNull(session.result)

        // 重建：不能重新弹，也不能重新请求。
        var requests = 0
        session.ensureChecked { requests++; null }

        assertNull(session.result, "已关闭的结果不应在转屏后重新出现")
        assertEquals(0, requests, "已关闭也不该再请求接口")
    }

    /** 检查失败同样只弹一次；用户选择关闭后不再回来。 */
    @Test
    fun failedCheckIsAlsoShownOnceAndDismissable() = runTest {
        val session = UpdateCheckSession()
        session.ensureChecked { UpdateCheckResult.CheckFailed }
        assertEquals(UpdateCheckResult.CheckFailed, session.result)

        session.dismiss()
        session.ensureChecked { UpdateCheckResult.CheckFailed }

        assertNull(session.result)
        assertTrue(session.started, "会话应记得自己已经发起过检查")
    }

    /** 新会话（新进程）要重新开始：`started` 不能跨实例共享。 */
    @Test
    fun newSessionStartsFresh() = runTest {
        val first = UpdateCheckSession()
        first.ensureChecked { UpdateCheckResult.UpToDate }
        assertTrue(first.started)

        val second = UpdateCheckSession()
        assertFalse(second.started, "新进程必须重新检查一次")

        var requests = 0
        second.ensureChecked { requests++; UpdateCheckResult.UpToDate }
        assertEquals(1, requests)
    }

    private object UpdateFallback {
        const val url = "https://example.com/update"
    }
}
