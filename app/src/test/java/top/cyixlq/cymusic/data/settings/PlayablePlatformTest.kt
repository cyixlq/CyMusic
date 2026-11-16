package top.cyixlq.cymusic.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.platform.PlatformRegistry

/**
 * 可播放平台约束（技术方案 9.0）。
 *
 * 五个平台（kw/kg/tx/wy/mg）的数据层与 `musicUrl` 均可用，全部出现在设置的可选项里；
 * 历史设置中若存过不可播放的平台值（如 `local`），读取时必须回退到酷我。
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
    fun playableContainsAllFivePlatforms() {
        assertEquals(
            listOf(Platform.KW, Platform.KG, Platform.TX, Platform.WY, Platform.MG),
            PlatformRegistry.playable,
        )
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
        store.putString("settings.platform", "local")
        assertEquals(Platform.KW, settings.platform())
    }

    @Test
    fun storingUnplayablePlatformIsRejected() {
        val settings = SettingsStore(MemoryStore())
        settings.putPlatform(Platform.LOCAL)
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
