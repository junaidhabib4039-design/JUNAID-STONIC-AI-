package com.junaid.ai.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.junaid.ai.BuildConfig
import com.junaid.ai.security.SecureVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class ElevenLabsStatus(
    val configured: Boolean = false,
    val liveAgentConfigured: Boolean = false
)

/**
 * ElevenLabs Studio Voice Engine (Standalone Direct API Key + Optional Server Proxy).
 *
 * - Supports Boss's ElevenLabs API Key saved securely in Android Keystore (API key only — no
 *   Model ID, Agent ID, or Voice ID fields required!) so installed standalone APKs speak in
 *   loud, crystal-clear 44.1 kHz studio voice without needing a separate server.
 * - Routes ALL playback strictly through the main loudspeaker using USAGE_MEDIA +
 *   CONTENT_TYPE_MUSIC + MODE_NORMAL (eliminates dim/muffled "underground bunker" sound).
 * - Auto-detects Hindi ("hi"), Urdu ("ur"), and English ("en") and matches Male/Female voice.
 * - Falls back seamlessly to the optional HTTPS proxy or Android VoiceEngine if unavailable.
 */
class ElevenLabsLiveClient(
    private val context: Context,
    private val vault: SecureVault
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null

    private val mediaMusicAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val wsClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val audioLock = Any()
    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var currentOutputSampleRate: Int = 16000
    private var recordJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null
    private var activeTempAudioFile: File? = null
    private var userStopped = false

    private var cachedStatus: ElevenLabsStatus? = null
    private var cachedStatusAtMs: Long = 0L

    private val _isConnecting = MutableStateFlow(false)
    val isConnecting: StateFlow<Boolean> = _isConnecting

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected

    private val _aiSpeaking = MutableStateFlow(false)
    val aiSpeaking: StateFlow<Boolean> = _aiSpeaking

    private val _liveUserText = MutableStateFlow("")
    val liveUserText: StateFlow<String> = _liveUserText

    private val _liveAiText = MutableStateFlow("")
    val liveAiText: StateFlow<String> = _liveAiText

    private fun ensureLoudspeakerMode() {
        runCatching {
            if (audioManager.mode != AudioManager.MODE_NORMAL) {
                audioManager.mode = AudioManager.MODE_NORMAL
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = true
            }
        }
    }

    private fun requestSpeechFocus() {
        ensureLoudspeakerMode()
        runCatching {
            if (audioFocusRequest == null) {
                audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(mediaMusicAttrs)
                    .setAcceptsDelayedFocusGain(false)
                    .build()
            }
            audioFocusRequest?.let { audioManager.requestAudioFocus(it) }
        }
    }

    private fun abandonSpeechFocus() {
        runCatching { audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) } }
    }

    /**
     * Live-verifies an ElevenLabs API key directly against ElevenLabs without requiring
     * any Model ID, Agent ID, or Voice ID. Supports both full keys and TTS-only keys.
     */
    suspend fun verifyApiKey(rawKey: String): Result<String> = withContext(Dispatchers.IO) {
        val check = SecureVault.validateElevenLabsApiKey(rawKey)
        if (check.isFailure) return@withContext Result.failure(check.exceptionOrNull()!!)
        val key = check.getOrThrow()

        runCatching {
            val userReq = Request.Builder()
                .url("$ELEVENLABS_API_BASE/voices")
                .header("xi-api-key", key)
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(userReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    return@withContext Result.success("ElevenLabs Voice connected")
                }
                if (resp.code == 401 || resp.code == 403) {
                    // Check if restricted key still allows direct TTS call (some keys omit voices_read)
                    val testTts = synthesizeDirectBytes(key, "Hi", VoiceGender.FEMALE, "en")
                    if (testTts != null && testTts.isNotEmpty()) {
                        return@withContext Result.success("ElevenLabs Voice connected")
                    }
                    throw IllegalStateException("Invalid ElevenLabs API key or missing Text-to-Speech permission.")
                }
                if (resp.code == 429) {
                    throw IllegalStateException("ElevenLabs rate limit reached. Try again in a moment.")
                }
                // Try lightweight TTS verification if /voices returns an unexpected status
                val testTts = synthesizeDirectBytes(key, "Hi", VoiceGender.FEMALE, "en")
                if (testTts != null && testTts.isNotEmpty()) {
                    return@withContext Result.success("ElevenLabs Voice connected")
                }
                throw IllegalStateException("Could not verify ElevenLabs key (${resp.code}). Check internet and retry.")
            }
        }
    }

    fun getProxyBaseUrl(): String {
        val fromVault = vault.getBackendUrl().trim().trimEnd('/')
        if (isValidHttpsProxy(fromVault)) return fromVault
        val fromBuild = BuildConfig.ELEVENLABS_PROXY_URL.trim().trimEnd('/')
        if (isValidHttpsProxy(fromBuild)) return fromBuild
        return ""
    }

    fun hasProxyUrl(): Boolean = getProxyBaseUrl().isNotEmpty()

    private fun isValidHttpsProxy(url: String): Boolean {
        return url.startsWith("https://", ignoreCase = true) && !url.contains(" ")
    }

    suspend fun checkStatus(forceRefresh: Boolean = false): ElevenLabsStatus = withContext(Dispatchers.IO) {
        if (vault.hasElevenLabsApiKey()) {
            return@withContext ElevenLabsStatus(configured = true, liveAgentConfigured = false)
        }
        val base = getProxyBaseUrl()
        if (base.isEmpty()) return@withContext ElevenLabsStatus()
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedStatus != null && (now - cachedStatusAtMs) < 60_000L) {
            return@withContext cachedStatus!!
        }
        val status = runCatching {
            val req = Request.Builder()
                .url("$base/api/elevenlabs/status")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ElevenLabsStatus()
                val raw = resp.body?.string().orEmpty()
                val json = JSONObject(raw)
                ElevenLabsStatus(
                    configured = json.optBoolean("configured", false),
                    liveAgentConfigured = json.optBoolean("liveAgentConfigured", false)
                )
            }
        }.getOrDefault(ElevenLabsStatus())
        cachedStatus = status
        cachedStatusAtMs = now
        status
    }

    @SuppressLint("MissingPermission")
    fun startLiveSession(
        scope: CoroutineScope,
        languagePreference: String,
        voiceGender: VoiceGender,
        systemPrompt: String,
        onError: (String) -> Unit
    ) {
        userStopped = false
        cleanupLiveTransportOnly()
        stopTtsPlayback()

        val base = getProxyBaseUrl()
        if (base.isEmpty()) {
            onError("ElevenLabs server URL is not configured yet. Using default live voice.")
            return
        }

        _isConnecting.value = true
        scope.launch {
            val signedUrlRes = withContext(Dispatchers.IO) { fetchSignedUrl(base) }
            if (userStopped) {
                _isConnecting.value = false
                return@launch
            }
            signedUrlRes.onFailure { err ->
                _isConnecting.value = false
                onError(err.message ?: "Could not connect to ElevenLabs Live Voice.")
            }.onSuccess { signedUrl ->
                openConversationalWebSocket(
                    scope = scope,
                    signedUrl = signedUrl,
                    languageCode = toElevenLabsLanguageCode(languagePreference),
                    voiceGender = voiceGender,
                    systemPrompt = systemPrompt,
                    onError = onError
                )
            }
        }
    }

    private fun fetchSignedUrl(baseUrl: String): Result<String> {
        return runCatching {
            val emptyBody = "{}".toRequestBody(JSON_MEDIA_TYPE)
            val req = Request.Builder()
                .url("$baseUrl/api/elevenlabs/signed-url")
                .post(emptyBody)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val serverMsg = runCatching { JSONObject(raw).optString("message") }.getOrDefault("")
                    throw IllegalStateException(
                        serverMsg.ifBlank { "ElevenLabs live session unavailable (${resp.code})." }
                    )
                }
                val signedUrl = JSONObject(raw).optString("signedUrl", "").trim()
                if (!signedUrl.startsWith("wss://api.elevenlabs.io/")) {
                    throw IllegalStateException("Server returned an invalid ElevenLabs WebSocket URL.")
                }
                signedUrl
            }
        }
    }

    private fun openConversationalWebSocket(
        scope: CoroutineScope,
        signedUrl: String,
        languageCode: String,
        voiceGender: VoiceGender,
        systemPrompt: String,
        onError: (String) -> Unit
    ) {
        if (!initAudioOutput(16000)) {
            _isConnecting.value = false
            onError("Audio output could not initialize for ElevenLabs Live Voice.")
            return
        }

        val request = Request.Builder().url(signedUrl).build()
        webSocket = wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val initPayload = JSONObject().apply {
                    put("type", "conversation_initiation_client_data")
                    put(
                        "conversation_config_override",
                        JSONObject().put(
                            "agent",
                            JSONObject().apply {
                                put("language", languageCode)
                                if (systemPrompt.isNotBlank()) {
                                    put("prompt", JSONObject().put("prompt", systemPrompt.take(4000)))
                                }
                            }
                        )
                    )
                    put(
                        "dynamic_variables",
                        JSONObject().apply {
                            put("user_name", "Boss")
                            put("preferred_language", languageCode)
                            put("voice_gender", voiceGender.key)
                        }
                    )
                }
                ws.send(initPayload.toString())
                _isConnecting.value = false
                _isConnected.value = true
                _liveUserText.value = ""
                _liveAiText.value = ""
                startMicCapture(scope, ws, onError)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                runCatching {
                    val obj = JSONObject(text)
                    when (obj.optString("type")) {
                        "conversation_initiation_metadata" -> {
                            val meta = obj.optJSONObject("conversation_initiation_metadata_event")
                            val format = meta?.optString("agent_output_audio_format", "pcm_16000").orEmpty()
                            val sampleRate = parsePcmSampleRate(format)
                            if (sampleRate != currentOutputSampleRate) {
                                initAudioOutput(sampleRate)
                            }
                        }

                        "ping" -> {
                            val eventId = obj.optJSONObject("ping_event")?.opt("event_id")
                            if (eventId != null) {
                                val pong = JSONObject()
                                    .put("type", "pong")
                                    .put("event_id", eventId)
                                ws.send(pong.toString())
                            }
                        }

                        "interruption" -> {
                            flushAudioOutput()
                            _aiSpeaking.value = false
                        }

                        "user_transcript" -> {
                            val t = obj.optJSONObject("user_transcription_event")
                                ?.optString("user_transcript")
                                .orEmpty()
                            if (t.isNotBlank()) _liveUserText.value = t
                        }

                        "agent_response" -> {
                            val t = obj.optJSONObject("agent_response_event")
                                ?.optString("agent_response")
                                .orEmpty()
                            if (t.isNotBlank()) _liveAiText.value = t
                        }

                        "audio" -> {
                            val b64 = obj.optJSONObject("audio_event")
                                ?.optString("audio_base_64")
                                .orEmpty()
                            if (b64.isNotBlank()) {
                                _aiSpeaking.value = true
                                val pcm = Base64.decode(b64, Base64.DEFAULT)
                                synchronized(audioLock) {
                                    runCatching {
                                        if (audioTrack?.playState == AudioTrack.PLAYSTATE_PLAYING) {
                                            audioTrack?.write(pcm, 0, pcm.size)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                _isConnecting.value = false
                _isConnected.value = false
                _aiSpeaking.value = false
                if (userStopped) return
                val msg = when (response?.code) {
                    401, 403 -> "ElevenLabs Live Voice authentication failed. Check your API key."
                    429 -> "ElevenLabs Live Voice rate limit reached. Please retry shortly."
                    else -> sanitize(t.message ?: "ElevenLabs Live Voice connection failed.")
                }
                onError(msg)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                _isConnecting.value = false
                _isConnected.value = false
                _aiSpeaking.value = false
                if (!userStopped && code != 1000) {
                    onError("ElevenLabs Live Voice closed: ${sanitize(reason.ifBlank { "code $code" })}")
                }
            }
        })
    }

    fun sendUserMessage(text: String) {
        val ws = webSocket ?: return
        if (!_isConnected.value || text.isBlank()) return
        val payload = JSONObject()
            .put("type", "user_message")
            .put("text", text.trim())
        runCatching { ws.send(payload.toString()) }
    }

    /**
     * Synthesizes crisp 44.1 kHz studio speech directly via ElevenLabs API using the user's
     * Keystore-encrypted API key (works 100% standalone after APK install!).
     */
    private fun synthesizeDirectBytes(
        apiKey: String,
        text: String,
        voiceGender: VoiceGender,
        langCode: String
    ): ByteArray? {
        val cleaned = sanitizeForSpeech(text).take(4000)
        if (cleaned.isEmpty()) return null
        val voiceId = if (voiceGender == VoiceGender.MALE) DEFAULT_MALE_VOICE_ID else DEFAULT_FEMALE_VOICE_ID

        fun callModel(modelId: String): ByteArray? {
            val payload = JSONObject().apply {
                put("text", cleaned)
                put("model_id", modelId)
                put(
                    "voice_settings",
                    JSONObject().apply {
                        put("stability", 0.45)
                        put("similarity_boost", 0.80)
                        put("style", 0.22)
                        put("use_speaker_boost", true)
                    }
                )
                if (modelId == "eleven_flash_v2_5") {
                    put("language_code", langCode)
                }
            }
            val req = Request.Builder()
                .url("$ELEVENLABS_API_BASE/text-to-speech/$voiceId/stream?output_format=mp3_44100_128")
                .header("xi-api-key", apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "audio/mpeg")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            return httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes()
                if (bytes != null && bytes.isNotEmpty()) bytes else null
            }
        }

        return runCatching {
            if (langCode == "hi" || langCode == "ur") {
                callModel("eleven_multilingual_v2") ?: callModel("eleven_flash_v2_5")
            } else {
                callModel("eleven_flash_v2_5") ?: callModel("eleven_multilingual_v2")
            }
        }.getOrNull()
    }

    /**
     * Streams natural, loud, studio-quality ElevenLabs speech (Hindi, Urdu, English) for replies
     * generated by Gemini AI. Uses the saved Android Keystore ElevenLabs API key directly first
     * (standalone APK support!), then optional HTTPS proxy fallback.
     * Converts Roman Hinglish to Devanagari phonetics strictly for audio so accent is pure native Hindi.
     */
    suspend fun speakViaElevenLabs(
        text: String,
        voiceGender: VoiceGender,
        languagePreference: String,
        onFinished: () -> Unit = {}
    ): Boolean {
        val cleanedRaw = sanitizeForSpeech(text)
        if (cleanedRaw.isEmpty()) return false
        val langCode = toElevenLabsLanguageCode(languagePreference, cleanedRaw)
        val cleaned = if (langCode == "hi") {
            HinglishSpeechConverter.toDevanagariForSpeech(cleanedRaw)
        } else {
            cleanedRaw
        }

        val directKey = vault.getElevenLabsApiKey()
        val audioBytes: ByteArray? = if (directKey.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                synthesizeDirectBytes(directKey, cleaned, voiceGender, langCode)
            }
        } else {
            val base = getProxyBaseUrl()
            if (base.isEmpty()) return false
            val status = checkStatus()
            if (!status.configured) return false
            withContext(Dispatchers.IO) {
                runCatching {
                    val payload = JSONObject()
                        .put("text", cleaned.take(4000))
                        .put("gender", voiceGender.key)
                        .put("language", langCode)
                    val req = Request.Builder()
                        .url("$base/api/elevenlabs/tts")
                        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val bytes = resp.body?.bytes()
                        if (bytes != null && bytes.isNotEmpty()) bytes else null
                    }
                }.getOrNull()
            }
        }

        if (audioBytes == null || audioBytes.isEmpty()) return false

        val tempFile = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "elevenlabs_tts")
                if (!dir.exists()) dir.mkdirs()
                File(dir, "el_${System.currentTimeMillis()}.mp3").also { it.writeBytes(audioBytes) }
            }.getOrNull()
        } ?: return false

        return withContext(Dispatchers.Main) {
            stopTtsPlayback()
            requestSpeechFocus()
            runCatching {
                activeTempAudioFile = tempFile
                val player = MediaPlayer().apply {
                    // USAGE_MEDIA + CONTENT_TYPE_MUSIC gives bright, loud, full-range loudspeaker sound
                    setAudioAttributes(mediaMusicAttrs)
                    setVolume(1.0f, 1.0f)
                    setDataSource(tempFile.absolutePath)
                    setOnCompletionListener {
                        _aiSpeaking.value = false
                        stopTtsPlayback()
                        abandonSpeechFocus()
                        onFinished()
                    }
                    setOnErrorListener { _, _, _ ->
                        _aiSpeaking.value = false
                        stopTtsPlayback()
                        abandonSpeechFocus()
                        onFinished()
                        true
                    }
                    prepare()
                    start()
                }
                mediaPlayer = player
                _aiSpeaking.value = true
                true
            }.getOrElse {
                runCatching { tempFile.delete() }
                activeTempAudioFile = null
                _aiSpeaking.value = false
                abandonSpeechFocus()
                false
            }
        }
    }

    private fun sanitizeForSpeech(raw: String): String {
        return raw
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("`[^`]+`"), " ")
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .replace(Regex("https?://\\S+"), " ")
            .replace(
                Regex("(\\uD83C[\\uDC00-\\uDFFF]|\\uD83D[\\uDC00-\\uDFFF]|\\uD83E[\\uDC00-\\uDFFF]|[\\u2600-\\u27BF\\uFE00-\\uFE0F\\u200D\\u20E3])"),
                " "
            )
            .replace(Regex("[*_~#>|{}\\[\\]\\\\^]"), " ")
            .replace(Regex("^\\s*[-•+]\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun parsePcmSampleRate(format: String): Int {
        return when {
            format.contains("44100") -> 44100
            format.contains("24000") -> 24000
            format.contains("22050") -> 22050
            format.contains("8000") -> 8000
            else -> 16000
        }
    }

    private fun initAudioOutput(sampleRate: Int): Boolean {
        ensureLoudspeakerMode()
        return runCatching {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return false
            val track = AudioTrack.Builder()
                .setAudioAttributes(mediaMusicAttrs)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                return false
            }
            runCatching { track.setVolume(AudioTrack.getMaxVolume()) }
            synchronized(audioLock) {
                runCatching { audioTrack?.stop(); audioTrack?.release() }
                audioTrack = track
                currentOutputSampleRate = sampleRate
                audioTrack?.play()
            }
            true
        }.getOrDefault(false)
    }

    private fun flushAudioOutput() {
        synchronized(audioLock) {
            runCatching {
                audioTrack?.pause()
                audioTrack?.flush()
                audioTrack?.play()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicCapture(scope: CoroutineScope, ws: WebSocket, onError: (String) -> Unit) {
        val minBuf = AudioRecord.getMinBufferSize(
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            onError("Microphone buffer error on this device.")
            return
        }
        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrNull()

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder?.release() }
            onError("Microphone permission missing or mic is busy. Grant Microphone access in App Settings.")
            stopSession()
            return
        }

        audioRecord = recorder
        val started = runCatching { audioRecord?.startRecording() }.isSuccess
        if (!started) {
            onError("Could not start microphone recording for ElevenLabs Live Voice.")
            stopSession()
            return
        }

        recordJob = scope.launch(Dispatchers.IO) {
            val buf = ByteArray(2048)
            while (isActive && _isConnected.value) {
                val read = runCatching { audioRecord?.read(buf, 0, buf.size) ?: -1 }.getOrDefault(-1)
                if (read > 0) {
                    val b64 = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP)
                    val payload = JSONObject().put("user_audio_chunk", b64)
                    if (!ws.send(payload.toString())) break
                }
            }
        }
    }

    fun toElevenLabsLanguageCode(languagePreference: String, sampleText: String = ""): String {
        if (sampleText.isNotBlank()) {
            val detected = com.junaid.ai.ai.LanguageResolver.detectScriptOrLexical(sampleText)
            if (detected != null) {
                return when (detected) {
                    com.junaid.ai.ai.LanguageResolver.TargetLanguage.HINDI,
                    com.junaid.ai.ai.LanguageResolver.TargetLanguage.HINGLISH -> "hi"
                    com.junaid.ai.ai.LanguageResolver.TargetLanguage.URDU -> "ur"
                    else -> "en"
                }
            }
        }
        return when (languagePreference.trim().lowercase()) {
            "hindi", "hinglish", "hi" -> "hi"
            "urdu", "ur" -> "ur"
            else -> "en"
        }
    }

    fun stopTtsPlayback() {
        mainHandler.post {
            runCatching {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            }
            mediaPlayer = null
            runCatching { activeTempAudioFile?.delete() }
            activeTempAudioFile = null
            if (!_isConnected.value) {
                _aiSpeaking.value = false
                abandonSpeechFocus()
            }
        }
    }

    private fun cleanupLiveTransportOnly() {
        recordJob?.cancel()
        recordJob = null
        runCatching { audioRecord?.stop(); audioRecord?.release() }
        audioRecord = null
        synchronized(audioLock) {
            runCatching { audioTrack?.stop(); audioTrack?.release() }
            audioTrack = null
        }
        runCatching { webSocket?.close(1000, "Session ended") }
        webSocket = null
        _isConnected.value = false
        _aiSpeaking.value = false
    }

    fun stopSession() {
        userStopped = true
        _isConnecting.value = false
        cleanupLiveTransportOnly()
        stopTtsPlayback()
        abandonSpeechFocus()
    }

    private fun sanitize(msg: String): String {
        return msg
            .replace(Regex("sk_[A-Za-z0-9_-]{10,}"), "[REDACTED]")
            .replace(Regex("conversation_signature=[^&\\s]+"), "conversation_signature=[REDACTED]")
    }

    companion object {
        private const val ELEVENLABS_API_BASE = "https://api.elevenlabs.io/v1"
        private const val DEFAULT_FEMALE_VOICE_ID = "EXAVITQu4vr4xnSDxMaL" // Sarah (clear multilingual female)
        private const val DEFAULT_MALE_VOICE_ID = "JBFqnCBsd6RMkjVDRZzb" // George (clear multilingual male)
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
