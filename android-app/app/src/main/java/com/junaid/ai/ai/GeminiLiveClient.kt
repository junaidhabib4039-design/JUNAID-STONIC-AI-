package com.junaid.ai.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import com.junaid.ai.security.SecureVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Real-Time Bidirectional Voice-to-Voice Client (My Voice <-> AI Voice).
 * - Reports connecting state separately and only marks connected after setupComplete.
 * - Never leaks API keys in error messages.
 * - Gives clear permission/network/auth/model errors and falls back across live models.
 */
class GeminiLiveClient(
    private val vault: SecureVault,
    private val context: Context? = null
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val audioLock = Any()
    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var recordJob: Job? = null
    private var liveModelIndex = 0
    private var setupComplete = false
    private var userStopped = false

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

    @SuppressLint("MissingPermission")
    fun startSession(
        scope: CoroutineScope,
        systemInstruction: String,
        voiceName: String = "Kore",
        onError: (String) -> Unit
    ) {
        liveModelIndex = 0
        userStopped = false
        connectWithFallback(scope, systemInstruction, voiceName, onError)
    }

    @SuppressLint("MissingPermission")
    private fun connectWithFallback(
        scope: CoroutineScope,
        systemInstruction: String,
        voiceName: String,
        onError: (String) -> Unit
    ) {
        cleanupTransportOnly()
        val apiKey = vault.getGeminiApiKey()
        if (apiKey.isEmpty()) {
            _isConnecting.value = false
            onError("No Google Gemini API key saved. Open AI Settings, paste your key, and tap Save API Key.")
            return
        }

        val liveModel = LIVE_MODELS.getOrElse(liveModelIndex) { LIVE_MODELS.first() }
        val wsUrl =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"

        setupComplete = false
        _isConnecting.value = true
        val outputReady = initAudioOutput()
        if (!outputReady) {
            _isConnecting.value = false
            onError("Audio output could not initialize on this device. Try Turn-Based Speech Loop.")
            return
        }

        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val setup = JSONObject().apply {
                    put(
                        "setup",
                        JSONObject().apply {
                            put("model", "models/$liveModel")
                            put(
                                "generationConfig",
                                JSONObject().apply {
                                    put("responseModalities", JSONArray().put("AUDIO"))
                                    put(
                                        "speechConfig",
                                        JSONObject().put(
                                            "voiceConfig",
                                            JSONObject().put(
                                                "prebuiltVoiceConfig",
                                                JSONObject().put("voiceName", voiceName)
                                            )
                                        )
                                    )
                                }
                            )
                            put(
                                "systemInstruction",
                                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                            )
                            put("inputAudioTranscription", JSONObject())
                            put("outputAudioTranscription", JSONObject())
                        }
                    )
                }
                if (!ws.send(setup.toString())) {
                    _isConnecting.value = false
                    onError("Could not send Live Voice setup message. Check your connection.")
                }
            }

            override fun onMessage(ws: WebSocket, text: String) {
                runCatching {
                    val obj = JSONObject(text)
                    if (obj.has("setupComplete")) {
                        setupComplete = true
                        _isConnecting.value = false
                        _isConnected.value = true
                        _liveUserText.value = ""
                        _liveAiText.value = ""
                        startMicCapture(scope, ws, onError)
                        return@runCatching
                    }
                    obj.optJSONObject("error")?.let { err ->
                        val msg = sanitize(err.optString("message", "Live voice model error"), apiKey)
                        _isConnecting.value = false
                        _isConnected.value = false
                        onError("Live Voice error: $msg")
                        return@runCatching
                    }
                    val sc = obj.optJSONObject("serverContent") ?: return@runCatching
                    if (sc.optBoolean("interrupted", false)) {
                        synchronized(audioLock) {
                            runCatching {
                                audioTrack?.pause()
                                audioTrack?.flush()
                                audioTrack?.play()
                            }
                        }
                        _aiSpeaking.value = false
                    }
                    sc.optJSONObject("inputTranscription")?.optString("text")?.let { t ->
                        if (t.isNotBlank()) _liveUserText.value = (_liveUserText.value + " " + t).trim()
                    }
                    sc.optJSONObject("outputTranscription")?.optString("text")?.let { t ->
                        if (t.isNotBlank()) _liveAiText.value = _liveAiText.value + t
                    }
                    val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val dataB64 = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data")
                            if (!dataB64.isNullOrBlank()) {
                                _aiSpeaking.value = true
                                val pcm = Base64.decode(dataB64, Base64.DEFAULT)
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
                    if (sc.optBoolean("turnComplete", false)) {
                        _aiSpeaking.value = false
                    }
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                _isConnecting.value = false
                _isConnected.value = false
                _aiSpeaking.value = false
                if (userStopped) return
                val code = response?.code
                val msg = when (code) {
                    401, 403 -> "Live Voice authentication failed ($code). Check your Gemini API key in Settings."
                    404 -> "Live Voice model unavailable ($code). Use Turn-Based Speech Loop below."
                    429 -> "Live Voice quota/rate limit reached (429). Try Turn-Based Speech Loop or retry shortly."
                    else -> sanitize(
                        t.message ?: "Live Voice connection failed. Check internet or use Turn-Based Speech Loop.",
                        apiKey
                    )
                }
                onError(msg)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                val shouldRetryNextModel =
                    !userStopped && !setupComplete && code != 1000 && liveModelIndex + 1 < LIVE_MODELS.size
                _isConnecting.value = false
                _isConnected.value = false
                _aiSpeaking.value = false
                if (shouldRetryNextModel) {
                    liveModelIndex += 1
                    connectWithFallback(scope, systemInstruction, voiceName, onError)
                } else if (!userStopped && code != 1000) {
                    val safeReason = sanitize(reason.ifBlank { "Model closed connection ($code)" }, apiKey)
                    onError("Live Voice closed: $safeReason — you can also use Turn-Based Speech Loop below.")
                }
            }
        })
    }

    private fun ensureLoudspeakerMode() {
        val ctx = context?.applicationContext ?: return
        runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (am.mode != AudioManager.MODE_NORMAL) {
                am.mode = AudioManager.MODE_NORMAL
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = true
            }
        }
    }

    private fun initAudioOutput(): Boolean {
        ensureLoudspeakerMode()
        return runCatching {
            val minBuf = AudioTrack.getMinBufferSize(
                24000,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return false
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        // USAGE_MEDIA + CONTENT_TYPE_MUSIC gives bright, full-range loudspeaker audio (no bunker/earpiece filter)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(24000)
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
                audioTrack = track
                audioTrack?.play()
            }
            true
        }.getOrDefault(false)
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
            onError("Could not start microphone recording. Check Microphone permission.")
            stopSession()
            return
        }
        recordJob = scope.launch(Dispatchers.IO) {
            val buf = ByteArray(2048)
            while (isActive && _isConnected.value) {
                val read = runCatching { audioRecord?.read(buf, 0, buf.size) ?: -1 }.getOrDefault(-1)
                if (read > 0) {
                    val b64 = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP)
                    val payload = JSONObject().put(
                        "realtimeInput",
                        JSONObject().put(
                            "audio",
                            JSONObject().put("mimeType", "audio/pcm;rate=16000").put("data", b64)
                        )
                    )
                    if (!ws.send(payload.toString())) break
                }
            }
        }
    }

    fun sendVideoFrame(base64Jpeg: String) {
        val ws = webSocket ?: return
        if (!_isConnected.value || base64Jpeg.isBlank()) return
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "video",
                JSONObject().put("mimeType", "image/jpeg").put("data", base64Jpeg)
            )
        )
        runCatching { ws.send(payload.toString()) }
    }

    fun sendTextPrompt(text: String) {
        val ws = webSocket ?: return
        if (!_isConnected.value || text.isBlank()) return
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put("text", text)
        )
        runCatching { ws.send(payload.toString()) }
    }

    private fun cleanupTransportOnly() {
        recordJob?.cancel()
        recordJob = null
        runCatching { audioRecord?.stop(); audioRecord?.release() }
        audioRecord = null
        synchronized(audioLock) {
            runCatching { audioTrack?.stop(); audioTrack?.release() }
            audioTrack = null
        }
        runCatching { webSocket?.close(1000, "Restarting session") }
        webSocket = null
        _isConnected.value = false
        _aiSpeaking.value = false
    }

    fun stopSession() {
        userStopped = true
        _isConnecting.value = false
        cleanupTransportOnly()
    }

    private fun sanitize(msg: String, apiKey: String): String {
        var safe = msg
        if (apiKey.isNotEmpty()) safe = safe.replace(apiKey, "[REDACTED]")
        return safe.replace(Regex("AIza[0-9A-Za-z_-]{10,}"), "[REDACTED]")
    }

    companion object {
        private val LIVE_MODELS = listOf(
            "gemini-4-live",
            "gemini-2.5-flash-native-audio-preview-12-2025"
        )
    }
}
