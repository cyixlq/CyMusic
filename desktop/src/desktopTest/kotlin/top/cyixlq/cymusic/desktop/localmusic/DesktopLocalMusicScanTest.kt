package top.cyixlq.cymusic.desktop.localmusic

import kotlinx.coroutines.test.runTest
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.ArtworkFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import java.io.File
import java.net.URI
import java.nio.file.Files

/**
 * 桌面本地扫描的目录遍历、标签读取与回退行为。
 *
 * 大部分用例用空文件：jaudiotagger 对空文件必然抛异常，正好覆盖
 * 「读不出标签也不能丢条目」这条分支，也不用往仓库里放样本音频。
 * 成功路径用**运行时合成的 MP3**（若干合法 MPEG 帧 + 写入的 ID3v2 标签与封面），
 * 不依赖任何二进制素材。
 */
class DesktopLocalMusicScanTest {

    private lateinit var tempRoot: File
    private lateinit var coversDir: File

    @Before
    fun setUp() {
        tempRoot = Files.createTempDirectory("cymusic-scan").toFile()
        coversDir = File(tempRoot, "covers")
    }

    @After
    fun tearDown() {
        // 扫描产生的临时文件都在自己建的目录下，整体删掉即可。
        tempRoot.deleteRecursively()
    }

    private fun newPlatform(vararg roots: File) = DesktopLocalMusicPlatform(
        roots = roots.toList(),
        coversDir = coversDir,
    )

    private fun touch(file: File): File {
        file.parentFile?.mkdirs()
        file.writeText("")
        return file
    }

    @Test
    fun onlyAudioExtensionsAreCollected() = runTest {
        touch(File(tempRoot, "a.mp3"))
        touch(File(tempRoot, "b.FLAC"))
        touch(File(tempRoot, "c.txt"))
        touch(File(tempRoot, "sub/d.m4a"))

        val songs = newPlatform(tempRoot).scan()

        // 扩展名大小写不敏感：b.FLAC 必须收进来。
        assertEquals(
            setOf("a", "b", "d"),
            songs.map { it.name }.toSet(),
        )
        assertTrue(songs.none { it.name == "c" })
        assertTrue(songs.all { it.platform == Platform.LOCAL })
        assertTrue(songs.all { it.localUri?.startsWith("file:") == true })
    }

    @Test
    fun idsAreStableAcrossScans() = runTest {
        touch(File(tempRoot, "one.mp3"))
        touch(File(tempRoot, "two.flac"))

        val platform = newPlatform(tempRoot)
        val first = platform.scan()
        val second = platform.scan()

        assertEquals(first.size, second.size)
        assertEquals(first.map { it.id }, second.map { it.id })
        // 两首不同的歌不能共用 id。
        assertEquals(first.size, first.map { it.id }.toSet().size)
        // id 是 sha1 前 16 位。
        assertTrue(first.all { it.id.length == 16 && it.id.all { c -> c in "0123456789abcdef" } })
    }

    @Test
    fun unreadableAudioFileStillYieldsEntryWithFilenameFallback() = runTest {
        // 空文件的标签读取必然失败（jaudiotagger 抛异常），时长与封面也只能回退。
        touch(File(tempRoot, "broken.mp3"))

        val songs = newPlatform(tempRoot).scan()

        assertEquals(1, songs.size)
        val song = songs.single()
        assertEquals("broken", song.name)
        assertEquals("", song.artist)
        assertEquals("", song.album)
        assertEquals(0L, song.duration)
        assertEquals(null, song.cover)
    }

    @Test
    fun missingRootsAreIgnored() = runTest {
        val platform = newPlatform(File(tempRoot, "does-not-exist"))

        assertTrue(platform.scan().isEmpty())
    }

    @Test
    fun nonAudioFileIsIgnoredEvenInsideNestedDir() = runTest {
        touch(File(tempRoot, "sub/deep/notes.txt"))
        touch(File(tempRoot, "sub/deep/real.ogg"))

        assertEquals(listOf("real"), newPlatform(tempRoot).scan().map { it.name })
    }

    @Test
    fun deleteFromDeviceRemovesFileAndReturnsTrue() = runTest {
        val file = touch(File(tempRoot, "gone.mp3"))
        val platform = newPlatform(tempRoot)
        val song = platform.scan().single()

        assertTrue(platform.deleteFromDevice(song, deleteFile = true))
        assertFalse(file.exists())
    }

    @Test
    fun deleteFromDeviceReturnsFalseForMissingFile() = runTest {
        val file = touch(File(tempRoot, "gone.mp3"))
        val platform = newPlatform(tempRoot)
        val song = platform.scan().single()
        // 先绕开平台直接删掉，模拟「文件已被外部移走」。
        file.delete()

        assertFalse(platform.deleteFromDevice(song, deleteFile = true))
    }

    @Test
    fun deleteFromDeviceWithDeleteFileFalseTouchesNothing() = runTest {
        val file = touch(File(tempRoot, "keep.mp3"))
        val platform = newPlatform(tempRoot)
        val song = platform.scan().single()

        assertFalse(platform.deleteFromDevice(song, deleteFile = false))
        assertTrue(file.exists())
    }

    @Test
    fun coverIsWrittenUnderCoversDirWhenPresent() {
        // 封面落盘是 reader 的职责，这里只验「目录按需创建、返回 file://」这条失败分支：
        // 空文件没有封面，coversDir 不该被创建。
        val reader = JaudioTaggerMetadataReader()
        val file = touch(File(tempRoot, "nocover.mp3"))

        val metadata = reader.read(file, coversDir)

        assertNotNull(metadata)
        assertEquals("nocover", metadata.title)
        assertEquals(null, metadata.coverUri)
        assertFalse(coversDir.exists())
    }

    /**
     * 成功路径：合成一首带 ID3v2 标签与内嵌封面的 MP3，验证字段与封面落盘。
     *
     * 帧头是合法的 MPEG1 Layer3 128kbps 44.1kHz，30 帧约 1 秒——
     * jaudiotagger 要靠帧头算时长，只有 ID3 标签没有音频帧它是读不出来的。
     */
    @Test
    fun tagsAndEmbeddedCoverAreReadFromSynthesizedMp3() = runTest {
        val mp3 = writeSynthesizedMp3(
            File(tempRoot, "tagged.mp3"),
            title = "真实标题",
            artist = "真实歌手",
            album = "真实专辑",
            withCover = true,
        )

        val song = newPlatform(tempRoot).scan().single()

        assertEquals("真实标题", song.name)
        assertEquals("真实歌手", song.artist)
        assertEquals("真实专辑", song.album)
        // 30 帧 × 1152 采样 / 44100 Hz ≈ 0.78 秒，trackLength 取整后至少 1 秒。
        assertTrue("时长应大于 0，实际 ${song.duration}", song.duration > 0L)
        assertNotNull(song.cover)
        assertTrue(song.cover!!.startsWith("file:"))

        // 封面真的落到 coversDir 下，且反复扫描不会改名（按路径 sha1 命名）。
        val coverFile = File(URI(song.cover!!))
        assertTrue(coverFile.isFile)
        assertEquals(coversDir.canonicalPath, coverFile.parentFile!!.canonicalPath)
        assertEquals(coverFile.name, newPlatform(tempRoot).scan().single().cover?.let { File(URI(it)).name })
        // 原文件完好，扫描不动源文件。
        assertTrue(mp3.isFile)
    }

    @Test
    fun blankTagFieldsFallBackInsteadOfShowingEmptyStrings() {
        // 标签里字段有值但全是空白：应视为缺失，标题回退文件名。
        val mp3 = writeSynthesizedMp3(
            File(tempRoot, "blank.mp3"),
            title = "   ",
            artist = "  ",
            album = "",
            withCover = false,
        )

        val metadata = JaudioTaggerMetadataReader().read(mp3, coversDir)

        assertEquals("blank", metadata.title)
        assertEquals("", metadata.artist)
        assertEquals("", metadata.album)
        assertEquals(null, metadata.coverUri)
    }

    /**
     * 合成一个可被 jaudiotagger 正常解析的 MP3。
     *
     * 先写音频帧，再用库自己回写 ID3v2 标签——手拼标签帧字节容易出错，
     * 而且这里要验的是「读」而不是「写」。
     */
    private fun writeSynthesizedMp3(
        target: File,
        title: String,
        artist: String,
        album: String,
        withCover: Boolean,
    ): File {
        target.parentFile?.mkdirs()
        // MPEG1 Layer3 / 128kbps / 44.1kHz 的帧头：0xFFFB9000，帧长 417 字节。
        val frame = ByteArray(417).also {
            it[0] = 0xFF.toByte()
            it[1] = 0xFB.toByte()
            it[2] = 0x90.toByte()
        }
        target.outputStream().use { out -> repeat(30) { out.write(frame) } }

        val audioFile = AudioFileIO.read(target)
        val tag = audioFile.tagOrCreateAndSetDefault
        tag.setField(FieldKey.TITLE, title)
        tag.setField(FieldKey.ARTIST, artist)
        tag.setField(FieldKey.ALBUM, album)
        if (withCover) {
            val png = File(tempRoot, "cover-src.png")
            png.writeBytes(ONE_PIXEL_PNG)
            tag.setField(ArtworkFactory.createArtworkFromFile(png))
        }
        audioFile.commit()
        return target
    }

    companion object {
        /** 1x1 最小 PNG：只用于验证「有字节就落盘」，不参与解码。 */
        private val ONE_PIXEL_PNG = byteArrayOf(
            0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(),
            0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 'I'.code.toByte(), 'H'.code.toByte(),
            'D'.code.toByte(), 'R'.code.toByte(),
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(), 0x89.toByte(),
            0x00, 0x00, 0x00, 0x0A, 'I'.code.toByte(), 'D'.code.toByte(),
            'A'.code.toByte(), 'T'.code.toByte(),
            0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00, 0x05, 0x00, 0x01,
            0x0D, 0x0A, '-'.code.toByte(), 0x2D,
            0x00, 0x00, 0x00, 0x00, 'I'.code.toByte(), 'E'.code.toByte(),
            'N'.code.toByte(), 'D'.code.toByte(),
            0xAE.toByte(), 0x42, 0x60, 0x82.toByte(),
        )
    }

    /** 扫描出的条目要能被删除入口原样接住，所以 localUri 必须是可还原的 file: 地址。 */
    @Test
    fun localUriRoundTripsToTheOriginalFile() = runTest {
        val file = touch(File(tempRoot, "round.mp3"))
        val song: Song = newPlatform(tempRoot).scan().single()

        val restored = song.localUri!!.toLocalFileOrNull()
        assertEquals(file.canonicalPath, restored?.canonicalPath)
    }
}
