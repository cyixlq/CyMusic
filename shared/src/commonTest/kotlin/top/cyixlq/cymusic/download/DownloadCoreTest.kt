package top.cyixlq.cymusic.download

import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 下载核心的纯逻辑。
 *
 * 降级顺序是最容易写错的地方：候选必须只在歌曲声明的可用音质里挑，
 * 且「降级到最低档仍不可用」时按 向上回退一档 的规则走——这条在
 * Android 的 DownloadWorker 注释里叫 D5，两端共用同一份实现。
 */
class DownloadCoreTest {

    private fun song(vararg qualities: Quality) = Song(
        platform = Platform.KW,
        id = "s1",
        name = "歌",
        artist = "歌手",
        album = null,
        duration = 180_000,
        cover = null,
        availableQualities = qualities.toList(),
    )

    @Test
    fun noDowngradeKeepsOnlyPreferred() {
        val s = song(Quality.K128, Quality.K320, Quality.FLAC)
        assertEquals(listOf(Quality.K320), DownloadCore.candidatesFor(s, Quality.K320, allowDowngrade = false))
    }

    @Test
    fun downgradePrefersLowerQualitiesInOrder() {
        val s = song(Quality.K128, Quality.K320, Quality.FLAC)
        val candidates = DownloadCore.candidatesFor(s, Quality.FLAC, allowDowngrade = true)
        // FLAC 不可用时应先降到 320，再降到 128。
        assertEquals(listOf(Quality.FLAC, Quality.K320, Quality.K128), candidates)
    }

    @Test
    fun downgradeNeverProposesUndeclaredQuality() {
        // 枚举顺序是 FLAC24 → FLAC → K320 → K128（由高到低），
        // 首选 K320 时「更低」只有 K128；K128 已声明，所以候选就是它。
        val only128 = song(Quality.K128)
        assertEquals(
            listOf(Quality.K128),
            DownloadCore.candidatesFor(only128, Quality.K320, allowDowngrade = true),
        )
        // 首选已是最后一档（K128）、且声明里没有更高的：只能留在原地。
        val only128Again = song(Quality.K128)
        assertEquals(
            listOf(Quality.K128),
            DownloadCore.candidatesFor(only128Again, Quality.K128, allowDowngrade = true),
        )
        // 未声明的音质永远不会出现在候选里。
        assertFalse(Quality.FLAC in DownloadCore.candidatesFor(only128, Quality.K320, true))
    }

    @Test
    fun contentTypes() {
        assertTrue(DownloadCore.isAcceptableContentType("audio/mpeg"))
        assertTrue(DownloadCore.isAcceptableContentType("application/octet-stream"))
        assertTrue(DownloadCore.isAcceptableContentType(""))
        assertFalse(DownloadCore.isAcceptableContentType("text/html"))
    }

    @Test
    fun mimeTypeFollowsQuality() {
        assertEquals("audio/flac", DownloadCore.mimeTypeOf("flac"))
        assertEquals("audio/flac", DownloadCore.mimeTypeOf("flac24bit"))
        assertEquals("audio/mpeg", DownloadCore.mimeTypeOf("320k"))
        assertEquals("audio/mpeg", DownloadCore.mimeTypeOf("128k"))
    }

    @Test
    fun requestHeadersCarryPlayerIdentity() {
        val headers = DownloadCore.requestHeaders()
        // 缺了这些头，多数 CDN 会直接 reset（实测 car-lw.kuwo.cn）。
        assertTrue(headers.containsKey("User-Agent"))
        assertTrue(headers.containsKey("Sec-Ch-Ua"))
        assertTrue(headers.containsKey("Sec-Ch-Ua-Platform"))
    }
}
