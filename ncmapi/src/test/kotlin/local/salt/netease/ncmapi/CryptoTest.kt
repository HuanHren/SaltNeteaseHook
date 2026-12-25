package local.salt.netease.ncmapi

import local.salt.netease.ncmapi.crypto.WeapiCodec
import local.salt.netease.ncmapi.crypto.EapiCodec
import local.salt.netease.ncmapi.internal.Base64
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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

    @Test
    fun eapiMatchesIndependentMd5AndAesVector() {
        val params = EapiCodec.encrypt("/api/v1/radio/get", buildJsonObject {
            put("mode", "DEFAULT")
            put("limit", "3")
        })
        assertEquals(
            "8E4B12D503AA553F82561F2B99C20064976504990CF6692AF9464AAC7F27147D0317" +
                "FAFA69CDC56FD9A646D8A6FEFD47BF36C02F2CC0224165B8A547275706D8B420C0080ACB" +
                "BBDCA3D7C240D37B42D94C0A12D3D0865D08241FEEE5CC92DD3EA2DD0BB4223D89C62322" +
                "8CEB5277ED54",
            params,
        )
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
