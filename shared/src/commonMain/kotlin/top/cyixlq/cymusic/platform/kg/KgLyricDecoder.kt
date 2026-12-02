package top.cyixlq.cymusic.platform.kg

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Inflater

/**
 * 酷狗 KRC 歌词解码（对标 `kg/util.js` 的 `decodeLyric` 与 `kg/lyric.js` 的 `parseLyric`）。
 *
 * 两级处理：
 * 1. KRC 容器：Base64 解码 → 丢弃前 4 字节 → 与 16 字节固定 key 循环异或 → zlib inflate。
 * 2. 文本：`[行起始毫秒,行时长]` 转为标准 `[mm:ss.SSS]`，逐字标签 `<起始,时长>` 剥离。
 *
 * 与对标一致，翻译/音译行通过 `[language:...]` 头里的 Base64 JSON 提供；本期只取原文。
 */
internal object KgLyricDecoder {

    private val KEY = byteArrayOf(
        0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47, 0x51, 0x36, 0x31, 0x2d,
        0xce.toByte(), 0xd2.toByte(), 0x6e, 0x69,
    )

    private val LINE_TIME = Regex("""^\s*\[(\d+),\d+]""")
    private val WORD_TIME = Regex("""<\d+,\d+,\d+>""")
    private val HEADER = Regex("""^.*\[id:$\w+]\s*""")
    private val LANGUAGE = Regex("""\[language:([\w=/+]+)]\s*""")

    /** 解码 KRC 容器；失败时返回 null（调用方回退）。 */
    fun decode(encoded: String): String? = runCatching {
        val raw = Base64.getDecoder().decode(encoded)
        if (raw.size <= 4) return null
        val body = raw.copyOfRange(4, raw.size)
        for (index in body.indices) {
            body[index] = (body[index].toInt() xor KEY[index % KEY.size].toInt()).toByte()
        }
        val inflated = inflate(body) ?: return null
        String(inflated, Charsets.UTF_8)
    }.getOrNull()

    /** 把 KRC 文本转为标准 LRC：`[1234,567]歌词` → `[00:01.234]歌词`。 */
    fun toLrc(krc: String): String? {
        val text = krc.replace("\r", "")
        if (text.isBlank()) return null
        val withoutHeader = text.replace(HEADER, "").replace(LANGUAGE, "")
        val lines = mutableListOf<String>()
        withoutHeader.lineSequence().forEach { rawLine ->
            val match = LINE_TIME.find(rawLine) ?: return@forEach
            val startMillis = match.groupValues[1].toLongOrNull() ?: return@forEach
            val words = stripWordTags(rawLine.substring(match.range.last + 1)).trim()
            if (words.isEmpty()) return@forEach
            lines += "${formatTime(startMillis)}$words"
        }
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    fun stripWordTags(text: String): String = WORD_TIME.replace(text, "")

    private fun formatTime(millis: Long): String {
        val totalSeconds = millis / 1000
        val ms = millis % 1000
        return "[%02d:%02d.%03d]".format(totalSeconds / 60, totalSeconds % 60, ms)
    }

    private fun inflate(data: ByteArray): ByteArray? {
        val inflater = Inflater()
        return try {
            inflater.setInput(data)
            val out = ByteArrayOutputStream(data.size * 3)
            val buffer = ByteArray(8 * 1024)
            while (!inflater.finished()) {
                val read = inflater.inflate(buffer)
                if (read == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(buffer, 0, read)
                }
            }
            out.toByteArray().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }
}
