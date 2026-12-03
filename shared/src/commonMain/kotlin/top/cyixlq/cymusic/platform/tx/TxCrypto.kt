package top.cyixlq.cymusic.platform.tx

import java.security.MessageDigest
import java.util.Base64

/**
 * QQ 音乐接口签名（对标 `tx/utils/crypto.js` 的 `zzcSign`）。
 *
 * 对请求体做 SHA-1，按固定下标取两段字符，再把 20 字节扰动值与哈希字节异或后 Base64，
 * 拼接为 `zzc{part1}{b64}{part2}` 并转小写。签名只使用公开常量。
 */
internal object TxCrypto {

    private val PART_1_INDEXES = intArrayOf(23, 14, 6, 36, 16, 40, 7, 19)
    private val PART_2_INDEXES = intArrayOf(16, 1, 32, 12, 19, 27, 8, 5)
    private val SCRAMBLE_VALUES = intArrayOf(
        89, 39, 179, 150, 218, 82, 58, 252, 177, 52,
        186, 123, 120, 64, 242, 133, 143, 161, 121, 179,
    )

    fun sign(text: String): String {
        val hash = MessageDigest.getInstance("SHA-1")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        // 对标实现用 JS 的 `hash[idx]` 取值；越界时得到 undefined，join 后即等同于空串。
        val part1 = PART_1_INDEXES.map { hash.getOrNull(it)?.toString().orEmpty() }.joinToString("")
        val part2 = PART_2_INDEXES.map { hash.getOrNull(it)?.toString().orEmpty() }.joinToString("")
        val scramble = ByteArray(SCRAMBLE_VALUES.size) { index ->
            val pair = hash.substring(index * 2, index * 2 + 2)
            (SCRAMBLE_VALUES[index] xor pair.toInt(16)).toByte()
        }
        val b64 = Base64.getEncoder().encodeToString(scramble)
            .replace("\\", "")
            .replace("/", "")
            .replace("+", "")
            .replace("=", "")
        return "zzc$part1$b64$part2".lowercase()
    }
}
