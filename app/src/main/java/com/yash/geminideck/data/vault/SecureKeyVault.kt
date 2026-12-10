package com.yash.geminideck.data.vault

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.yash.geminideck.data.model.DeckPreferences
import com.yash.geminideck.data.model.LedMode
import com.yash.geminideck.data.model.VaultCredentials
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(name = "geminideck_vault")

/**
 * Hardware-backed Android Keystore (AES/GCM/NoPadding) + Jetpack Preferences DataStore vault.
 * Replaces the deprecated androidx.security:security-crypto library.
 */
class SecureKeyVault(private val context: Context) {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "geminideck_aes_gcm_master_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        // Encrypted Base64(IV + Ciphertext) secret keys
        private val ENC_SPOTIFY_CLIENT_ID = stringPreferencesKey("enc_spotify_client_id")
        private val ENC_GEMINI_API_KEY = stringPreferencesKey("enc_gemini_api_key")
        private val ENC_GROQ_API_KEY = stringPreferencesKey("enc_groq_api_key")
        private val ENC_SPOTIFY_ACCESS_TOKEN = stringPreferencesKey("enc_spotify_access_token")
        private val ENC_SPOTIFY_REFRESH_TOKEN = stringPreferencesKey("enc_spotify_refresh_token")
        private val ENC_PKCE_VERIFIER = stringPreferencesKey("enc_pkce_verifier")
        private val ENC_OAUTH_STATE = stringPreferencesKey("enc_oauth_state")

        // Non-secret preferences
        private val KEY_TOKEN_EXPIRY = longPreferencesKey("sp_token_expiry_ms")
        private val KEY_LIVE_PLAYLIST_ID = stringPreferencesKey("sp_live_playlist_id")
        private val KEY_GEMINI_MODEL = stringPreferencesKey("gemini_primary_model")
        private val KEY_GEMINI_VOICE = stringPreferencesKey("gemini_tts_voice")
        private val KEY_GROQ_VOICE = stringPreferencesKey("groq_tts_voice")
        private val KEY_RADIO_SEGUE = booleanPreferencesKey("radio_segue_enabled")
        private val KEY_VOICE_MUTED = booleanPreferencesKey("voice_muted")
        private val KEY_SCRATCH_FX = booleanPreferencesKey("scratch_fx_enabled")
        private val KEY_LED_MODE = stringPreferencesKey("led_mode")
        private val KEY_DEMO_MODE = booleanPreferencesKey("demo_mode")
        private val KEY_DISCOVERY_RATIO = intPreferencesKey("discovery_ratio")

        val GEMINI_MODEL_CHAIN = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.6-flash",
            "gemini-3.8-flash"
        )
        val GEMINI_VOICES = listOf("Charon", "Fenrir", "Puck", "Kore", "Aoede")
        val GROQ_VOICES = listOf("troy", "daniel", "austin", "hannah", "autumn", "diana")
    }

    @Synchronized
    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = runCatching { keyStore.getKey(KEY_ALIAS, null) as? SecretKey }.getOrNull()
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        if (plainText.isBlank()) return ""
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv // 12 bytes
            val cipherBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val ctB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            "$ivB64:$ctB64"
        }.getOrDefault("")
    }

    private fun decrypt(payload: String?): String {
        if (payload.isNullOrBlank()) return ""
        val parts = payload.split(":")
        if (parts.size != 2) return ""
        return try {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    val credentialsFlow: Flow<VaultCredentials> = context.vaultDataStore.data.map { prefs ->
        VaultCredentials(
            spotifyClientId = decrypt(prefs[ENC_SPOTIFY_CLIENT_ID]),
            geminiApiKey = decrypt(prefs[ENC_GEMINI_API_KEY]),
            groqApiKey = decrypt(prefs[ENC_GROQ_API_KEY]),
            spotifyAccessToken = decrypt(prefs[ENC_SPOTIFY_ACCESS_TOKEN]),
            spotifyRefreshToken = decrypt(prefs[ENC_SPOTIFY_REFRESH_TOKEN]),
            spotifyTokenExpiryMs = prefs[KEY_TOKEN_EXPIRY] ?: 0L,
            livePlaylistId = prefs[KEY_LIVE_PLAYLIST_ID] ?: ""
        )
    }

    val preferencesFlow: Flow<DeckPreferences> = context.vaultDataStore.data.map { prefs ->
        val model = prefs[KEY_GEMINI_MODEL]?.takeIf { it in GEMINI_MODEL_CHAIN } ?: GEMINI_MODEL_CHAIN.first()
        DeckPreferences(
            primaryGeminiModel = model,
            geminiVoice = prefs[KEY_GEMINI_VOICE] ?: "Charon",
            groqVoice = prefs[KEY_GROQ_VOICE] ?: "troy",
            radioSegueEnabled = prefs[KEY_RADIO_SEGUE] ?: true,
            voiceMuted = prefs[KEY_VOICE_MUTED] ?: false,
            scratchFxEnabled = prefs[KEY_SCRATCH_FX] ?: true,
            ledMode = LedMode.fromLabel(prefs[KEY_LED_MODE]),
            demoMode = prefs[KEY_DEMO_MODE] ?: false,
            discoveryRatio = (prefs[KEY_DISCOVERY_RATIO] ?: 50).coerceIn(0, 100)
        )
    }

    suspend fun getCredentials(): VaultCredentials = credentialsFlow.first()

    suspend fun getPreferences(): DeckPreferences = preferencesFlow.first()

    suspend fun saveApiKeys(
        spotifyClientId: String,
        geminiApiKey: String,
        groqApiKey: String,
        primaryGeminiModel: String
    ) {
        context.vaultDataStore.edit { prefs ->
            setOrRemove(prefs, ENC_SPOTIFY_CLIENT_ID, spotifyClientId.trim())
            setOrRemove(prefs, ENC_GEMINI_API_KEY, geminiApiKey.trim())
            setOrRemove(prefs, ENC_GROQ_API_KEY, groqApiKey.trim())
            prefs[KEY_GEMINI_MODEL] = primaryGeminiModel.takeIf { it in GEMINI_MODEL_CHAIN }
                ?: GEMINI_MODEL_CHAIN.first()
        }
    }

    suspend fun savePkceSession(verifier: String, state: String) {
        context.vaultDataStore.edit { prefs ->
            prefs[ENC_PKCE_VERIFIER] = encrypt(verifier)
            prefs[ENC_OAUTH_STATE] = encrypt(state)
        }
    }

    suspend fun readAndClearPkceSession(): Pair<String, String> {
        val prefs = context.vaultDataStore.data.first()
        val verifier = decrypt(prefs[ENC_PKCE_VERIFIER])
        val state = decrypt(prefs[ENC_OAUTH_STATE])
        context.vaultDataStore.edit { mutable ->
            mutable.remove(ENC_PKCE_VERIFIER)
            mutable.remove(ENC_OAUTH_STATE)
        }
        return verifier to state
    }

    suspend fun saveSpotifyTokens(accessToken: String, refreshToken: String?, expiryMs: Long) {
        context.vaultDataStore.edit { prefs ->
            prefs[ENC_SPOTIFY_ACCESS_TOKEN] = encrypt(accessToken)
            if (!refreshToken.isNullOrBlank()) {
                prefs[ENC_SPOTIFY_REFRESH_TOKEN] = encrypt(refreshToken)
            }
            prefs[KEY_TOKEN_EXPIRY] = expiryMs
        }
    }

    suspend fun clearSpotifyTokens() {
        context.vaultDataStore.edit { prefs ->
            prefs.remove(ENC_SPOTIFY_ACCESS_TOKEN)
            prefs.remove(ENC_SPOTIFY_REFRESH_TOKEN)
            prefs.remove(KEY_TOKEN_EXPIRY)
        }
    }

    suspend fun saveLivePlaylistId(playlistId: String?) {
        context.vaultDataStore.edit { prefs ->
            if (playlistId.isNullOrBlank()) prefs.remove(KEY_LIVE_PLAYLIST_ID)
            else prefs[KEY_LIVE_PLAYLIST_ID] = playlistId
        }
    }

    suspend fun updatePreferences(transform: (DeckPreferences) -> DeckPreferences) {
        val current = getPreferences()
        val updated = transform(current)
        context.vaultDataStore.edit { prefs ->
            prefs[KEY_GEMINI_MODEL] = updated.primaryGeminiModel
            prefs[KEY_GEMINI_VOICE] = updated.geminiVoice
            prefs[KEY_GROQ_VOICE] = updated.groqVoice
            prefs[KEY_RADIO_SEGUE] = updated.radioSegueEnabled
            prefs[KEY_VOICE_MUTED] = updated.voiceMuted
            prefs[KEY_SCRATCH_FX] = updated.scratchFxEnabled
            prefs[KEY_LED_MODE] = updated.ledMode.name
            prefs[KEY_DEMO_MODE] = updated.demoMode
            prefs[KEY_DISCOVERY_RATIO] = updated.discoveryRatio.coerceIn(0, 100)
        }
    }

    private fun setOrRemove(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        key: Preferences.Key<String>,
        value: String
    ) {
        if (value.isBlank()) prefs.remove(key)
        else prefs[key] = encrypt(value)
    }
}
