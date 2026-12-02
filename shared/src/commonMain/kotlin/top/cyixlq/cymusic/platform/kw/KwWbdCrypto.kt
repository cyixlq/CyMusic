package top.cyixlq.cymusic.platform.kw

import java.util.Base64
import java.net.URLEncoder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 酷我榜单详情接口（`wbd.kuwo.cn/api/bd/bang/bang_info`）的参数加密，对标 `kw/util.js` 的 `wbdCrypto`。
 *
 * - 请求：`data` = AES-128-ECB(PKCS5) 加密后的 JSON 的 Base64；`sign` = MD5(appId + data + time) 大写。
 * - 响应：整体是加密串，同样用 AES-128-ECB 解密后才是 JSON。
 *
 * 这就是需求 Q22 中所说的「排行榜详情加密规则」。密钥与 appId 是公开常量，不含用户凭据。
 */
internal object KwWbdCrypto {

    private const val APP_ID = "y67sprxhhpws"
    private val KEY: ByteArray = Base64.getDecoder().decode("cFcnPcf6Kb85RC1y3V6M5A==")

    /** 构造查询串：`data=...&time=...&appId=...&sign=...`。 */
    fun buildParam(json: String, timeMillis: Long): String {
        val data = encrypt(json)
        val sign = md5(APP_ID + data + timeMillis).uppercase()
        return "data=${URLEncoder.encode(data, "UTF-8")}&time=$timeMillis&appId=$APP_ID&sign=$sign"
    }

    /** 解密响应体（可能带 URL 编码）。 */
    fun decodeData(raw: String): String {
        val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(KEY, "AES"))
        return String(cipher.doFinal(Base64.getDecoder().decode(decoded)), Charsets.UTF_8)
    }

    private fun encrypt(json: String): String {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(KEY, "AES"))
        return Base64.getEncoder().encodeToString(cipher.doFinal(json.toByteArray(Charsets.UTF_8)))
    }

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
