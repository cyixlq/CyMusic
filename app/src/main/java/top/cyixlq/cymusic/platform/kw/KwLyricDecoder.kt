package top.cyixlq.cymusic.platform.kw

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Inflater

internal object KwLyricDecoder {

    private val KEY = "yeelion".toByteArray(Charsets.UTF_8)
    private val MAGIC = "tp=content"
    private val SEPARATOR = "\r\n\r\n".toByteArray(Charsets.US_ASCII)

    fun decode(response: ByteArray): String {
        require(response.size > MAGIC.length && String(response, 0, MAGIC.length, Charsets.US_ASCII).lowercase() == MAGIC) {
            "unexpected lyric header"
        }
        val separator = indexOf(response, SEPARATOR)
        require(separator >= 0) { "lyric body separator missing" }
        val compressed = response.copyOfRange(separator + SEPARATOR.size, response.size)
        val inflated = inflate(compressed)
        val xored = xorDecode(Base64.getDecoder().decode(inflated.toString(Charsets.US_ASCII)))
        return xored.toString(Charsets.UTF_8)
    }

    private fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater()
        inflater.setInput(data)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        try {
            while (!inflater.finished()) {
                check(!inflater.needsDictionary()) { "lyric stream requires a dictionary" }
                val count = inflater.inflate(buffer)
                if (count == 0 && inflater.needsInput()) break
                out.write(buffer, 0, count)
            }
            check(inflater.finished()) { "lyric stream is truncated" }
        } finally {
            inflater.end()
        }
        return out.toByteArray()
    }

    private fun xorDecode(data: ByteArray): ByteArray =
        ByteArray(data.size) { i -> (data[i].toInt() xor KEY[i % KEY.size].toInt()).toByte() }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
