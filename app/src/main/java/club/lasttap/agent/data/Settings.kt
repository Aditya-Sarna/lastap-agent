package club.lasttap.agent.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import club.lasttap.agent.llm.ClaudeModel
import club.lasttap.agent.llm.GeminiModel
import club.lasttap.agent.llm.LlmProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.store by preferencesDataStore(name = "settings")

enum class Language(val tag: String, val speechTag: String) {
    ENGLISH("en", "en-IN"),
    HINDI("hi", "hi-IN"),
}

data class UserSettings(
    val provider: LlmProvider = LlmProvider.CLAUDE,
    /** Whether a key is saved for the chosen [provider]. */
    val hasApiKey: Boolean = false,
    val model: ClaudeModel = ClaudeModel.BEST,
    val geminiModel: GeminiModel = GeminiModel.FASTEST,
    val language: Language = Language.ENGLISH,
)

/**
 * User settings. The API keys are encrypted with a key that never leaves the Android Keystore,
 * so they are unreadable even from a backup or a rooted copy of the app's files.
 */
class Settings(private val context: Context) {
    private val providerPref = stringPreferencesKey("provider")
    private val modelPref = stringPreferencesKey("model")
    private val geminiModelPref = stringPreferencesKey("gemini_model")
    private val languagePref = stringPreferencesKey("language")

    val flow: Flow<UserSettings> = context.store.data.map { p ->
        val provider = p[providerPref]?.let { runCatching { LlmProvider.valueOf(it) }.getOrNull() } ?: LlmProvider.CLAUDE
        UserSettings(
            provider = provider,
            hasApiKey = !p[apiKeyPref(provider)].isNullOrEmpty(),
            model = p[modelPref]?.let { runCatching { ClaudeModel.valueOf(it) }.getOrNull() } ?: ClaudeModel.BEST,
            geminiModel = p[geminiModelPref]?.let { runCatching { GeminiModel.valueOf(it) }.getOrNull() } ?: GeminiModel.FASTEST,
            language = p[languagePref]?.let { runCatching { Language.valueOf(it) }.getOrNull() } ?: Language.ENGLISH,
        )
    }

    suspend fun current(): UserSettings = flow.first()

    private fun apiKeyPref(provider: LlmProvider) = stringPreferencesKey(
        when (provider) {
            LlmProvider.CLAUDE -> "api_key_encrypted"
            LlmProvider.GEMINI -> "gemini_api_key_encrypted"
        }
    )

    suspend fun apiKey(provider: LlmProvider): String? =
        context.store.data.first()[apiKeyPref(provider)]?.let { runCatching { KeyCipher.decrypt(it) }.getOrNull() }

    suspend fun setApiKey(provider: LlmProvider, key: String) {
        val pref = apiKeyPref(provider)
        context.store.edit { p ->
            if (key.isBlank()) p.remove(pref) else p[pref] = KeyCipher.encrypt(key.trim())
        }
    }

    suspend fun setProvider(provider: LlmProvider) = context.store.edit { it[providerPref] = provider.name }

    suspend fun setModel(model: ClaudeModel) = context.store.edit { it[modelPref] = model.name }

    suspend fun setGeminiModel(model: GeminiModel) = context.store.edit { it[geminiModelPref] = model.name }

    suspend fun setLanguage(language: Language) = context.store.edit { it[languagePref] = language.name }
}

private object KeyCipher {
    private const val ALIAS = "lasttap_api_key"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = cipher.iv + cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12))
    }
}
