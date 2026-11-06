package top.cyixlq.cymusic.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MusicInfoTest {

    private val kgExtra = mapOf(
        "hash" to "172BD68AAA7B4CBBE7D771661D62A8AF",
        "hash_320" to "ABCDEF0123456789ABCDEF0123456789",
    )

    private fun kgSong(): Song = Song(
        platform = Platform.KG,
        id = "90116413",
        name = "干得漂亮",
        artist = "测试",
        album = null,
        duration = 200_000L,
        cover = null,
        availableQualities = listOf(Quality.K128, Quality.K320),
        extra = kgExtra,
    )

    @Test
    fun kgQualityCarriesItsOwnHash() {
        val info = buildMusicInfo(kgSong())
        val typed = info.getJSONObject("_types")
        assertEquals("172BD68AAA7B4CBBE7D771661D62A8AF", typed.getJSONObject("128k").getString("hash"))
        assertEquals("ABCDEF0123456789ABCDEF0123456789", typed.getJSONObject("320k").getString("hash"))
    }

    @Test
    fun kgPlaybackIdStaysAudioIdNotHash() {
        val info = buildMusicInfo(kgSong())
        assertEquals("90116413", info.getString("songmid"))
    }

    @Test
    fun nonKgPlatformDoesNotGetHashFromKgKeys() {
        val wy = kgSong().copy(platform = Platform.WY, extra = kgExtra)
        val typed = buildMusicInfo(wy).getJSONObject("_types")
        assertFalse(typed.getJSONObject("128k").has("hash"))
    }

    @Test
    fun kgFlacUsesHashFlagAndHighUsesHashHigh() {
        val song = kgSong().copy(
            availableQualities = listOf(Quality.FLAC, Quality.FLAC24),
            extra = mapOf("hash_flac" to "FLAC_HASH", "hash_high" to "HIGH_HASH"),
        )
        val typed = buildMusicInfo(song).getJSONObject("_types")
        assertEquals("FLAC_HASH", typed.getJSONObject("flac").getString("hash"))
        assertEquals("HIGH_HASH", typed.getJSONObject("flac24bit").getString("hash"))
    }
}
