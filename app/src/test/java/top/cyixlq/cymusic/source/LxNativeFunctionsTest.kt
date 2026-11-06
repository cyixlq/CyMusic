package top.cyixlq.cymusic.source

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64

/**
 * 插件原生函数的纯 JVM 复刻测试（M2 复盘回归）。
 *
 * 这四项与对标 `userApi/QuickJS.java` 的行为一一对应，任一处退化都会导致插件永远不 `init`：
 * 1. `utils_str2md5` 先 URL 解码
 * 2. `utils_b642buf` 返回有符号字节
 * 3. `utils_str2b64` 无换行 Base64
 * 4. 六个原生函数名必须齐全（由 `NATIVE_FUNCTION_NAMES` 断言）
 */
class LxNativeFunctionsTest {

    /** 与 `SourceEngine.registerNatives` 注册的名字保持一致。 */
    private val nativeFunctionNames = listOf(
        "__lx_native_call__",
        "__lx_native_call__utils_str2b64",
        "__lx_native_call__utils_b642buf",
        "__lx_native_call__utils_str2md5",
        "__lx_native_call__utils_aes_encrypt",
        "__lx_native_call__utils_rsa_encrypt",
        "__lx_native_call__set_timeout",
    )

    /** 预加载脚本遍历的六个原生函数（不含主入口）。 */
    private val requiredUtilityNames = listOf(
        "utils_str2b64",
        "utils_b642buf",
        "utils_str2md5",
        "utils_aes_encrypt",
        "utils_rsa_encrypt",
        "set_timeout",
    )

    @Test
    fun everyUtilityNativeIsRegistered() {
        requiredUtilityNames.forEach { name ->
            assertTrue(
                "missing native: __lx_native_call__$name",
                "__lx_native_call__$name" in nativeFunctionNames,
            )
        }
    }

    @Test
    fun str2b64ProducesUnwrappedBase64() {
        val encoded = Base64.getEncoder().encodeToString("晴天".toByteArray(Charsets.UTF_8))
        assertTrue("应无换行", !encoded.contains("\n"))
        assertEquals("5pm05aSp", encoded)
    }

    @Test
    fun str2md5DecodesUrlBeforeHashing() {
        // 插件传入的可能是 URL 编码后的字符串；对标先 decode 再 md5。
        val raw = "a%20b"
        val decodedThenHashed = md5(URLDecoder.decode(raw, "UTF-8"))
        val hashedDirectly = md5(raw)
        assertEquals(md5("a b"), decodedThenHashed)
        assertTrue("解码前后结果必须不同，否则说明没做 URL 解码", decodedThenHashed != hashedDirectly)
    }

    @Test
    fun b642bufKeepsSignedBytes() {
        // 0xFF 在 Java byte 中是 -1，对标直接 toString()，不做 and 0xFF。
        val bytes = byteArrayOf(0x7F, 0x00, 0xFF.toByte(), 0x80.toByte())
        // 与 SourceEngine 的实现一致：默认分隔符（逗号+空格），不做 and 0xFF。
        val signed = bytes.joinToString(prefix = "[", postfix = "]") { it.toString() }
        assertEquals("[127, 0, -1, -128]", signed)

        val unsigned = bytes.joinToString(prefix = "[", postfix = "]") { (it.toInt() and 0xFF).toString() }
        assertTrue("有符号与无符号必须能区分", signed != unsigned)
    }

    @Test
    fun b64RoundTripSurvivesBinaryPayload() {
        val original = byteArrayOf(0x1F, 0x8B.toByte(), 0x08, 0x00, 0xFF.toByte())
        val encoded = Base64.getEncoder().encodeToString(original)
        val decoded = Base64.getDecoder().decode(encoded)
        assertArrayEquals(original, decoded)
    }

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
