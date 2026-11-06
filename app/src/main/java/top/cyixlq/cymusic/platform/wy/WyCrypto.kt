package top.cyixlq.cymusic.platform.wy

import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import java.util.Base64
import javax.crypto.spec.SecretKeySpec

/**
 * 网易云 weapi 参数加密（对标 `wy/utils/crypto.js`）。
 *
 * 流程：明文 → AES-128-CBC(presetKey) → Base64 → AES-128-CBC(随机 16 位 secretKey) → Base64；
 * `encSecKey` 为 secretKey 反转后左补零到 128 字节，经 RSA/ECB/NoPadding 加密的十六进制。
 *
 * 参数均为不含签名盐的公开常量，与对标项目一致。
 */
internal object WyCrypto {

    private const val IV = "0102030405060708"
    private const val PRESET_KEY = "0CoJUm6Qyw8W8jud"

    private const val PUBLIC_KEY =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDgtQn2JZ34ZC28NWYpAUd98iZ37BUrX/aKzmFbt7clFSs6sXqHauqKWqdt" +
            "LkF2KexO40H1YTX8z2lSgBBOAxLsvaklV8k4cBFK9snQXE9/DDaFt6Rr7iVZMldczhC0JNgTz+SHXT6CBHuX3e9SdB1Ua44onc" +
            "aTWz7OBGLbCiK45wIDAQAB"

    /** 生成 `params` 与 `encSecKey`。 */
    fun weapi(json: String): Pair<String, String> {
        val secretKey = buildString { repeat(16) { append((0..9).random()) } }
        val inner = aesCbc(json.toByteArray(Charsets.UTF_8), PRESET_KEY.toByteArray(Charsets.UTF_8))
        val innerB64 = Base64.getEncoder().encodeToString(inner)
        val params = Base64.getEncoder().encodeToString(
            aesCbc(innerB64.toByteArray(Charsets.UTF_8), secretKey.toByteArray(Charsets.UTF_8)),
        )
        return params to rsaEncrypt(secretKey)
    }

    private fun aesCbc(data: ByteArray, key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(IV.toByteArray(Charsets.UTF_8)),
        )
        return cipher.doFinal(data)
    }

    private fun rsaEncrypt(secretKey: String): String {
        val reversed = secretKey.toByteArray(Charsets.UTF_8).reversedArray()
        val padded = ByteArray(128).also { reversed.copyInto(it, 128 - reversed.size) }
        val spec = X509EncodedKeySpec(Base64.getDecoder().decode(PUBLIC_KEY))
        val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, KeyFactory.getInstance("RSA").generatePublic(spec))
        return cipher.doFinal(padded).joinToString("") { "%02x".format(it) }
    }
}
