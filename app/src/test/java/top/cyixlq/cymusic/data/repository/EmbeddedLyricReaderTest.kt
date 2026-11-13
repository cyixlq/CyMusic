package top.cyixlq.cymusic.data.repository

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 内嵌歌词解析。
 *
 * 系统 API 和 Media3 都不解析 USLT，这里的解析器是本地歌词的唯一来源，
 * 因此用真实字节结构构造样本，而不是依赖真实音频文件（测试仓库里没有）。
 */
class EmbeddedLyricReaderTest {

    private val sampleLrc = "[00:12.00]第一句歌词\n[00:18.50]第二句歌词\n[00:25.00]第三句歌词"

    // ---- ID3v2 ----

    /** ID3v2.3 + UTF-8(编码 3) 的 USLT，是最常见的组合。 */
    @Test
    fun readsId3v23UsltUtf8() {
        val stream = id3v2(majorVersion = 3) { usltFrame(majorVersion = 3, encoding = 3, text = sampleLrc) }

        assertEquals(sampleLrc, EmbeddedLyricReader.read(ByteArrayInputStream(stream)))
    }

    /** 中文标签普遍是 UTF-16(带 BOM)，编码字节为 1。 */
    @Test
    fun readsId3v23UsltUtf16WithBom() {
        val stream = id3v2(majorVersion = 3) { usltFrame(majorVersion = 3, encoding = 1, text = sampleLrc) }

        assertEquals(sampleLrc, EmbeddedLyricReader.read(ByteArrayInputStream(stream)))
    }

    /** ID3v2.4 的帧尺寸是 synchsafe，与 2.3 的普通大端不同，必须分别处理。 */
    @Test
    fun readsId3v24UsltWithSynchsafeFrameSize() {
        val stream = id3v2(majorVersion = 4) { usltFrame(majorVersion = 4, encoding = 3, text = sampleLrc) }

        assertEquals(sampleLrc, EmbeddedLyricReader.read(ByteArrayInputStream(stream)))
    }

    /** USLT 后面还有别的帧时也要能找到；前面有 TIT2 时不能错位。 */
    @Test
    fun skipsOtherFramesBeforeUslt() {
        val stream = id3v2(majorVersion = 3) {
            textFrame(majorVersion = 3, id = "TIT2", value = "七里香")
            textFrame(majorVersion = 3, id = "TPE1", value = "周杰伦")
            usltFrame(majorVersion = 3, encoding = 3, text = sampleLrc)
        }

        assertEquals(sampleLrc, EmbeddedLyricReader.read(ByteArrayInputStream(stream)))
    }

    /** 没有 USLT 时返回 null，而不是空串或乱码。 */
    @Test
    fun returnsNullWhenNoLyricFrame() {
        val stream = id3v2(majorVersion = 3) {
            textFrame(majorVersion = 3, id = "TIT2", value = "七里香")
        }

        assertNull(EmbeddedLyricReader.read(ByteArrayInputStream(stream)))
    }

    /** 短注释不该被当成歌词（例如「Rock」这类误写内容）。 */
    @Test
    fun rejectsShortTextThatIsNotLyric() {
        val stream = id3v2(majorVersion = 3) { usltFrame(majorVersion = 3, encoding = 3, text = "好听的歌") }

        assertNull(EmbeddedLyricReader.read(ByteArrayInputStream(stream)))
    }

    // ---- FLAC ----

    @Test
    fun readsFlacVorbisCommentLyrics() {
        val stream = flac(
            vorbisComments = listOf(
                "TITLE=甜甜的",
                "ARTIST=周杰伦",
                "LYRICS=$sampleLrc",
            ),
        )

        assertEquals(sampleLrc, EmbeddedLyricReader.read(ByteArrayInputStream(stream)))
    }

    /** UNSYNCEDLYRICS 是播放器写歌词的另一种常见键名。 */
    @Test
    fun readsFlacUnsyncedLyricsKey() {
        val stream = flac(vorbisComments = listOf("UNSYNCEDLYRICS=$sampleLrc"))

        assertEquals(sampleLrc, EmbeddedLyricReader.read(ByteArrayInputStream(stream)))
    }

    @Test
    fun returnsNullForFlacWithoutLyrics() {
        val stream = flac(vorbisComments = listOf("TITLE=甜甜的", "ARTIST=周杰伦"))

        assertNull(EmbeddedLyricReader.read(ByteArrayInputStream(stream)))
    }

    // ---- 异常输入 ----

    @Test
    fun nonAudioBytesReturnNull() {
        assertNull(EmbeddedLyricReader.read(ByteArrayInputStream("not a song at all".toByteArray())))
    }

    @Test
    fun truncatedId3ReturnsNull() {
        val full = id3v2(majorVersion = 3) { usltFrame(majorVersion = 3, encoding = 3, text = sampleLrc) }

        assertNull(EmbeddedLyricReader.read(ByteArrayInputStream(full.copyOf(20))))
    }

    /** 尺寸字段写错时不能抛异常，也不能无限循环。 */
    @Test
    fun corruptFrameSizeIsHandled() {
        val bytes = id3v2(majorVersion = 3) {
            // 帧声明 1MB，实际不足 10 字节。
            "USLT".toByteArray() + byteArrayOf(0, 0x10, 0, 0) + byteArrayOf(0, 0) + "短".toByteArray()
        }

        assertNull(EmbeddedLyricReader.read(ByteArrayInputStream(bytes)))
    }

    // ---- 样本构造 ----

    private fun id3v2(majorVersion: Int, body: ByteArrayOutputStream.() -> Unit): ByteArray {
        val frames = ByteArrayOutputStream().apply(body).toByteArray()
        val out = ByteArrayOutputStream()
        out.write("ID3".toByteArray())
        out.write(majorVersion)
        out.write(0) // revision
        out.write(0) // flags：无扩展头
        out.write(synchsafeBytes(frames.size))
        out.write(frames)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.usltFrame(majorVersion: Int, encoding: Int, text: String) {
        val textBytes = when (encoding) {
            1 -> byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
            3 -> text.toByteArray(Charsets.UTF_8)
            else -> text.toByteArray(Charsets.ISO_8859_1)
        }
        // 编码 + 语言(zho) + 空内容描述终止符 + 正文
        val descriptionTerminator = if (encoding == 1) byteArrayOf(0, 0) else byteArrayOf(0)
        val payload = byteArrayOf(encoding.toByte()) +
            "zho".toByteArray(Charsets.ISO_8859_1) +
            descriptionTerminator +
            textBytes
        writeFrame(majorVersion, "USLT", payload)
    }

    private fun ByteArrayOutputStream.textFrame(majorVersion: Int, id: String, value: String) {
        val payload = byteArrayOf(3) + value.toByteArray(Charsets.UTF_8)
        writeFrame(majorVersion, id, payload)
    }

    private fun ByteArrayOutputStream.writeFrame(majorVersion: Int, id: String, payload: ByteArray) {
        write(id.toByteArray(Charsets.ISO_8859_1))
        // v2.4 帧尺寸是 synchsafe，v2.3 是普通大端。
        write(if (majorVersion >= 4) synchsafeBytes(payload.size) else intBytes(payload.size))
        write(byteArrayOf(0, 0)) // flags
        write(payload)
    }

    private fun flac(vorbisComments: List<String>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray())

        // STREAMINFO 块（34 字节），长度必须是偶数才好跳过，这里用真实尺寸。
        out.write(byteArrayOf(0x00)) // last=false, type=0
        out.write(intBytes24(34))
        out.write(ByteArray(34))

        val comment = ByteArrayOutputStream().apply {
            write(leIntBytes(4))
            write("test".toByteArray(Charsets.UTF_8))
            write(leIntBytes(vorbisComments.size))
            vorbisComments.forEach { entry ->
                val bytes = entry.toByteArray(Charsets.UTF_8)
                write(leIntBytes(bytes.size))
                write(bytes)
            }
        }.toByteArray()

        out.write(byteArrayOf(0x84.toByte())) // last=true, type=4
        out.write(intBytes24(comment.size))
        out.write(comment)
        return out.toByteArray()
    }

    private fun synchsafeBytes(value: Int) = byteArrayOf(
        ((value shr 21) and 0x7F).toByte(),
        ((value shr 14) and 0x7F).toByte(),
        ((value shr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte(),
    )

    private fun intBytes(value: Int) = byteArrayOf(
        ((value shr 24) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )

    private fun intBytes24(value: Int) = byteArrayOf(
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )

    private fun leIntBytes(value: Int) = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 24) and 0xFF).toByte(),
    )
}
