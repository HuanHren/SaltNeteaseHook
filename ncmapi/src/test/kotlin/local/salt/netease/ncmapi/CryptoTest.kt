package local.salt.netease.ncmapi

import local.salt.netease.ncmapi.crypto.WeapiCodec
import local.salt.netease.ncmapi.internal.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class CryptoTest {
    @Test
    fun weapiUsesTwoAesLayersAndPaddedRsa() {
        val plaintext = """{"id":1001,"like":true,"csrf_token":"abc"}"""
        val form = WeapiCodec(secretOverrideForTest = TEST_SECRET).encrypt(plaintext)
        val secondLayer = decrypt(form.params, TEST_SECRET)
        val decoded = decrypt(secondLayer, PRESET_KEY)
        assertEquals(plaintext, decoded)
        assertEquals(256, form.encSecKey.length)
        assertTrue(form.encSecKey.all { it in '0'..'9' || it in 'a'..'f' })
        assertFalse(form.params.contains("csrf"))
    }

    @Test
    fun base64RoundTripsEveryByteLength() {
        for (size in 0..40) {
            val bytes = ByteArray(size) { (it * 37).toByte() }
            assertTrue(Base64.encode(bytes).length % 4 == 0)
            org.junit.Assert.assertArrayEquals(bytes, Base64.decode(Base64.encode(bytes)))
        }
    }

    private fun decrypt(encoded: String, key: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key.toByteArray(), "AES"),
            IvParameterSpec("0102030405060708".toByteArray()),
        )
        return cipher.doFinal(Base64.decode(encoded)).toString(Charsets.UTF_8)
    }

    private companion object {
        val PRESET_KEY = charArrayOf(
            '0', 'C', 'o', 'J', 'U', 'm', '6', 'Q', 'y', 'w', '8', 'W', '8', 'j', 'u', 'd',
        ).concatToString()
    }
}
