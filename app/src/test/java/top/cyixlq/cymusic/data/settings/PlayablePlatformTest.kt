package top.cyixlq.cymusic.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.platform.PlatformRegistry

/**
 * 可播放平台约束（技术方案 9.0）。
 *
 * `wy` 与 `mg` 的数据层可用但 `musicUrl` 失败，因此不出现在设置的可选项里；
 * 历史设置中若存过这两个值，读取时必须回退到酷我。
 */
class PlayablePlatformTest {

    private class MemoryStore : StringStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
    }

    @Test
    fun playableContainsOnlyPlatformsWhoseMusicUrlWorks() {
        assertEquals(listOf(Platform.KW, Platform.KG, Platform.TX), PlatformRegistry.playable)
        assertFalse(Platform.WY in PlatformRegistry.playable)
        assertFalse(Platform.MG in PlatformRegistry.playable)
    }

    @Test
    fun allPlayablePlatformsAreAlsoImplemented() {
        PlatformRegistry.playable.forEach { platform ->
            assertTrue("$platform 应在平台注册表中", PlatformRegistry.find(platform) != null)
        }
    }

    @Test
    fun storedUnplayablePlatformFallsBackToKuwo() {
        val store = MemoryStore()
        val settings = SettingsStore(store)
        store.putString("settings.platform", "wy")
        assertEquals(Platform.KW, settings.platform())

        store.putString("settings.platform", "mg")
        assertEquals(Platform.KW, settings.platform())
    }

    @Test
    fun storingUnplayablePlatformIsRejected() {
        val settings = SettingsStore(MemoryStore())
        settings.putPlatform(Platform.WY)
        assertEquals(Platform.KW, settings.platform())
    }

    @Test
    fun playablePlatformsRoundTrip() {
        val settings = SettingsStore(MemoryStore())
        PlatformRegistry.playable.forEach { platform ->
            settings.putPlatform(platform)
            assertEquals(platform, settings.platform())
        }
    }
}
