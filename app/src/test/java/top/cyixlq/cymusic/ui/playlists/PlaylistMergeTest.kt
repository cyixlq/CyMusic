package top.cyixlq.cymusic.ui.playlists

import org.junit.Assert.assertEquals
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSummary

class PlaylistMergeTest {

    private fun playlist(id: String) = PlaylistSummary(
        platform = Platform.TX,
        id = id,
        name = "歌单$id",
        cover = null,
        author = "",
        playCount = 0L,
        favoriteCount = null,
        songCount = 0,
        description = null,
    )

    @Test
    fun duplicateAcrossPagesKeepsFirstOccurrence() {
        val firstPage = listOf(playlist("1"), playlist("2"))
        val nextPage = listOf(playlist("2"), playlist("3"))
        val merged = (firstPage + nextPage).distinctBy { it.id }
        assertEquals(listOf("1", "2", "3"), merged.map { it.id })
    }

    @Test
    fun duplicateInsideSinglePageIsRemoved() {
        val page = listOf(playlist("7"), playlist("7"), playlist("8"))
        assertEquals(listOf("7", "8"), page.distinctBy { it.id }.map { it.id })
    }
}
