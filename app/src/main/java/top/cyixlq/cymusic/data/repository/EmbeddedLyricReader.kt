package top.cyixlq.cymusic.data.repository

import java.io.InputStream

/**
 * 从音频文件头部解析内嵌歌词（ID3v2 的 USLT、FLAC 的 Vorbis Comment 的 LYRICS）。
 *
 * 为什么自己解析：Android 的 `MediaMetadataRetriever` 根本没有歌词 key，
 * Media3 的 `Id3Decoder` 也只处理文本帧、链接帧、封面帧和注释帧，USLT 会被当成未知帧丢掉。
 * 而内嵌歌词恰恰是本地音乐最常见的歌词来源（下载器写进去的），
 * 不读的话播放页只会一直显示「暂无歌词」。
 *
 * 只读文件头部：ID3v2 一定在最前面，FLAC 的注释块也在开头的元数据区，
 * 因此不需要把整首歌读进内存。
 */
internal object EmbeddedLyricReader {

    /** 单个歌词字段的读取上限，防止畸形文件把整个文件读进来。 */
    private const val MAX_TAG_BYTES = 4 * 1024 * 1024

    /** 读取并解析；任何结构异常都返回 null，不影响其它元数据。 */
    fun read(stream: InputStream): String? = runCatching {
        val header = ByteArray(4)
        if (readFully(stream, header) < 4) return null
        when {
            // 'I''D''3'
            header[0] == 0x49.toByte() && header[1] == 0x44.toByte() && header[2] == 0x33.toByte() ->
                readId3v2(stream)

            // 'f''L''a''C'
            header[0] == 0x66.toByte() && header[1] == 0x4C.toByte() &&
                header[2] == 0x61.toByte() && header[3] == 0x43.toByte() -> readFlac(stream)

            else -> null
        }
    }.getOrNull()

    /**
     * 读满 [buffer]；文件提前结束时返回实际读到的字节数。
     *
     * 不用 `InputStream.readAtLeast`：那是 Java 9 / API 33 起才有的方法，本项目 minSdk 24。
     */
    private fun readFully(stream: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = stream.read(buffer, total, buffer.size - total)
            if (read <= 0) break
            total += read
        }
        return total
    }

    // ---- ID3v2 ----

    private fun readId3v2(stream: InputStream): String? {
        // 版本(2) + flags(1) + size(4, synchsafe)
        val head = ByteArray(6)
        if (readFully(stream, head) < 6) return null
        val majorVersion = head[0].toInt() and 0xFF
        val flags = head[1].toInt() and 0xFF
        val size = synchsafe(head, 2).coerceAtMost(MAX_TAG_BYTES)
        if (size <= 0) return null
        var body = ByteArray(size)
        val read = readFully(stream, body)
        if (read <= 0) return null
        if (read < size) body = body.copyOf(read)

        var offset = 0
        // v2.3/v2.4 可带扩展头，按 4 字节尺寸跳过。
        if (flags and 0x40 != 0) {
            val extSize = when {
                majorVersion >= 4 -> synchsafe(body, 0) + 4
                // v2.3 的扩展头尺寸不含自身 4 字节。
                else -> ((body[0].toInt() and 0xFF shl 24) or (body[1].toInt() and 0xFF shl 16) or
                    (body[2].toInt() and 0xFF shl 8) or (body[3].toInt() and 0xFF)) + 4
            }
            if (extSize in 1 until body.size) offset = extSize
        }

        while (offset + 10 <= body.size) {
            if (body[offset] == 0.toByte()) break
            val frameId = String(body, offset, 4, Charsets.ISO_8859_1)
            val frameSize = if (majorVersion >= 4) {
                synchsafe(body, offset + 4)
            } else {
                readInt(body, offset + 4)
            }
            val frameFlags = ((body[offset + 8].toInt() and 0xFF) shl 8) or (body[offset + 9].toInt() and 0xFF)
            val dataStart = offset + 10
            if (frameSize <= 0 || dataStart + frameSize > body.size) break
            // 帧压缩/加密时内容不可直接读，跳过。
            val compressed = frameFlags and 0x0080 != 0 || frameFlags and 0x0008 != 0
            if (frameId == "USLT" && !compressed) {
                decodeUslt(body, dataStart, frameSize)?.let { return it }
            }
            if (frameId == "SYLT" && !compressed) {
                decodeSylt(body, dataStart, frameSize)?.let { return it }
            }
            offset = dataStart + frameSize
        }
        return null
    }

    /** USLT：编码(1) + 语言(3) + 内容描述(以终止符结尾) + 歌词正文。 */
    private fun decodeUslt(data: ByteArray, start: Int, length: Int): String? {
        if (length < 5) return null
        val encoding = data[start].toInt() and 0xFF
        var cursor = start + 4
        val end = start + length
        cursor = if (encoding == 1 || encoding == 2) {
            skipUtf16Terminator(data, cursor, end)
        } else {
            skipSingleByteTerminator(data, cursor, end)
        }
        if (cursor >= end) return null
        val text = decodeText(data, cursor, end, encoding)
        return text.takeIf { it.isNotBlank() && it.looksLikeLyric() }
    }

    /**
     * SYLT：编码(1) + 语言(3) + 时间格式(1) + 内容类型(1) + 描述 + 若干 (文本, 时间) 对。
     *
     * 这里把它重新组装成 LRC，供现有的歌词解析器使用。
     */
    private fun decodeSylt(data: ByteArray, start: Int, length: Int): String? {
        if (length < 7) return null
        val encoding = data[start].toInt() and 0xFF
        val timestampFormat = data[start + 4].toInt() and 0xFF
        var cursor = start + 6
        val end = start + length
        cursor = if (encoding == 1 || encoding == 2) {
            skipUtf16Terminator(data, cursor, end)
        } else {
            skipSingleByteTerminator(data, cursor, end)
        }
        val lines = StringBuilder()
        val wide = encoding == 1 || encoding == 2
        while (cursor < end) {
            val lineStart = cursor
            cursor = if (wide) skipUtf16Terminator(data, cursor, end) else skipSingleByteTerminator(data, cursor, end)
            if (cursor >= end) break
            val text = decodeText(data, lineStart, maxOf(lineStart, cursor - terminatorWidth(wide)), encoding)
            // 时间戳 4 字节，大端；MPEG 帧数格式很少见，按毫秒统一换算过于复杂，直接跳过这种文件。
            if (cursor + 4 > end) break
            val time = readInt(data, cursor)
            cursor += 4
            if (timestampFormat == 1) continue
            if (text.isNotBlank()) {
                val minutes = time / 60_000
                val seconds = (time % 60_000) / 1000
                val centis = (time % 1000) / 10
                lines.append(String.format("[%02d:%02d.%02d]%s\n", minutes, seconds, centis, text))
            }
        }
        return lines.toString().takeIf { it.isNotBlank() }
    }

    // ---- FLAC ----

    private fun readFlac(stream: InputStream): String? {
        while (true) {
            val blockHeader = ByteArray(4)
            if (readFully(stream, blockHeader) < 4) return null
            val isLast = blockHeader[0].toInt() and 0x80 != 0
            val type = blockHeader[0].toInt() and 0x7F
            val length = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                ((blockHeader[2].toInt() and 0xFF) shl 8) or
                (blockHeader[3].toInt() and 0xFF)
            if (length > MAX_TAG_BYTES) return null
            if (type == BLOCK_VORBIS_COMMENT) {
                val body = ByteArray(length)
                val read = readFully(stream, body)
                if (read <= 0) return null
                return parseVorbisComment(body.copyOf(read))
            }
            // 其它块（STREAMINFO、PADDING、PICTURE…）直接跳过。
            var toSkip = length.toLong()
            while (toSkip > 0) {
                val skipped = stream.skip(toSkip)
                if (skipped <= 0) return null
                toSkip -= skipped
            }
            if (isLast) return null
        }
    }

    private fun parseVorbisComment(body: ByteArray): String? {
        var cursor = 0
        if (cursor + 4 > body.size) return null
        val vendorLength = readLeInt(body, cursor)
        cursor += 4 + vendorLength
        if (cursor + 4 > body.size) return null
        val count = readLeInt(body, cursor)
        cursor += 4
        repeat(count) {
            if (cursor + 4 > body.size) return null
            val length = readLeInt(body, cursor)
            cursor += 4
            if (length < 0 || cursor + length > body.size) return null
            val entry = String(body, cursor, length, Charsets.UTF_8)
            cursor += length
            val split = entry.indexOf('=')
            if (split > 0) {
                val key = entry.substring(0, split).uppercase()
                if (key in LYRIC_KEYS) {
                    val value = entry.substring(split + 1)
                    if (value.looksLikeLyric()) return value
                }
            }
        }
        return null
    }

    // ---- 通用 ----

    private fun synchsafe(bytes: ByteArray, start: Int): Int =
        ((bytes[start].toInt() and 0x7F) shl 21) or
            ((bytes[start + 1].toInt() and 0x7F) shl 14) or
            ((bytes[start + 2].toInt() and 0x7F) shl 7) or
            (bytes[start + 3].toInt() and 0x7F)

    private fun readInt(bytes: ByteArray, start: Int): Int =
        ((bytes[start].toInt() and 0xFF) shl 24) or
            ((bytes[start + 1].toInt() and 0xFF) shl 16) or
            ((bytes[start + 2].toInt() and 0xFF) shl 8) or
            (bytes[start + 3].toInt() and 0xFF)

    private fun readLeInt(bytes: ByteArray, start: Int): Int =
        (bytes[start].toInt() and 0xFF) or
            ((bytes[start + 1].toInt() and 0xFF) shl 8) or
            ((bytes[start + 2].toInt() and 0xFF) shl 16) or
            ((bytes[start + 3].toInt() and 0xFF) shl 24)

    /** 跳到单字节编码的终止符之后。 */
    private fun skipSingleByteTerminator(data: ByteArray, start: Int, end: Int): Int {
        var cursor = start
        while (cursor < end && data[cursor] != 0.toByte()) cursor++
        return (cursor + 1).coerceAtMost(end)
    }

    /** 跳到 UTF-16 的双字节终止符之后（按对齐位置检查，避免误判）。 */
    private fun skipUtf16Terminator(data: ByteArray, start: Int, end: Int): Int {
        var cursor = start
        while (cursor + 1 < end) {
            if (data[cursor] == 0.toByte() && data[cursor + 1] == 0.toByte()) return cursor + 2
            cursor += 2
        }
        return end
    }

    private fun terminatorWidth(wide: Boolean): Int = if (wide) 2 else 1

    private fun decodeText(data: ByteArray, start: Int, end: Int, encoding: Int): String {
        if (start >= end) return ""
        val slice = data.copyOfRange(start, end)
        return when (encoding) {
            1 -> {
                // 带 BOM 的 UTF-16；没有 BOM 时按小端处理（ID3v2 规范要求带 BOM）。
                val charset = if (slice.size >= 2 && slice[0] == 0xFF.toByte() && slice[1] == 0xFE.toByte()) {
                    Charsets.UTF_16LE
                } else if (slice.size >= 2 && slice[0] == 0xFE.toByte() && slice[1] == 0xFF.toByte()) {
                    Charsets.UTF_16BE
                } else {
                    Charsets.UTF_16LE
                }
                val body = if (slice.size >= 2 && (slice[0] == 0xFF.toByte() || slice[0] == 0xFE.toByte())) {
                    slice.copyOfRange(2, slice.size)
                } else {
                    slice
                }
                String(body, charset)
            }
            2 -> String(slice, Charsets.UTF_16BE)
            3 -> String(slice, Charsets.UTF_8)
            else -> String(slice, Charsets.ISO_8859_1)
        }.trim('\u0000', ' ', '\r', '\n')
    }

    /** 至少要有时间标签或足够多行，避免把普通注释当歌词。 */
    private fun String.looksLikeLyric(): Boolean =
        (contains('[') && length > 20) || lineSequence().count() > 3

    private const val BLOCK_VORBIS_COMMENT = 4

    /** FLAC 里歌词字段的常见写法。 */
    private val LYRIC_KEYS = setOf("LYRICS", "UNSYNCEDLYRICS", "LYRIC", "UNSYNCED LYRICS")
}
