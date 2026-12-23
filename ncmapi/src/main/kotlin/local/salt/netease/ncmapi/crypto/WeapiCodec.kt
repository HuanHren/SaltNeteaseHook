package local.salt.netease.ncmapi.crypto

import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import local.salt.netease.ncmapi.internal.Base64

internal data class WeapiForm(val params: String, val encSecKey: String)

/** Independent implementation of Netease's public double-CBC and modular-exponent transport. */
internal class WeapiCodec(
    private val random: SecureRandom = SecureRandom(),
    private val secretOverrideForTest: String? = null,
) {
    fun encrypt(plaintext: String): WeapiForm {
        val secret = secretOverrideForTest
            ?: CharArray(16) { BASE62[random.nextInt(BASE62.length)] }.concatToString()
        return encrypt(plaintext, secret)
    }

    internal fun encrypt(plaintext: String, secret: String): WeapiForm {
        require(secret.length == 16) { "The AES secret must contain 16 ASCII characters" }
        try {
            val first = aes(plaintext, PRESET_KEY)
            return WeapiForm(
                params = aes(first, secret),
                encSecKey = rsa(secret),
            )
        } catch (error: GeneralSecurityException) {
            throw IllegalStateException("Unable to encode the weapi request", error)
        }
    }

    private fun aes(plaintext: String, key: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(IV.toByteArray(Charsets.US_ASCII)),
        )
        return Base64.encode(cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8)))
    }

    private fun rsa(secret: String): String {
        val littleEndianText = secret.reversed().toByteArray(Charsets.US_ASCII)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        val encrypted = BigInteger(littleEndianText, 16)
            .modPow(RSA_EXPONENT, RSA_MODULUS)
            .toString(16)
        return encrypted.padStart(256, '0')
    }

    private companion object {
        val PRESET_KEY = charArrayOf(
            '0', 'C', 'o', 'J', 'U', 'm', '6', 'Q', 'y', 'w', '8', 'W', '8', 'j', 'u', 'd',
        ).concatToString()
        const val IV = "0102030405060708"
        const val BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
        val RSA_EXPONENT = BigInteger("010001", 16)
        val RSA_MODULUS = BigInteger(
            "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7" +
                "b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280" +
                "104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932" +
                "575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3e" +
                "ce0462db0a22b8e7",
            16,
        )
    }
}
