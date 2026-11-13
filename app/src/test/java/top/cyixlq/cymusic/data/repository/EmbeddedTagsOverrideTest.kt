package top.cyixlq.cymusic.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

/**
 * 文件内嵌标签覆盖媒体库字段。
 *
 * 需求：本地音乐文件里写了歌词、封面、歌手名、歌曲名时优先展示文件里的。
 * 这里固定「逐字段覆盖」的语义——文件没写某字段时仍要保留媒体库的值。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmbeddedTagsOverrideTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val coverStore = LocalCoverStore(context)

    private val mediaStoreSong = Song(
        platform = Platform.LOCAL,
        id = "42",
        name = "文件名兜底",
        artist = "未知艺术家",
        album = "媒体库专辑",
        duration = 180_000L,
        cover = "content://media/external/audio/albumart/7",
        availableQualities = emptyList(),
        localUri = "content://media/external/audio/media/42",
    )

    @Test
    fun embeddedTitleAndArtistWin() {
        val merged = mediaStoreSong.withEmbeddedTags(
            LocalSongTags(title = "甜甜的", artist = "周杰伦"),
            coverStore,
        )

        assertEquals("甜甜的", merged.name)
        assertEquals("周杰伦", merged.artist)
        // 文件没写专辑时保留媒体库的值。
        assertEquals("媒体库专辑", merged.album)
    }

    @Test
    fun embeddedAlbumOverridesMediaStore() {
        val merged = mediaStoreSong.withEmbeddedTags(
            LocalSongTags(album = "我很忙"),
            coverStore,
        )

        assertEquals("我很忙", merged.album)
        assertEquals("文件没写歌名时保留媒体库值", "文件名兜底", merged.name)
    }

    /** 内嵌封面落盘后，`cover` 指向本地文件，从而优先于媒体库的专辑封面。 */
    @Test
    fun embeddedCoverReplacesAlbumArt() {
        val merged = mediaStoreSong.withEmbeddedTags(
            LocalSongTags(coverBytes = byteArrayOf(1, 2, 3, 4)),
            coverStore,
        )

        val cover = merged.cover
        assertNotNull("写了内嵌封面就应该用本地文件地址", cover)
        assertTrue("应以 file:// 开头", cover!!.startsWith("file://"))
        assertTrue("文件应真实落盘", File(cover.removePrefix("file://")).exists())
        assertTrue(File(cover.removePrefix("file://")).readBytes().contentEquals(byteArrayOf(1, 2, 3, 4)))
    }

    /** 同一首歌重复扫描不应反复写盘（尺寸相同即复用）。 */
    @Test
    fun repeatedSaveOfSameBytesIsReused() {
        val first = coverStore.save("42", byteArrayOf(1, 2, 3))
        val second = coverStore.save("42", byteArrayOf(1, 2, 3))

        assertEquals(first, second)
    }

    @Test
    fun emptyCoverBytesAreIgnored() {
        assertNull(coverStore.save("42", ByteArray(0)))
    }

    @Test
    fun emptyTagsLeaveSongUntouched() {
        val merged = mediaStoreSong.withEmbeddedTags(LocalSongTags(), coverStore)

        assertEquals(mediaStoreSong, merged)
        assertTrue(LocalSongTags().isEmpty)
    }

    @Test
    fun tagsWithOnlyLyricStillCountAsNonEmpty() {
        val tags = LocalSongTags(rawLyric = "[00:01.00]词")

        assertTrue("只有歌词也要算读到了元信息", !tags.isEmpty)
        assertNull(tags.title)
    }
}
