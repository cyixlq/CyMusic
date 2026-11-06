package top.cyixlq.cymusic.source

import android.util.Base64
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 音源插件使用的加解密原语（对标 lx-music-mobile 的 `crypto/AES.java` 与 `crypto/RSA.java`）。
 *
 * 输入输出都是 Base64：插件侧把明文字节做 Base64 后传入，拿到的也是 Base64。
 * `mode` 取值与对标预加载脚本的 `AES_MODE` 一致：
 * `AES/CBC/PKCS7Padding`（需要 iv）与 `AES`（ECB / NoPadding）。
 */
internal object LxCrypto {

    /** AES 加密。`iv` 为空时走 ECB 分支。 */
    fun aesEncrypt(data: String, key: String, iv: String, mode: String): String = try {
        val cipher = Cipher.getInstance(mode)
        val keySpec = SecretKeySpec(Base64.decode(key, Base64.DEFAULT), "AES")
        if (iv.isEmpty()) {
            cipher.init(Cipher.ENCRYPT_MODE, keySpec)
        } else {
            // 对标把 iv 补齐/截断到 16 字节，这里保持一致。
            val finalIv = ByteArray(16)
            val raw = Base64.decode(iv, Base64.DEFAULT)
            System.arraycopy(raw, 0, finalIv, 0, minOf(raw.size, 16))
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(finalIv))
        }
        Base64.encodeToString(cipher.doFinal(Base64.decode(data, Base64.DEFAULT)), Base64.NO_WRAP)
    } catch (error: Exception) {
        ""
    }

    /** RSA 公钥加密（Base64 输入输出）。 */
    fun rsaEncrypt(data: String, publicKey: String, padding: String): String = try {
        val keyFactory = KeyFactory.getInstance("RSA")
        val spec = X509EncodedKeySpec(Base64.decode(publicKey.trim(), Base64.DEFAULT))
        val cipher = Cipher.getInstance(padding)
        cipher.init(Cipher.ENCRYPT_MODE, keyFactory.generatePublic(spec))
        val encrypted = cipher.doFinal(Base64.decode(data, Base64.DEFAULT))
        Base64.encodeToString(encrypted, Base64.NO_WRAP)
    } catch (error: Exception) {
        ""
    }
}
