package top.cyixlq.cymusic.ui.res

import kotlin.test.Test
import kotlin.test.assertEquals
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.quality_320k
import top.cyixlq.cymusic.resources.quality_128k
import top.cyixlq.cymusic.resources.quality_flac
import top.cyixlq.cymusic.resources.platform_kw
import top.cyixlq.cymusic.resources.tab_playlists

class ResourceLabelsTest {

    @Test
    fun qualityMapsToDistinctResources() {
        assertEquals(Res.string.quality_320k, qualityLabelOf(Quality.K320))
        assertEquals(Res.string.quality_128k, qualityLabelOf(Quality.K128))
        assertEquals(Res.string.quality_flac, qualityLabelOf(Quality.FLAC))
        assertEquals(Res.string.quality_flac, qualityLabelOf(Quality.FLAC24))
    }

    @Test
    fun platformMapsToItsOwnResource() {
        assertEquals(Res.string.platform_kw, platformLabelOf(Platform.KW))
    }

    @Test
    fun unknownTabFallsBackToPlaylists() {
        assertEquals(Res.string.tab_playlists, homeTabTitleOf(999))
    }
}
