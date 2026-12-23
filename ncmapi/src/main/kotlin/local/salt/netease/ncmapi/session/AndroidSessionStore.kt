package local.salt.netease.ncmapi.session

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.Base64
import local.salt.netease.ncmapi.internal.NcmJson
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.sessionDataStore by preferencesDataStore(name = "ncmapi_secure_session")
private val SESSION_CIPHERTEXT = stringPreferencesKey("session_v1")

@Serializable
internal data class EncryptedEnvelope(val version: Int = 1, val iv: String, val ciphertext: String)

/** The DataStore value is AES-GCM encrypted; the AES key never leaves AndroidKeyStore. */
public class AndroidSessionStore(context: Context) : SessionStore {
    private val appContext = context.applicationContext
    private val dataStore = appContext.sessionDataStore

    override val updates: Flow<StoredSession?> = dataStore.data
        .map { preferences ->
            preferences[SESSION_CIPHERTEXT]?.let(::decryptSession)
        }
        .distinctUntilChanged()

    override suspend fun load(): StoredSession? = updates.first()

    override suspend fun save(session: StoredSession) {
        val serialized = NcmJson.encodeToString(StoredSession.serializer(), session)
        val encrypted = encryptSession(serialized)
        storageFailure {
            dataStore.edit { it[SESSION_CIPHERTEXT] = encrypted }
        }
    }

    override suspend fun clear() {
        storageFailure {
            dataStore.edit { it.remove(SESSION_CIPHERTEXT) }
            val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
            keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun encryptSession(plaintext: String): String = storageFailureSync {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(AAD)
        val envelope = EncryptedEnvelope(
            iv = Base64.encode(cipher.iv),
            ciphertext = Base64.encode(cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))),
        )
        NcmJson.encodeToString(EncryptedEnvelope.serializer(), envelope)
    }

    private fun decryptSession(serialized: String): StoredSession = storageFailureSync {
        val envelope = NcmJson.decodeFromString(EncryptedEnvelope.serializer(), serialized)
        require(envelope.version == 1) { "Unsupported encrypted session version" }
        val iv = Base64.decode(envelope.iv)
        require(iv.size == GCM_IV_BYTES) { "Invalid session IV" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(AAD)
        val plaintext = cipher.doFinal(Base64.decode(envelope.ciphertext)).toString(Charsets.UTF_8)
        NcmJson.decodeFromString(StoredSession.serializer(), plaintext)
    }

    private fun getOrCreateKey(): SecretKey {
        KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }.getKey(KEY_ALIAS, null)
            ?.let { return it as SecretKey }
        return synchronized(KEY_LOCK) {
            val store = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
            store.getKey(KEY_ALIAS, null)?.let { return@synchronized it as SecretKey }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generator.generateKey()
        }
    }

    private fun <T> storageFailureSync(block: () -> T): T = try {
        block()
    } catch (error: NcmException) {
        throw error
    } catch (error: Exception) {
        throw NcmException(NcmException.Kind.STORAGE, "Unable to access the encrypted session", cause = error)
    }

    private suspend fun <T> storageFailure(block: suspend () -> T): T = try {
        block()
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (error: NcmException) {
        throw error
    } catch (error: Exception) {
        throw NcmException(NcmException.Kind.STORAGE, "Unable to access the encrypted session", cause = error)
    }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val KEY_ALIAS = "local.salt.netease.ncmapi.session.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BITS = 128
        val KEY_LOCK = Any()
        val AAD = "ncmapi.session.v1".toByteArray(Charsets.UTF_8)
    }
}
