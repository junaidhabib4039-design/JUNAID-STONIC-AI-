package com.junaid.ai.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

enum class VoiceState {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING
}

enum class VoiceGender(val key: String, val label: String) {
    FEMALE("female", "Female"),
    MALE("male", "Male");

    companion object {
        fun fromKey(key: String?): VoiceGender {
            return if (key.equals("male", ignoreCase = true)) MALE else FEMALE
        }
    }
}

/**
 * Loud, Crystal-Clear Natural Voice Engine for JUNAID AI.
 * - Routes TTS strictly through the main loudspeaker (USAGE_MEDIA / STREAM_MUSIC) at full
 *   clarity volume with temporary AudioFocus so speech is never dim or routed to the earpiece.
 * - Smart script-aware language selection (Devanagari -> hi-IN, Urdu -> ur-PK, Roman/English -> en-IN)
 *   so Android TTS never garbles Roman Hinglish with a wrong phoneme engine.
 * - Safe, boundary-checked neural voice selection preferring installed offline high-quality voices.
 * - Strips emojis, markdown, URLs, and stray symbols so speech never sounds garbled.
 * - Executes all SpeechRecognizer operations safely on the Android main thread.
 */
class VoiceEngine(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var cachedVoices: List<Voice> = emptyList()
    private var lastAppliedLocaleTag: String = ""
    private var lastAppliedGender: VoiceGender? = null
    private var speechRate = 1.0f
    private var activeLocale: Locale = Locale("hi", "IN")
    private var selectedLangMode: String = "auto"
    private var voiceGender: VoiceGender = VoiceGender.FEMALE

    // CONTENT_TYPE_MUSIC + USAGE_MEDIA bypasses OEM muffled/narrowband "bunker" vocal filters on Oppo/Realme/Xiaomi/Vivo
    private val mediaSpeechAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val _state = MutableStateFlow(VoiceState.IDLE)
    val state: StateFlow<VoiceState> = _state

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript

    private val _rmsDb = MutableStateFlow(0f)
    val rmsDb: StateFlow<Float> = _rmsDb

    private val _voiceDescription = MutableStateFlow("Default device voice")
    val voiceDescription: StateFlow<String> = _voiceDescription

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                runCatching { tts?.setAudioAttributes(mediaSpeechAttrs) }
                cachedVoices = runCatching { tts?.voices?.toList().orEmpty() }.getOrDefault(emptyList())
                applyVoicePreferences(activeLocale, force = true)
            } else {
                ttsReady = false
                _voiceDescription.value = "Text-to-Speech unavailable on this device"
            }
        }
    }

    fun setLanguage(code: String) {
        selectedLangMode = code.trim().lowercase()
        activeLocale = when (selectedLangMode) {
            "hindi", "hinglish", "auto" -> Locale("hi", "IN")
            "urdu" -> Locale("ur", "PK")
            "arabic" -> Locale("ar", "SA")
            "english" -> Locale.US
            else -> Locale("hi", "IN")
        }
        if (ttsReady) {
            applyVoicePreferences(activeLocale, force = true)
        }
    }

    fun setSpeed(rate: Float) {
        speechRate = rate.coerceIn(0.7f, 1.4f)
        if (ttsReady) {
            runCatching { tts?.setSpeechRate(speechRate) }
        }
    }

    fun setVoiceGender(gender: VoiceGender) {
        if (voiceGender == gender && lastAppliedGender == gender) return
        voiceGender = gender
        if (ttsReady) {
            applyVoicePreferences(activeLocale, force = true)
        }
    }

    fun getVoiceGender(): VoiceGender = voiceGender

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
                    .setAudioAttributes(mediaSpeechAttrs)
                    .setAcceptsDelayedFocusGain(false)
                    .build()
            }
            audioFocusRequest?.let { audioManager.requestAudioFocus(it) }
        }
    }

    private fun abandonSpeechFocus() {
        runCatching {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        }
    }

    private fun applyVoicePreferences(locale: Locale, force: Boolean = false) {
        val engine = tts ?: return
        val tag = locale.toLanguageTag()
        if (!force && tag == lastAppliedLocaleTag && voiceGender == lastAppliedGender) {
            return
        }
        runCatching {
            engine.setAudioAttributes(mediaSpeechAttrs)
            val langResult = engine.setLanguage(locale)
            val effectiveLocale = when {
                langResult == TextToSpeech.LANG_MISSING_DATA ||
                    langResult == TextToSpeech.LANG_NOT_SUPPORTED -> {
                    // NEVER drop Urdu/Hindi/Hinglish straight to an English accent voice!
                    val fallbacks = when (locale.language.lowercase()) {
                        "ur" -> listOf(Locale("hi", "IN"), Locale("ur", "IN"), Locale("en", "IN"), Locale.US)
                        "hi" -> listOf(Locale("hi", "IN"), Locale("hi"), Locale("en", "IN"), Locale.US)
                        "ar" -> listOf(Locale("ar"), Locale("ur", "PK"), Locale("hi", "IN"), Locale.US)
                        else -> listOf(Locale("en", "IN"), Locale.US)
                    }
                    var chosen: Locale = locale
                    for (fb in fallbacks) {
                        val res = engine.setLanguage(fb)
                        if (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED) {
                            chosen = fb
                            break
                        }
                    }
                    chosen
                }
                else -> locale
            }
            engine.setSpeechRate(speechRate)

            if (cachedVoices.isEmpty()) {
                cachedVoices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
            }
            // STRICTLY filter to the exact effective language so we never pick a foreign-accent voice
            val matchingLocaleVoices = cachedVoices.filter { v ->
                v.locale.language.equals(effectiveLocale.language, ignoreCase = true)
            }
            val countryPreferred = matchingLocaleVoices.filter { v ->
                v.locale.country.equals(effectiveLocale.country, ignoreCase = true)
            }.ifEmpty { matchingLocaleVoices }

            val picked = if (countryPreferred.isNotEmpty()) {
                pickVoiceForGender(countryPreferred, voiceGender)
            } else null

            if (picked != null) {
                engine.voice = picked
                // Pure 1.0f natural pitch eliminates hollow/deep "underground bunker" distortion
                engine.setPitch(1.0f)
                _voiceDescription.value = "${voiceGender.label} (${picked.locale.displayLanguage})"
            } else {
                engine.setPitch(if (voiceGender == VoiceGender.MALE) 0.98f else 1.03f)
                _voiceDescription.value = "${voiceGender.label} (${effectiveLocale.displayLanguage})"
            }
            lastAppliedLocaleTag = tag
            lastAppliedGender = voiceGender
        }
    }

    private fun pickVoiceForGender(voices: List<Voice>, gender: VoiceGender): Voice? {
        // Prefer locally installed high-quality voices so installed APK speaks fast & cleanly offline/online
        val sorted = voices.sortedWith(
            compareBy<Voice> { it.isNetworkConnectionRequired }
                .thenByDescending { it.quality }
        )

        val maleExactIds = setOf(
            "iom", "iol", "iob", "iod", "tpd", "hid", "hie", "hif", "hib", "urm", "ene", "end", "arn", "arm"
        )
        val femaleExactIds = setOf(
            "sfg", "sfb", "sfc", "tpf", "tpc", "hia", "hic", "hii", "urf", "ena", "enc", "cfn", "ard", "are"
        )

        val matched = sorted.firstOrNull { v ->
            val n = v.name.lowercase()
            val parts = n.split('-', '_', '#', '.').toSet()
            val feats = v.features.joinToString(" ").lowercase()
            val explicitFemale = parts.contains("female") || parts.contains("woman") ||
                feats.contains("female") || parts.any { it in femaleExactIds }
            val explicitMale = (parts.contains("male") || parts.contains("man") ||
                feats.contains("male") || parts.any { it in maleExactIds }) && !explicitFemale
            if (gender == VoiceGender.MALE) explicitMale else explicitFemale
        }
        return matched ?: sorted.firstOrNull()
    }

    fun startListening(
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        mainHandler.post {
            interruptSpeakingInternal()
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _state.value = VoiceState.IDLE
                onError("Speech recognition service is unavailable on this device. Install or enable Google Speech Services.")
                return@post
            }

            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null

            runCatching {
                val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _state.value = VoiceState.LISTENING
                        _partialTranscript.value = ""
                    }

                    override fun onBeginningOfSpeech() {}

                    override fun onRmsChanged(rmsdB: Float) {
                        _rmsDb.value = rmsdB.coerceIn(0f, 12f) / 12f
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        _state.value = VoiceState.PROCESSING
                    }

                    override fun onError(error: Int) {
                        _rmsDb.value = 0f
                        _state.value = VoiceState.IDLE
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error. Close other apps using the mic and retry."
                            SpeechRecognizer.ERROR_CLIENT -> "Speech recognizer was interrupted. Tap Speak to try again."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required. Enable it in Android App Settings."
                            SpeechRecognizer.ERROR_NETWORK -> "Network connection required for speech recognition."
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech network request timed out. Check your internet."
                            SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that clearly. Please speak again."
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Wait a second and tap Speak again."
                            SpeechRecognizer.ERROR_SERVER -> "Speech recognition server error. Try again shortly."
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard. Tap Speak and try again."
                            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "Too many speech requests. Wait a moment and retry."
                            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "Selected speech language isn't supported on this device. Switch to Auto or English."
                            else -> "Speech recognition error ($error)."
                        }
                        onError(msg)
                    }

                    override fun onResults(results: Bundle?) {
                        _rmsDb.value = 0f
                        val text = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        _partialTranscript.value = text
                        if (text.isNotBlank()) {
                            _state.value = VoiceState.PROCESSING
                            onFinalResult(text)
                        } else {
                            _state.value = VoiceState.IDLE
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        if (partial.isNotBlank()) _partialTranscript.value = partial
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val recognitionLocale = when (selectedLangMode) {
                    "hindi", "hinglish" -> "hi-IN"
                    "urdu" -> "ur-PK"
                    "arabic" -> "ar-SA"
                    "english" -> "en-US"
                    // Auto uses hi-IN so Hindi/Hinglish speech is captured natively in pure Hindi phonology
                    else -> "hi-IN"
                }

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, recognitionLocale)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, recognitionLocale)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
                }
                speechRecognizer = recognizer
                _state.value = VoiceState.LISTENING
                recognizer.startListening(intent)
            }.onFailure { err ->
                _state.value = VoiceState.IDLE
                onError("Could not start microphone listening: ${err.message ?: "Speech error"}")
            }
        }
    }

    fun speak(text: String, onFinished: () -> Unit = {}) {
        mainHandler.post {
            if (!ttsReady || text.isBlank()) {
                _state.value = VoiceState.IDLE
                onFinished()
                return@post
            }
            val clean = sanitizeForSpeech(text)
            if (clean.isEmpty()) {
                _state.value = VoiceState.IDLE
                onFinished()
                return@post
            }

            // PURE NATIVE ACCENT ROUTING:
            // - Hindi / Hinglish -> ALWAYS native hi-IN voice (Roman Hinglish converted to Devanagari for TTS ONLY!)
            // - Urdu -> ALWAYS native ur-PK voice (falls back to hi-IN, NEVER English!)
            // - English -> en-US voice
            val hasDevanagari = Regex("[\\u0900-\\u097F]").containsMatchIn(clean)
            val hasArabic = Regex("[\\u0600-\\u06FF]").containsMatchIn(clean)
            val detected = com.junaid.ai.ai.LanguageResolver.detectScriptOrLexical(clean)
            val isHinglishReply = !hasDevanagari && !hasArabic && (
                detected == com.junaid.ai.ai.LanguageResolver.TargetLanguage.HINGLISH ||
                    selectedLangMode == "hinglish" ||
                    selectedLangMode == "hindi"
                )
            val targetLocale = when {
                hasDevanagari || isHinglishReply -> Locale("hi", "IN")
                hasArabic || selectedLangMode == "urdu" -> Locale("ur", "PK")
                detected == com.junaid.ai.ai.LanguageResolver.TargetLanguage.ENGLISH -> Locale.US
                selectedLangMode == "arabic" -> Locale("ar", "SA")
                selectedLangMode == "english" -> Locale.US
                else -> Locale("hi", "IN")
            }
            // Convert Roman Hinglish to Devanagari ONLY for audio synthesis so hi-IN speaks pure native Hindi!
            val spokenText = if (isHinglishReply && targetLocale.language.equals("hi", ignoreCase = true)) {
                HinglishSpeechConverter.toDevanagariForSpeech(clean)
            } else {
                clean
            }
            applyVoicePreferences(targetLocale)
            requestSpeechFocus()

            // Split cleanly at sentence boundaries below OEM TTS limit
            val engineLimit = runCatching { TextToSpeech.getMaxSpeechInputLength() - 150 }
                .getOrDefault(800)
                .coerceIn(400, 800)
            val chunks = mutableListOf<String>()
            var remaining = spokenText
            while (remaining.length > engineLimit) {
                val slice = remaining.substring(0, engineLimit)
                val breakAt = listOf(
                    slice.lastIndexOf(". "),
                    slice.lastIndexOf("। "),
                    slice.lastIndexOf("۔ "),
                    slice.lastIndexOf("? "),
                    slice.lastIndexOf("! "),
                    slice.lastIndexOf(", "),
                    slice.lastIndexOf(' ')
                ).maxOrNull() ?: -1
                val cut = if (breakAt > 150) breakAt + 1 else engineLimit
                val part = remaining.substring(0, cut).trim()
                if (part.isNotEmpty() && Regex("[\\p{L}\\p{N}]").containsMatchIn(part)) {
                    chunks.add(part)
                }
                remaining = remaining.substring(cut).trim()
            }
            if (remaining.isNotEmpty() && Regex("[\\p{L}\\p{N}]").containsMatchIn(remaining)) {
                chunks.add(remaining)
            }
            if (chunks.isEmpty()) {
                abandonSpeechFocus()
                _state.value = VoiceState.IDLE
                onFinished()
                return@post
            }

            val baseId = "junaid_${System.nanoTime()}"
            var remainingCount = chunks.size
            var finishedFired = false
            val completeOnce = {
                if (!finishedFired) {
                    finishedFired = true
                    mainHandler.post {
                        abandonSpeechFocus()
                        _state.value = VoiceState.IDLE
                        onFinished()
                    }
                }
            }

            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    if (id?.startsWith(baseId) == true) {
                        mainHandler.post { _state.value = VoiceState.SPEAKING }
                    }
                }

                override fun onDone(id: String?) {
                    if (id?.startsWith(baseId) == true) {
                        remainingCount -= 1
                        if (remainingCount <= 0) completeOnce()
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id?.startsWith(baseId) == true) {
                        remainingCount -= 1
                        if (remainingCount <= 0) completeOnce()
                    }
                }

                override fun onError(id: String?, errorCode: Int) {
                    if (id?.startsWith(baseId) == true) {
                        remainingCount -= 1
                        if (remainingCount <= 0) completeOnce()
                    }
                }
            })

            val speechParams = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            }

            _state.value = VoiceState.SPEAKING
            chunks.forEachIndexed { idx, chunk ->
                val queueMode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                if (idx > 0) {
                    runCatching { tts?.playSilentUtterance(140L, TextToSpeech.QUEUE_ADD, "pause_${baseId}_$idx") }
                }
                tts?.speak(chunk, queueMode, speechParams, "${baseId}_$idx")
            }
        }
    }

    private fun sanitizeForSpeech(raw: String): String {
        return raw
            // Remove code blocks and inline code
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("`[^`]+`"), " ")
            // Convert markdown links [label](url) to just label
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            // Remove raw URLs
            .replace(Regex("https?://\\S+"), " ")
            // Remove emojis, pictographs, dingbats, variation selectors & ZWJ so TTS never reads emoji names
            .replace(
                Regex("(\\uD83C[\\uDC00-\\uDFFF]|\\uD83D[\\uDC00-\\uDFFF]|\\uD83E[\\uDC00-\\uDFFF]|[\\u2600-\\u27BF\\uFE00-\\uFE0F\\u200D\\u20E3])"),
                " "
            )
            // Remove markdown/symbol clutter
            .replace(Regex("[*_~#>|{}\\[\\]\\\\^]"), " ")
            .replace(Regex("^\\s*[-•+]\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("\\n{2,}"), ". ")
            .replace(Regex("\\n"), ", ")
            .replace(Regex("[.]{2,}"), ".")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun interruptSpeakingInternal() {
        runCatching { tts?.stop() }
        abandonSpeechFocus()
        if (_state.value == VoiceState.SPEAKING) {
            _state.value = VoiceState.IDLE
        }
    }

    fun interruptSpeaking() {
        mainHandler.post { interruptSpeakingInternal() }
    }

    fun stopListeningOnly() {
        mainHandler.post {
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            }
            speechRecognizer = null
            _rmsDb.value = 0f
            if (_state.value == VoiceState.LISTENING || _state.value == VoiceState.PROCESSING) {
                _state.value = VoiceState.IDLE
            }
        }
    }

    fun stopAll() {
        mainHandler.post {
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            }
            speechRecognizer = null
            runCatching { tts?.stop() }
            abandonSpeechFocus()
            _rmsDb.value = 0f
            _state.value = VoiceState.IDLE
        }
    }

    fun release() {
        mainHandler.post {
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            }
            speechRecognizer = null
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
            abandonSpeechFocus()
            _rmsDb.value = 0f
            _state.value = VoiceState.IDLE
            mainHandler.removeCallbacksAndMessages(null)
        }
    }
}
