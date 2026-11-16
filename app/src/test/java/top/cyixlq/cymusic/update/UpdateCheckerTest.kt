package top.cyixlq.cymusic.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 检查更新的纯比较逻辑（[UpdateChecker.evaluate]）。
 *
 * 不依赖网络：只验证「code 大于当前 versionCode 才算有更新」这一判定，
 * 以及 UpdateAvailable 各字段（version/desc/url/must）的透传。
 */
class UpdateCheckerTest {

    private fun info(
        code: Int,
        version: String = "2.0.0.1",
        desc: String = "1. 测试",
        url: String = "mqqopensdkapi://bizAgent/qm/qr?url=x",
        must: Boolean = false,
    ) = VersionInfo(code, version, desc, url, must)

    @Test
    fun newerCodeMeansUpdateAvailable() {
        val result = UpdateChecker.evaluate(info(code = 20001), currentVersionCode = 20000)
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val update = result as UpdateCheckResult.UpdateAvailable
        assertEquals("2.0.0.1", update.version)
        assertEquals("1. 测试", update.desc)
        assertEquals("mqqopensdkapi://bizAgent/qm/qr?url=x", update.url)
        assertEquals(false, update.must)
    }

    @Test
    fun sameCodeMeansUpToDate() {
        val result = UpdateChecker.evaluate(info(code = 20000), currentVersionCode = 20000)
        assertEquals(UpdateCheckResult.UpToDate, result)
    }

    @Test
    fun olderCodeMeansUpToDate() {
        val result = UpdateChecker.evaluate(info(code = 19999), currentVersionCode = 20000)
        assertEquals(UpdateCheckResult.UpToDate, result)
    }

    @Test
    fun mustFlagIsPassedThrough() {
        val result = UpdateChecker.evaluate(info(code = 20001, must = true), currentVersionCode = 20000)
        val update = result as UpdateCheckResult.UpdateAvailable
        assertTrue(update.must)
    }
}
