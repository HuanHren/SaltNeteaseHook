package local.salt.netease.ncmapi.crypto

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.JsonObject
import local.salt.netease.ncmapi.internal.NcmJson

/** EAPI request signing: MD5 path binding followed by AES-ECB and uppercase hex. */
internal object EapiCodec {
    fun encrypt(path: String, data: JsonObject): String {
        require(path.startsWith("/api/")) { "EAPI path must start with /api/" }
        val text = NcmJson.encodeToString(JsonObject.serializer(), data)
        val message = "nobody${path}use${text}md5forencrypt"
        val digest = MessageDigest.getInstance("MD5").digest(message.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val payload = "$path-36cd479b6b5-$text-36cd479b6b5-$digest"
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(EAPI_KEY.toByteArray(Charsets.US_ASCII), "AES"))
        return cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }
    }

    private const val EAPI_KEY = "e82ckenh8dichen8"
}
