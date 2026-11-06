package top.cyixlq.cymusic.ui.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

class DownloadQualityViewModelTest {

    private fun song(qualities: List<Quality>) = Song(
        platform = Platform.KW,
        id = "228908",
        name = "晴天",
        artist = "周杰伦",
        album = null,
        duration = 269_000L,
        cover = null,
        availableQualities = qualities,
    )

    @Test
    fun candidatesFollowDeclaredOrderHighToLow() {
        val vm = DownloadQualityViewModel(
            song(listOf(Quality.FLAC, Quality.K320, Quality.K128)),
        )
        assertEquals(listOf(Quality.FLAC, Quality.K320, Quality.K128), vm.qualities)
    }

    @Test
    fun flac24bitIsFilteredOutByAvailableQualities() {
        val vm = DownloadQualityViewModel(
            song(listOf(Quality.FLAC24, Quality.FLAC, Quality.K320)),
        )
        assertTrue(Quality.FLAC24 !in vm.qualities)
        assertEquals(listOf(Quality.FLAC, Quality.K320), vm.qualities)
    }

    @Test
    fun emptyDeclaredFallsBackToAvailableQualities() {
        val vm = DownloadQualityViewModel(song(emptyList()))
        assertEquals(listOf(Quality.FLAC, Quality.K320, Quality.K128), vm.qualities)
    }

    @Test
    fun selectedQualityIsRecorded() {
        val vm = DownloadQualityViewModel(song(emptyList()))
        vm.select(Quality.K320)
        assertEquals(
            DownloadUiState.PendingImplementation(Quality.K320),
            vm.state.value,
        )
    }
}
