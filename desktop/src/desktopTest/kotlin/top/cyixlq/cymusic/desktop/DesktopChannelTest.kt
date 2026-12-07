package top.cyixlq.cymusic.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 渠道常量自洽性。
 *
 * `DesktopChannel` 由 Gradle 生成（见 `desktop/build.gradle.kts` 的
 * `generateChannelSource`）。单测构建不带 `-Pchannel`，因此默认是 **pro**。
 *
 * 这里锁的不是「现在是不是 pro」，而是**两个常量之间的对应关系**：
 * 将来有人给生成模板加渠道、或手改了 `DOWNLOADS_ENABLED` 的判定条件，
 * 只要 `NAME` 与 `DOWNLOADS_ENABLED` 出现不一致就会在这里失败。
 */
class DesktopChannelTest {

    /** 渠道名只能是已知的两档。 */
    @Test
    fun nameIsKnownChannel() {
        assert(DesktopChannel.NAME == "std" || DesktopChannel.NAME == "pro") {
            "未知渠道名：${DesktopChannel.NAME}"
        }
    }

    /**
     * 下载能力必须由渠道名唯一决定：`pro` ⇔ 开放下载。
     *
     * 写成等价断言（而不是 `assertEquals(true, ...)`）是为了这条用例在
     * 两个渠道下都成立——才能跟着 `-Pchannel=std` 的构建一起跑。
     */
    @Test
    fun downloadsEnabledFollowsChannelName() {
        assertEquals(
            "DOWNLOADS_ENABLED 与 NAME 不一致：渠道 ${DesktopChannel.NAME}",
            DesktopChannel.NAME == "pro",
            DesktopChannel.DOWNLOADS_ENABLED,
        )
    }
}
