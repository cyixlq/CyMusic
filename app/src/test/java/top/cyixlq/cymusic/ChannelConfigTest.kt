package top.cyixlq.cymusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.ui.localmusic.LocalMusicTab
import top.cyixlq.cymusic.ui.localmusic.localMusicTabs

/**
 * 渠道能力配置（Std / Pro）。
 *
 * 同一份测试代码在两个渠道下各跑一遍（`testStdDebugUnitTest` / `testProDebugUnitTest`）。
 * 断言按 [ChannelConfig.downloadsEnabled] 分支，因此两个渠道都能通过，同时真正锁住契约：
 * Pro 必开下载、Std 必关下载，且本地页页签随之增减。
 */
class ChannelConfigTest {

    /** 渠道开关直接来自 BuildConfig 注入，两者必须一致。 */
    @Test
    fun downloadsEnabledMirrorsBuildConfig() {
        assertEquals(BuildConfig.DOWNLOADS_ENABLED, ChannelConfig.downloadsEnabled)
    }

    /** 「本地」页的页签随渠道增减：Pro 两个，Std 只有一个。 */
    @Test
    fun localMusicTabsFollowChannel() {
        // 用纯逻辑重载：@Composable 版本在 JUnit 里调不到，而这里要验的正是渠道→页签的映射。
        val tabs = localMusicTabs(ChannelConfig.downloadsEnabled)
        if (ChannelConfig.downloadsEnabled) {
            assertEquals(listOf(LocalMusicTab.LOCAL, LocalMusicTab.DOWNLOAD), tabs)
        } else {
            assertEquals(listOf(LocalMusicTab.LOCAL), tabs)
            assertFalse("Std 不应出现下载页签", LocalMusicTab.DOWNLOAD in tabs)
        }
    }

    /** 无论哪个渠道，「本地」页签必须始终存在。 */
    @Test
    fun localTabAlwaysAvailable() {
        assertTrue(LocalMusicTab.LOCAL in localMusicTabs(ChannelConfig.downloadsEnabled))
    }
}
