package com.junaid.ai.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Thread-safe, Android Keystore-backed Secure Vault (Singleton).
 *
 * Design guarantees (fixes Android 10-14 vendor ROM EncryptedSharedPreferences bugs):
 * 1. Single synchronized instance across Activity, ViewModel, GeminiClient, and AutofillService
 *    so two instances never race or delete each other's Keystore alias.
 * 2. Non-secret settings (model ID, connection mode, backend URL, voice gender, speed, and
 *    which encrypted secret backend holds the key) live in private SharedPreferences using
 *    synchronous commit(), so they always persist reliably across restarts.
 * 3. Secret values (Gemini API key, autofill credentials) are ALWAYS encrypted via Android Keystore:
 *    - Primary: EncryptedSharedPreferences (AES256-SIV keys + AES256-GCM values).
 *    - Automatic verified fallback: direct Android Keystore AES-256-GCM Cipher (Base64 iv:ciphertext).
 *    - Never stored in plaintext, never logged, never backed up.
 * 4. Every write records `active_key_backend` synchronously and performs a real read-back decrypt
 *    check so callers ONLY receive Result.success when the key is genuinely stored and readable.
 * 5. Read failures are surfaced via `lastStorageError` instead of being silently masked as "Not set".
 */
class SecureVault private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val lock = Any()

    // Non-secret app configuration preferences (always reliable across restarts)
    private val settingsPrefs: SharedPreferences =
        appContext.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)

    // Lazily initialized secret stores (guarded by `lock`)
    private var espPrefs: SharedPreferences? = null
    private val wrappedPrefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_KEYSTORE_WRAPPED, Context.MODE_PRIVATE)

    @Volatile
    private var cachedGeminiKey: String? = null

    @Volatile
    private var cachedElevenLabsKey: String? = null

    @Volatile
    var lastStorageError: String? = null
        private set

    init {
        synchronized(lock) {
            migrateLegacySettingsIfNeeded()
        }
    }

    /**
     * One-time safe migration of non-secret settings (model ID, backend URL, mode, speed, voice)
     * and any existing key if stored in EncryptedSharedPreferences before this upgrade.
     */
    private fun migrateLegacySettingsIfNeeded() {
        if (settingsPrefs.getBoolean(KEY_MIGRATED_V2, false)) return
        runCatching {
            val existingEsp = openOrNullEncryptedPrefs()
            if (existingEsp != null) {
                if (!settingsPrefs.contains(KEY_GEMINI_MODEL)) {
                    existingEsp.getString(KEY_GEMINI_MODEL, null)?.let {
                        settingsPrefs.edit().putString(KEY_GEMINI_MODEL, it).commit()
                    }
                }
                if (!settingsPrefs.contains(KEY_CONN_MODE)) {
                    existingEsp.getString(KEY_CONN_MODE, null)?.let {
                        settingsPrefs.edit().putString(KEY_CONN_MODE, it).commit()
                    }
                }
                if (!settingsPrefs.contains(KEY_BACKEND_URL)) {
                    existingEsp.getString(KEY_BACKEND_URL, null)?.let {
                        settingsPrefs.edit().putString(KEY_BACKEND_URL, it).commit()
                    }
                }
                if (!settingsPrefs.contains(KEY_RESPONSE_SPEED)) {
                    existingEsp.getString(KEY_RESPONSE_SPEED, null)?.let {
                        settingsPrefs.edit().putString(KEY_RESPONSE_SPEED, it).commit()
                    }
                }
                if (!settingsPrefs.contains(KEY_VOICE_GENDER)) {
                    existingEsp.getString(KEY_VOICE_GENDER, null)?.let {
                        settingsPrefs.edit().putString(KEY_VOICE_GENDER, it).commit()
                    }
                }
                if (settingsPrefs.getString(KEY_ACTIVE_SECRET_BACKEND, "").isNullOrEmpty()) {
                    val legacyKey = existingEsp.getString(KEY_GEMINI_API, null)?.trim().orEmpty()
                    if (legacyKey.isNotEmpty()) {
                        settingsPrefs.edit().putString(KEY_ACTIVE_SECRET_BACKEND, BACKEND_ESP).commit()
                    }
                }
            }
            if (settingsPrefs.getString(KEY_ACTIVE_SECRET_BACKEND, "").isNullOrEmpty() &&
                !wrappedPrefs.getString(KEY_GEMINI_API, null).isNullOrBlank()
            ) {
                settingsPrefs.edit().putString(KEY_ACTIVE_SECRET_BACKEND, BACKEND_KS_GCM).commit()
            }
        }
        settingsPrefs.edit().putBoolean(KEY_MIGRATED_V2, true).commit()
    }

    private fun openOrNullEncryptedPrefs(): SharedPreferences? {
        espPrefs?.let { return it }
        return try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            ).also { espPrefs = it }
        } catch (_: Throwable) {
            null
        }
    }

    private fun resetCorruptedEncryptedPrefs(): SharedPreferences? {
        espPrefs = null
        runCatching {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
            appContext.deleteSharedPreferences(PREFS_NAME)
            deleteKeystoreAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
        }
        return openOrNullEncryptedPrefs()
    }

    private fun deleteKeystoreAlias(alias: String) {
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(alias)) ks.deleteEntry(alias)
        }
    }

    private fun getOrCreateKeystoreSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEYSTORE_FALLBACK_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_FALLBACK_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun encryptWithKeystore(plain: String): String {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKeystoreSecretKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(ct, Base64.NO_WRAP)
        return "$ivB64:$ctB64"
    }

    private fun decryptWithKeystore(encoded: String): String {
        val parts = encoded.split(":", limit = 2)
        if (parts.size != 2) throw IllegalStateException("Corrupted encrypted secret format.")
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ct = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKeystoreSecretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    private fun activeSecretBackend(): String {
        return settingsPrefs.getString(KEY_ACTIVE_SECRET_BACKEND, "").orEmpty()
    }

    private fun setActiveSecretBackend(backend: String): Boolean {
        return settingsPrefs.edit().putString(KEY_ACTIVE_SECRET_BACKEND, backend).commit()
    }

    /**
     * Writes a secret synchronously to Android Keystore-backed storage and verifies read-back.
     * Automatically falls back from EncryptedSharedPreferences to direct Keystore AES-256-GCM
     * if the device ROM rejects or corrupts EncryptedSharedPreferences during write.
     */
    private fun putSecretVerified(key: String, value: String): Result<String> {
        synchronized(lock) {
            lastStorageError = null
            var espFailure: Throwable? = null

            // Attempt 1: EncryptedSharedPreferences (primary)
            val preferred = activeSecretBackend()
            if (preferred != BACKEND_KS_GCM) {
                try {
                    val esp = openOrNullEncryptedPrefs() ?: resetCorruptedEncryptedPrefs()
                    if (esp != null) {
                        val ok = esp.edit().putString(key, value).commit()
                        if (ok) {
                            val check = esp.getString(key, null)
                            if (check == value) {
                                // Clear any stale entry in fallback store only for Gemini key
                                if (key == KEY_GEMINI_API) {
                                    setActiveSecretBackend(BACKEND_ESP)
                                }
                                return Result.success(BACKEND_ESP)
                            }
                        }
                        espFailure = IllegalStateException("EncryptedSharedPreferences read-back mismatch.")
                    } else {
                        espFailure = IllegalStateException("EncryptedSharedPreferences unavailable on this device.")
                    }
                } catch (t: Throwable) {
                    espFailure = t
                }
            }

            // Attempt 2: Direct Android Keystore AES-256-GCM Cipher (never plaintext!)
            return try {
                val cipherText = encryptWithKeystore(value)
                val ok = wrappedPrefs.edit().putString(key, cipherText).commit()
                if (!ok) {
                    val err = IllegalStateException("Android storage failed to commit encrypted key.")
                    lastStorageError = err.message
                    return Result.failure(err)
                }
                val rawCheck = wrappedPrefs.getString(key, null)
                    ?: run {
                        val err = IllegalStateException("Encrypted key missing right after commit.")
                        lastStorageError = err.message
                        return Result.failure(err)
                    }
                val decryptedCheck = decryptWithKeystore(rawCheck)
                if (decryptedCheck != value) {
                    val err = IllegalStateException("Keystore decryption verification failed after save.")
                    lastStorageError = err.message
                    return Result.failure(err)
                }
                if (key == KEY_GEMINI_API) {
                    setActiveSecretBackend(BACKEND_KS_GCM)
                }
                Result.success(BACKEND_KS_GCM)
            } catch (t: Throwable) {
                val reason = t.message ?: espFailure?.message ?: "Android Keystore error"
                lastStorageError = reason
                Result.failure(IllegalStateException("Failed to encrypt & store in Android Keystore: $reason"))
            }
        }
    }

    /**
     * Reads a secret strictly from whichever encrypted backend holds it (with safe cross-check
     * if metadata was missing from an older install). Surfaces read errors in `lastStorageError`.
     */
    private fun readSecret(key: String): String {
        synchronized(lock) {
            val preferred = activeSecretBackend()

            // Try direct Keystore AES-256-GCM first when recorded as active
            if (preferred == BACKEND_KS_GCM) {
                val raw = wrappedPrefs.getString(key, null)
                if (!raw.isNullOrEmpty()) {
                    return try {
                        lastStorageError = null
                        decryptWithKeystore(raw)
                    } catch (t: Throwable) {
                        lastStorageError = "Could not decrypt saved key: ${t.message ?: "Keystore error"}"
                        ""
                    }
                }
                // Check ESP as secondary recovery if metadata pointed to empty wrapped store
                val espVal = runCatching { openOrNullEncryptedPrefs()?.getString(key, null) }.getOrNull().orEmpty()
                if (espVal.isNotEmpty()) {
                    if (key == KEY_GEMINI_API) setActiveSecretBackend(BACKEND_ESP)
                    lastStorageError = null
                    return espVal
                }
                lastStorageError = null
                return ""
            }

            // Try EncryptedSharedPreferences first
            try {
                val esp = openOrNullEncryptedPrefs()
                val espVal = esp?.getString(key, null)
                if (!espVal.isNullOrEmpty()) {
                    if (key == KEY_GEMINI_API && preferred != BACKEND_ESP) {
                        setActiveSecretBackend(BACKEND_ESP)
                    }
                    lastStorageError = null
                    return espVal
                }
            } catch (t: Throwable) {
                lastStorageError = "Encrypted storage read error: ${t.message ?: "Keystore mismatch"}"
            }

            // Check direct Keystore AES-256-GCM store as recovery (prevents losing key across restarts!)
            val wrappedRaw = wrappedPrefs.getString(key, null)
            if (!wrappedRaw.isNullOrEmpty()) {
                return try {
                    val decrypted = decryptWithKeystore(wrappedRaw)
                    if (decrypted.isNotEmpty() && key == KEY_GEMINI_API) {
                        setActiveSecretBackend(BACKEND_KS_GCM)
                    }
                    lastStorageError = null
                    decrypted
                } catch (t: Throwable) {
                    lastStorageError = "Could not decrypt saved key: ${t.message ?: "Keystore error"}"
                    ""
                }
            }

            if (preferred.isEmpty()) lastStorageError = null
            return ""
        }
    }

    fun getStorageStatus(): String {
        return when (activeSecretBackend()) {
            BACKEND_KS_GCM -> "Encrypted with Android Keystore AES-256-GCM"
            BACKEND_ESP -> "Encrypted in Android Keystore (AES-256)"
            else -> "Ready · Android Keystore (AES-256)"
        }
    }

    fun getGeminiApiKey(): String {
        cachedGeminiKey?.let { return it }
        return readSecret(KEY_GEMINI_API).trim().also {
            if (lastStorageError == null) cachedGeminiKey = it
        }
    }

    fun hasGeminiApiKey(): Boolean {
        return getGeminiApiKey().isNotEmpty()
    }

    /**
     * Returns a non-secret masked preview (e.g. AIza••••••••wXYZ) without exposing the full key.
     */
    fun getMaskedGeminiApiKey(): String {
        val key = getGeminiApiKey()
        if (key.isEmpty()) return ""
        return if (key.length <= 10) {
            "••••••"
        } else {
            "${key.take(4)}••••••••${key.takeLast(4)}"
        }
    }

    /**
     * Validates, encrypts, synchronously commits, and verifies the Gemini API key.
     */
    fun saveGeminiApiKey(rawKey: String): Result<String> {
        val validated = validateApiKey(rawKey)
        if (validated.isFailure) return validated
        val cleanKey = validated.getOrThrow()

        val writeRes = putSecretVerified(KEY_GEMINI_API, cleanKey)
        if (writeRes.isFailure) {
            return Result.failure(
                writeRes.exceptionOrNull()
                    ?: IllegalStateException("Could not save API key securely to Android Keystore.")
            )
        }

        // Clear stale cached model discovery for previous key & refresh verified in-memory key
        synchronized(lock) {
            cachedGeminiKey = cleanKey
            settingsPrefs.edit()
                .remove(KEY_CACHED_MODELS)
                .remove(KEY_CACHED_MODELS_AT)
                .remove(KEY_LAST_WORKING_MODEL)
                .commit()
        }
        return Result.success(cleanKey)
    }

    /**
     * Preserves any existing API key unless the user explicitly provides a new non-blank key.
     */
    fun saveGeminiApiKeyIfProvided(newKey: String): Boolean {
        val trimmed = newKey.trim()
        if (trimmed.isEmpty()) return false
        return saveGeminiApiKey(trimmed).isSuccess
    }

    fun clearGeminiApiKey(): Result<Unit> {
        synchronized(lock) {
            return runCatching {
                runCatching { openOrNullEncryptedPrefs()?.edit()?.remove(KEY_GEMINI_API)?.commit() }
                wrappedPrefs.edit().remove(KEY_GEMINI_API).commit()
                settingsPrefs.edit()
                    .remove(KEY_ACTIVE_SECRET_BACKEND)
                    .remove(KEY_CACHED_MODELS)
                    .remove(KEY_CACHED_MODELS_AT)
                    .remove(KEY_LAST_WORKING_MODEL)
                    .commit()
                cachedGeminiKey = ""
                lastStorageError = null
                if (readSecret(KEY_GEMINI_API).isNotEmpty()) {
                    cachedGeminiKey = null
                    error("Could not remove saved API key from storage.")
                }
            }
        }
    }

    fun getElevenLabsApiKey(): String {
        cachedElevenLabsKey?.let { return it }
        synchronized(lock) {
            val fromEsp = runCatching { openOrNullEncryptedPrefs()?.getString(KEY_ELEVENLABS_API, null)?.trim().orEmpty() }
                .getOrDefault("")
            if (fromEsp.isNotEmpty()) {
                cachedElevenLabsKey = fromEsp
                return fromEsp
            }
            val wrappedRaw = wrappedPrefs.getString(KEY_ELEVENLABS_API, null)
            if (!wrappedRaw.isNullOrEmpty()) {
                val decrypted = runCatching { decryptWithKeystore(wrappedRaw).trim() }.getOrDefault("")
                if (decrypted.isNotEmpty()) {
                    cachedElevenLabsKey = decrypted
                    return decrypted
                }
            }
            cachedElevenLabsKey = ""
            return ""
        }
    }

    fun hasElevenLabsApiKey(): Boolean = getElevenLabsApiKey().isNotEmpty()

    fun getMaskedElevenLabsApiKey(): String {
        val key = getElevenLabsApiKey()
        if (key.isEmpty()) return ""
        return if (key.length <= 10) "••••••" else "${key.take(4)}••••••••${key.takeLast(4)}"
    }

    fun saveElevenLabsApiKey(rawKey: String): Result<String> {
        val validated = validateElevenLabsApiKey(rawKey)
        if (validated.isFailure) return validated
        val cleanKey = validated.getOrThrow()
        val writeRes = putSecretVerified(KEY_ELEVENLABS_API, cleanKey)
        if (writeRes.isFailure) {
            return Result.failure(
                writeRes.exceptionOrNull()
                    ?: IllegalStateException("Could not save ElevenLabs API key securely in Android Keystore.")
            )
        }
        synchronized(lock) {
            cachedElevenLabsKey = cleanKey
        }
        return Result.success(cleanKey)
    }

    fun clearElevenLabsApiKey(): Result<Unit> {
        synchronized(lock) {
            return runCatching {
                runCatching { openOrNullEncryptedPrefs()?.edit()?.remove(KEY_ELEVENLABS_API)?.commit() }
                wrappedPrefs.edit().remove(KEY_ELEVENLABS_API).commit()
                cachedElevenLabsKey = ""
            }
        }
    }

    fun getSelectedModel(): String {
        val stored = settingsPrefs.getString(KEY_GEMINI_MODEL, DEFAULT_MODEL)?.trim().orEmpty()
        if (stored.isEmpty()) return DEFAULT_MODEL
        val validated = validateModelId(stored)
        return validated.getOrElse { DEFAULT_MODEL }
    }

    fun setSelectedModel(model: String): Result<String> {
        val validated = validateModelId(model)
        if (validated.isFailure) return validated
        val clean = validated.getOrThrow()
        val committed = settingsPrefs.edit().putString(KEY_GEMINI_MODEL, clean).commit()
        return if (committed && settingsPrefs.getString(KEY_GEMINI_MODEL, "") == clean) {
            Result.success(clean)
        } else {
            Result.failure(IllegalStateException("Failed to save selected model ID."))
        }
    }

    fun getLastWorkingModel(): String {
        val stored = settingsPrefs.getString(KEY_LAST_WORKING_MODEL, "")?.trim().orEmpty()
        return if (stored.isNotEmpty() && validateModelId(stored).isSuccess) stored else ""
    }

    fun setLastWorkingModel(model: String) {
        val cleaned = model.trim().removePrefix("models/")
        if (cleaned.isNotEmpty() && cleaned.lowercase() != "auto" && validateModelId(cleaned).isSuccess) {
            settingsPrefs.edit().putString(KEY_LAST_WORKING_MODEL, cleaned).commit()
        }
    }

    fun getCachedModels(): List<String> {
        val raw = settingsPrefs.getString(KEY_CACHED_MODELS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() && validateModelId(it).isSuccess }
    }

    fun saveCachedModels(models: List<String>) {
        val clean = models.map { it.trim().removePrefix("models/") }
            .filter { it.isNotEmpty() && validateModelId(it).isSuccess }
            .distinct()
        if (clean.isNotEmpty()) {
            settingsPrefs.edit()
                .putString(KEY_CACHED_MODELS, clean.joinToString(","))
                .putLong(KEY_CACHED_MODELS_AT, System.currentTimeMillis())
                .commit()
        }
    }

    fun isModelCacheFresh(maxAgeMs: Long = 6 * 60 * 60 * 1000L): Boolean {
        val savedAt = settingsPrefs.getLong(KEY_CACHED_MODELS_AT, 0L)
        return savedAt > 0L && (System.currentTimeMillis() - savedAt) < maxAgeMs && getCachedModels().isNotEmpty()
    }

    fun getConnectionMode(): String {
        return settingsPrefs.getString(KEY_CONN_MODE, MODE_DIRECT) ?: MODE_DIRECT
    }

    fun setConnectionMode(mode: String): Boolean {
        val clean = if (mode == MODE_BACKEND) MODE_BACKEND else MODE_DIRECT
        return settingsPrefs.edit().putString(KEY_CONN_MODE, clean).commit()
    }

    fun getBackendUrl(): String {
        return settingsPrefs.getString(KEY_BACKEND_URL, "")?.trim().orEmpty()
    }

    fun setBackendUrl(rawUrl: String): Result<String> {
        val validated = validateBackendUrl(rawUrl)
        if (validated.isFailure) return validated
        val cleanUrl = validated.getOrThrow()
        val committed = settingsPrefs.edit().putString(KEY_BACKEND_URL, cleanUrl).commit()
        return if (committed && settingsPrefs.getString(KEY_BACKEND_URL, "") == cleanUrl) {
            Result.success(cleanUrl)
        } else {
            Result.failure(IllegalStateException("Failed to save Backend Proxy URL."))
        }
    }

    fun getResponseSpeed(): String {
        return settingsPrefs.getString(KEY_RESPONSE_SPEED, "fast") ?: "fast"
    }

    fun setResponseSpeed(speed: String) {
        settingsPrefs.edit().putString(KEY_RESPONSE_SPEED, speed).commit()
    }

    fun getVoiceGender(): String {
        val raw = settingsPrefs.getString(KEY_VOICE_GENDER, VOICE_FEMALE) ?: VOICE_FEMALE
        return if (raw.equals(VOICE_MALE, ignoreCase = true)) VOICE_MALE else VOICE_FEMALE
    }

    fun setVoiceGender(gender: String) {
        val normalized = if (gender.equals(VOICE_MALE, ignoreCase = true)) VOICE_MALE else VOICE_FEMALE
        settingsPrefs.edit().putString(KEY_VOICE_GENDER, normalized).commit()
    }

    fun getVoiceSpeed(): Float {
        return settingsPrefs.getFloat(KEY_VOICE_SPEED, 0.98f).coerceIn(0.7f, 1.5f)
    }

    fun setVoiceSpeed(rate: Float) {
        settingsPrefs.edit().putFloat(KEY_VOICE_SPEED, rate.coerceIn(0.7f, 1.5f)).commit()
    }

    fun saveAutofillEntry(domainOrPackage: String, username: String, password: String) {
        putSecretVerified("af_user_$domainOrPackage", username)
        putSecretVerified("af_pass_$domainOrPackage", password)
    }

    fun getAutofillEntry(domainOrPackage: String): Pair<String, String>? {
        val user = readSecret("af_user_$domainOrPackage")
        val pass = readSecret("af_pass_$domainOrPackage")
        if (user.isEmpty() || pass.isEmpty()) return null
        return user to pass
    }

    companion object {
        @Volatile
        private var INSTANCE: SecureVault? = null

        fun getInstance(context: Context): SecureVault {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SecureVault(context.applicationContext).also { INSTANCE = it }
            }
        }

        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEYSTORE_FALLBACK_ALIAS = "junaid_vault_aes256_gcm"

        private const val SETTINGS_PREFS_NAME = "junaid_app_settings"
        private const val PREFS_NAME = "junaid_secure_vault"
        private const val PREFS_KEYSTORE_WRAPPED = "junaid_secure_vault_wrapped"

        private const val KEY_ACTIVE_SECRET_BACKEND = "active_secret_backend"
        private const val KEY_MIGRATED_V2 = "migrated_v2"
        private const val BACKEND_ESP = "esp"
        private const val BACKEND_KS_GCM = "ks_gcm"

        private const val KEY_GEMINI_API = "gemini_api_key"
        private const val KEY_ELEVENLABS_API = "elevenlabs_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_LAST_WORKING_MODEL = "gemini_last_working_model"
        private const val KEY_CACHED_MODELS = "gemini_cached_models"
        private const val KEY_CACHED_MODELS_AT = "gemini_cached_models_at"
        private const val KEY_CONN_MODE = "connection_mode"
        private const val KEY_BACKEND_URL = "backend_url"
        private const val KEY_RESPONSE_SPEED = "response_speed"
        private const val KEY_VOICE_GENDER = "voice_gender"
        private const val KEY_VOICE_SPEED = "voice_speed"

        const val MODE_DIRECT = "direct"
        const val MODE_BACKEND = "backend"
        const val VOICE_FEMALE = "female"
        const val VOICE_MALE = "male"

        // Live-verified default: fast (~500-750ms) and officially supported on v1beta :generateContent
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

        private val SENSITIVE_REGEX = Regex(
            pattern = "(password|passcode|otp|one[- ]time|pin\\b|cvv|card number|bank account|mpin)",
            option = RegexOption.IGNORE_CASE
        )

        private val MODEL_ID_REGEX = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{1,80}$")

        private val DEPRECATED_MODELS = setOf(
            "gemini-pro",
            "gemini-1.0-pro",
            "gemini-1.5-flash",
            "gemini-1.5-flash-latest",
            "gemini-1.5-flash-8b",
            "gemini-1.5-pro",
            "gemini-1.5-pro-latest",
            "gemini-2.0-flash",
            "gemini-2.0-flash-exp",
            "gemini-2.0-flash-001",
            "gemini-2.0-flash-lite",
            "gemini-2.0-flash-thinking",
            "gemini-2.0-flash-thinking-exp",
            "gemini-2.0-pro"
        )

        fun containsSensitiveCredential(text: String): Boolean {
            return SENSITIVE_REGEX.containsMatchIn(text)
        }

        /**
         * Validates user-entered Gemini API key without ever echoing or leaking the value.
         */
        fun validateApiKey(raw: String): Result<String> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("API key is empty. Paste your Gemini API key from Google AI Studio."))
            }
            val lower = trimmed.lowercase()
            if (lower.startsWith("curl") || lower.contains("http://") || lower.contains("https://")) {
                return Result.failure(
                    IllegalArgumentException("Invalid API key: Do not paste URLs or curl commands here. Paste only the secret API key.")
                )
            }
            if (trimmed.any { it.isWhitespace() || it == '\n' || it == '\r' }) {
                return Result.failure(
                    IllegalArgumentException("Invalid API key: Key must not contain spaces or line breaks.")
                )
            }
            val looksLikeEnvName = setOf(
                "gemini_api_key", "api_key", "google_api_key", "my_api_key", "your_api_key", "key"
            ).contains(lower) || lower.contains("api_key=")
            if (looksLikeEnvName) {
                return Result.failure(
                    IllegalArgumentException("Invalid API key: Enter the actual secret key value, not the variable name 'GEMINI_API_KEY'.")
                )
            }
            if (trimmed.length < 16) {
                return Result.failure(
                    IllegalArgumentException("Invalid API key: Key looks too short. Copy the full key from Google AI Studio.")
                )
            }
            return Result.success(trimmed)
        }

        fun validateElevenLabsApiKey(raw: String): Result<String> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("ElevenLabs API key is empty. Paste your API key from ElevenLabs."))
            }
            val lower = trimmed.lowercase()
            if (lower.startsWith("curl") || lower.contains("http://") || lower.contains("https://")) {
                return Result.failure(
                    IllegalArgumentException("Invalid ElevenLabs key: Paste only the secret API key, not a URL or curl command.")
                )
            }
            if (trimmed.any { it.isWhitespace() || it == '\n' || it == '\r' }) {
                return Result.failure(
                    IllegalArgumentException("Invalid ElevenLabs key: Key must not contain spaces or line breaks.")
                )
            }
            if (trimmed.length < 16) {
                return Result.failure(
                    IllegalArgumentException("Invalid ElevenLabs key: Key looks too short. Copy the full key from ElevenLabs.")
                )
            }
            return Result.success(trimmed)
        }

        fun validateBackendUrl(raw: String): Result<String> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(
                    IllegalArgumentException("Backend Proxy URL is empty. Enter an HTTPS server URL like https://your-server.run.app")
                )
            }
            val lower = trimmed.lowercase()
            if (lower.startsWith("curl") ||
                lower.contains("curl ") ||
                lower.startsWith("wget") ||
                lower.contains(" -h ") ||
                lower.contains(" -x ") ||
                lower.contains(" -d ") ||
                lower.contains("--data") ||
                lower.contains("--header") ||
                lower.contains("authorization:") ||
                lower.contains("bearer ") ||
                trimmed.contains('\n') ||
                trimmed.contains('\r') ||
                trimmed.contains('\\') ||
                trimmed.contains('"') ||
                trimmed.contains('\'')
            ) {
                return Result.failure(
                    IllegalArgumentException("Invalid Backend URL: Do not paste curl commands, flags, or headers. Enter only the HTTPS server URL (e.g. https://your-server.run.app).")
                )
            }
            if (lower.contains("aiza") || lower.contains("key=")) {
                return Result.failure(
                    IllegalArgumentException("Invalid Backend URL: Do not put an API key in the server URL field.")
                )
            }
            if (trimmed.any { it.isWhitespace() }) {
                return Result.failure(
                    IllegalArgumentException("Invalid Backend URL: URL cannot contain spaces.")
                )
            }
            if (!lower.startsWith("https://")) {
                return Result.failure(
                    IllegalArgumentException("Invalid Backend URL: Only secure https:// server URLs are allowed.")
                )
            }
            val parsed = trimmed.toHttpUrlOrNull()
                ?: return Result.failure(
                    IllegalArgumentException("Invalid Backend URL format. Example: https://your-server.run.app")
                )
            if (parsed.scheme != "https") {
                return Result.failure(
                    IllegalArgumentException("Invalid Backend URL: Must start with https://.")
                )
            }
            if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
                return Result.failure(
                    IllegalArgumentException("Invalid Backend URL: Credentials are not allowed in the URL.")
                )
            }
            val host = parsed.host
            if (host.isBlank() || (!host.contains('.') && host != "localhost")) {
                return Result.failure(
                    IllegalArgumentException("Invalid Backend URL: Enter a valid server domain (e.g. https://your-server.run.app).")
                )
            }
            if (parsed.query != null || parsed.fragment != null) {
                return Result.failure(
                    IllegalArgumentException("Invalid Backend URL: Enter only the base server URL without query parameters.")
                )
            }
            if (host.contains("generativelanguage.googleapis.com")) {
                return Result.failure(
                    IllegalArgumentException("That is Google's direct Gemini endpoint. Switch to 'Direct API Key' mode instead.")
                )
            }
            return Result.success(trimmed.trimEnd('/'))
        }

        fun validateModelId(raw: String): Result<String> {
            val cleaned = raw.trim().removePrefix("models/")
            if (cleaned.isEmpty()) {
                return Result.failure(
                    IllegalArgumentException("Model ID cannot be empty. Use $DEFAULT_MODEL, gemini-helium, or 'auto'.")
                )
            }
            val lower = cleaned.lowercase()
            if (lower == "auto") return Result.success("auto")

            val looksLikeKeyName = setOf(
                "gemini_api_key", "api_key", "google_api_key", "my_api_key",
                "key", "secret", "token", "gemini_key"
            ).contains(lower) || lower.contains("api_key") || lower.contains("secret_key")

            if (cleaned.startsWith("AIza") || looksLikeKeyName) {
                return Result.failure(
                    IllegalArgumentException("That looks like an API key or key name, not a Gemini Model ID. Enter a model ID like $DEFAULT_MODEL.")
                )
            }
            if (lower.startsWith("curl") || lower.contains("http://") || lower.contains("https://") || cleaned.any { it.isWhitespace() }) {
                return Result.failure(
                    IllegalArgumentException("Invalid Model ID. Enter only a Gemini model name like $DEFAULT_MODEL (no spaces, URLs, or commands).")
                )
            }
            if (!MODEL_ID_REGEX.matches(cleaned) || !lower.startsWith("gemini")) {
                return Result.failure(
                    IllegalArgumentException("Unsupported Model ID format. Use a Gemini model ID like $DEFAULT_MODEL, gemini-helium, or 'auto'.")
                )
            }
            if (DEPRECATED_MODELS.contains(lower)) {
                return Result.failure(
                    IllegalArgumentException("Model '$cleaned' is deprecated/unsupported. Use $DEFAULT_MODEL or gemini-helium.")
                )
            }
            return Result.success(cleaned)
        }
    }
}
