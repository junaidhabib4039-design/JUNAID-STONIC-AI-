package com.junaid.ai.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.junaid.ai.JunaidApplication
import com.junaid.ai.MainActivity
import com.junaid.ai.ai.GeminiClient
import com.junaid.ai.ai.GeminiStreamEvent
import com.junaid.ai.data.local.ChatMessageEntity
import com.junaid.ai.data.local.JunaidDatabase
import com.junaid.ai.data.repository.MemoryAndLearningRepository
import com.junaid.ai.security.SecureVault
import com.junaid.ai.voice.ElevenLabsLiveClient
import com.junaid.ai.voice.VoiceEngine
import com.junaid.ai.voice.VoiceGender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Real Background Voice Assistant Foreground Service.
 * - Keeps a persistent, silent microphone notification visible in the top status bar.
 * - Actually listens to the user's voice in the background (even when the app is minimized or screen is off),
 *   sends the spoken question to Gemini AI, saves the turn in Room chat history, and speaks the reply
 *   back loudly and clearly through the main loudspeaker (ElevenLabs when configured, else crisp Android TTS).
 * - Includes live Pause/Resume and Stop controls right inside the notification shade.
 */
class JunaidVoiceService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var vault: SecureVault
    private lateinit var db: JunaidDatabase
    private lateinit var memoryRepo: MemoryAndLearningRepository
    private lateinit var gemini: GeminiClient
    private lateinit var voiceEngine: VoiceEngine
    private lateinit var elevenLabsClient: ElevenLabsLiveClient
    private lateinit var appControl: com.junaid.ai.automation.AppControlManager
    private lateinit var deviceActions: com.junaid.ai.integrations.DeviceActionsManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeReplyJob: Job? = null
    private var loopActive = false
    private var paused = false
    private var currentStatusText = "Starting background mic..."

    private val restartRunnable = Runnable {
        if (loopActive && !paused) {
            beginListeningCycle()
        }
    }

    override fun onCreate() {
        super.onCreate()
        vault = SecureVault.getInstance(applicationContext)
        db = JunaidDatabase.getInstance(applicationContext)
        memoryRepo = MemoryAndLearningRepository(db)
        gemini = GeminiClient(vault)
        voiceEngine = VoiceEngine(applicationContext)
        elevenLabsClient = ElevenLabsLiveClient(applicationContext, vault)
        appControl = com.junaid.ai.automation.AppControlManager(applicationContext)
        deviceActions = com.junaid.ai.integrations.DeviceActionsManager(applicationContext)
        voiceEngine.setVoiceGender(VoiceGender.fromKey(vault.getVoiceGender()))
        voiceEngine.setSpeed(vault.getVoiceSpeed())
        acquireWakeLock()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServiceCleanly()
                return START_NOT_STICKY
            }
            ACTION_MIC_OFF -> {
                setMicActiveInternal(false)
                return START_STICKY
            }
            ACTION_MIC_ON -> {
                setMicActiveInternal(true)
                return START_STICKY
            }
            ACTION_TOGGLE_MIC, ACTION_TOGGLE_PAUSE -> {
                setMicActiveInternal(paused)
                return START_STICKY
            }
        }

        val hasMicPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPerm) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        val notification = buildNotification("Listening in background...")
        val startedFg = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.isSuccess

        if (!startedFg) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        _isServiceRunning.value = true
        _isPaused.value = false
        _isMicEnabled.value = true
        paused = false

        if (!loopActive) {
            loopActive = true
            serviceScope.launch {
                val savedLang = runCatching {
                    db.preferenceDao().getAllOnce()
                        .firstOrNull { it.key == "preferred_language" }?.value
                }.getOrNull()
                val effectiveLang = savedLang?.ifBlank { "Auto" } ?: "Auto"
                voiceEngine.setLanguage(effectiveLang)
                voiceEngine.setVoiceGender(VoiceGender.fromKey(vault.getVoiceGender()))
                voiceEngine.setSpeed(vault.getVoiceSpeed())
                scheduleListenRestart(450L)
            }
        } else {
            acquireWakeLock()
            updateNotification("Mic ON — listening in background...")
            scheduleListenRestart(350L)
        }
        return START_STICKY
    }

    private fun setMicActiveInternal(enable: Boolean) {
        paused = !enable
        _isPaused.value = paused
        _isMicEnabled.value = enable
        if (!enable) {
            // HARD-STOP the hardware mic immediately so Android truly stops listening!
            mainHandler.removeCallbacks(restartRunnable)
            activeReplyJob?.cancel()
            voiceEngine.stopAll()
            elevenLabsClient.stopTtsPlayback()
            releaseWakeLock()
            updateNotification("Mic OFF — tap Mic ON to listen")
        } else {
            val hasMicPerm = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMicPerm) {
                paused = true
                _isPaused.value = true
                _isMicEnabled.value = false
                updateNotification("Microphone permission required")
                return
            }
            loopActive = true
            acquireWakeLock()
            updateNotification("Mic ON — listening in background...")
            scheduleListenRestart(300L)
        }
    }

    private fun beginListeningCycle() {
        if (!loopActive || paused) return
        val hasMicPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPerm) {
            updateNotification("Microphone permission needed")
            stopServiceCleanly()
            return
        }

        updateNotification("Mic active — listening in background...")
        voiceEngine.setVoiceGender(VoiceGender.fromKey(vault.getVoiceGender()))
        voiceEngine.setSpeed(vault.getVoiceSpeed())

        voiceEngine.startListening(
            onFinalResult = { spokenText ->
                if (!loopActive || paused) return@startListening
                handleSpokenTurn(spokenText)
            },
            onError = { errMsg ->
                if (!loopActive || paused) return@startListening
                val lower = errMsg.lowercase()
                when {
                    lower.contains("permission") -> {
                        updateNotification("Microphone permission required")
                        stopServiceCleanly()
                    }
                    lower.contains("network") -> {
                        updateNotification("Waiting for internet — retrying...")
                        scheduleListenRestart(4000L)
                    }
                    lower.contains("busy") -> {
                        updateNotification("Mic busy — retrying...")
                        scheduleListenRestart(1800L)
                    }
                    else -> {
                        // Normal silence / no-match: smoothly resume background listening
                        updateNotification("Mic active — listening in background...")
                        scheduleListenRestart(800L)
                    }
                }
            }
        )
    }

    private fun handleSpokenTurn(userText: String) {
        val clean = userText.trim()
        if (clean.isEmpty()) {
            scheduleListenRestart(500L)
            return
        }

        activeReplyJob?.cancel()
        activeReplyJob = serviceScope.launch {
            updateNotification("Heard: \"${clean.take(40)}\" — thinking...")
            if (!vault.hasGeminiApiKey()) {
                val msg = "Boss, please save your Google Gemini API key in AI Settings first."
                updateNotification("API key needed in AI Settings")
                speakBackgroundReply(msg, "Auto") {
                    scheduleListenRestart(3500L)
                }
                return@launch
            }

            val savedLang = runCatching {
                db.preferenceDao().getAllOnce()
                    .firstOrNull { it.key == "preferred_language" }?.value
            }.getOrNull().orEmpty().ifBlank { "Auto" }

            val priorHistory = runCatching {
                db.chatDao().getRecent(14)
                    .reversed()
                    .filter { it.toolSummary != "error" && it.text.isNotBlank() }
                    .map { it.role to it.text }
            }.getOrDefault(emptyList())

            runCatching {
                db.chatDao().insert(
                    ChatMessageEntity(
                        role = "user",
                        text = clean,
                        toolSummary = "Background Voice"
                    )
                )
            }

            val resolvedLang = com.junaid.ai.ai.LanguageResolver.resolve(
                userPreference = savedLang,
                latestUserMessage = clean,
                history = priorHistory
            )
            val isFemaleVoice = VoiceGender.fromKey(vault.getVoiceGender()) == VoiceGender.FEMALE

            // Instant (<100ms) local phone control right from background voice!
            val fastRes = com.junaid.ai.automation.FastDeviceCommandRouter.tryExecute(
                rawInput = clean,
                targetLang = resolvedLang,
                isFemale = isFemaleVoice,
                appControl = appControl,
                deviceActions = deviceActions
            )
            if (fastRes.handled) {
                runCatching {
                    db.chatDao().insert(
                        ChatMessageEntity(
                            role = "assistant",
                            text = fastRes.replyText,
                            toolSummary = fastRes.toolSummary
                        )
                    )
                }
                if (fastRes.pendingChannel == "call" && !fastRes.pendingCallNumber.isNullOrBlank()) {
                    // Background call requires confirmation — open dialer safely without auto-placing a call
                    runCatching { deviceActions.openDialerWithNumber(fastRes.pendingCallNumber) }
                }
                if (!loopActive || paused) return@launch
                updateNotification("Done: \"${fastRes.replyText.take(45)}\"")
                speakBackgroundReply(fastRes.replyText, resolvedLang.displayName) {
                    if (loopActive && !paused) {
                        updateNotification("Mic active — listening in background...")
                        scheduleListenRestart(550L)
                    }
                }
                return@launch
            }

            val summary = runCatching { memoryRepo.buildContextSummary() }.getOrDefault("")
            val replyBuilder = StringBuilder()
            var lastError: String? = null

            runCatching {
                gemini.streamChat(
                    userMessage = clean,
                    history = priorHistory,
                    contextSummary = summary,
                    voiceMode = true,
                    languagePreference = savedLang
                ).collect { ev ->
                    when (ev) {
                        is GeminiStreamEvent.TextDelta -> replyBuilder.append(ev.text)
                        is GeminiStreamEvent.Error -> lastError = ev.message
                        else -> Unit
                    }
                }
            }

            val finalReply = replyBuilder.toString().trim().ifBlank {
                lastError ?: ""
            }
            if (finalReply.isBlank()) {
                updateNotification("Listening in background...")
                scheduleListenRestart(1500L)
                return@launch
            }

            runCatching {
                db.chatDao().insert(
                    ChatMessageEntity(
                        role = "assistant",
                        text = finalReply,
                        toolSummary = if (replyBuilder.isEmpty()) "error" else "Background Voice"
                    )
                )
            }

            if (!loopActive || paused) return@launch
            updateNotification("Speaking: \"${finalReply.take(45)}\"")
            speakBackgroundReply(finalReply, resolvedLang.displayName) {
                if (loopActive && !paused) {
                    updateNotification("Mic active — listening in background...")
                    scheduleListenRestart(550L)
                }
            }
        }
    }

    private suspend fun speakBackgroundReply(
        text: String,
        languagePreference: String,
        onDone: () -> Unit
    ) {
        val gender = VoiceGender.fromKey(vault.getVoiceGender())
        val spokeViaElevenLabs = runCatching {
            elevenLabsClient.speakViaElevenLabs(
                text = text,
                voiceGender = gender,
                languagePreference = languagePreference,
                onFinished = onDone
            )
        }.getOrDefault(false)

        if (!spokeViaElevenLabs) {
            voiceEngine.speak(text, onDone)
        }
    }

    private fun scheduleListenRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (loopActive && !paused) {
            mainHandler.postDelayed(restartRunnable, delayMs)
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JunaidAI::BackgroundVoice").apply {
                setReferenceCounted(false)
                acquire(60 * 60 * 1000L) // 1 hour renewable safety timeout
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun updateNotification(text: String) {
        currentStatusText = text
        _lastStatus.value = text
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, JunaidVoiceService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, JunaidVoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (paused) "JUNAID AI · Mic OFF" else "JUNAID AI · Mic ON"
        val toggleLabel = if (paused) "Mic ON" else "Mic OFF"
        val smallIconRes = if (paused) com.junaid.ai.R.drawable.ic_stat_mic_off else com.junaid.ai.R.drawable.ic_stat_mic

        val appIconBitmap = runCatching {
            android.graphics.BitmapFactory.decodeResource(resources, com.junaid.ai.R.mipmap.ic_launcher)
        }.getOrNull()

        return NotificationCompat.Builder(this, JunaidApplication.CHANNEL_VOICE_SERVICE)
            .setSmallIcon(smallIconRes)
            .apply { if (appIconBitmap != null) setLargeIcon(appIconBitmap) }
            .setContentTitle(title)
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .addAction(
                if (paused) android.R.drawable.ic_btn_speak_now else android.R.drawable.ic_lock_silent_mode,
                toggleLabel,
                pauseIntent
            )
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .build()
    }

    private fun stopServiceCleanly() {
        loopActive = false
        paused = false
        _isServiceRunning.value = false
        _isPaused.value = false
        _isMicEnabled.value = false
        _lastStatus.value = "Stopped"
        mainHandler.removeCallbacksAndMessages(null)
        activeReplyJob?.cancel()
        runCatching { voiceEngine.stopAll() }
        runCatching { elevenLabsClient.stopTtsPlayback() }
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        loopActive = false
        _isServiceRunning.value = false
        _isPaused.value = false
        _isMicEnabled.value = false
        mainHandler.removeCallbacksAndMessages(null)
        activeReplyJob?.cancel()
        runCatching { voiceEngine.release() }
        runCatching { elevenLabsClient.stopSession() }
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.junaid.ai.ACTION_STOP_VOICE_SERVICE"
        const val ACTION_TOGGLE_PAUSE = "com.junaid.ai.ACTION_TOGGLE_PAUSE_VOICE_SERVICE"
        const val ACTION_TOGGLE_MIC = "com.junaid.ai.ACTION_TOGGLE_MIC_VOICE_SERVICE"
        const val ACTION_MIC_ON = "com.junaid.ai.ACTION_MIC_ON_VOICE_SERVICE"
        const val ACTION_MIC_OFF = "com.junaid.ai.ACTION_MIC_OFF_VOICE_SERVICE"
        private const val NOTIFICATION_ID = 3101

        private val _isServiceRunning = MutableStateFlow(false)
        val isServiceRunning: StateFlow<Boolean> = _isServiceRunning

        private val _isPaused = MutableStateFlow(false)
        val isPaused: StateFlow<Boolean> = _isPaused

        private val _isMicEnabled = MutableStateFlow(false)
        val isMicEnabled: StateFlow<Boolean> = _isMicEnabled

        private val _lastStatus = MutableStateFlow("Off")
        val lastStatus: StateFlow<String> = _lastStatus

        fun start(context: Context) {
            val intent = Intent(context, JunaidVoiceService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun setMicEnabled(context: Context, enabled: Boolean) {
            if (!_isServiceRunning.value) {
                if (enabled) start(context)
                return
            }
            val action = if (enabled) ACTION_MIC_ON else ACTION_MIC_OFF
            val intent = Intent(context, JunaidVoiceService::class.java).setAction(action)
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, JunaidVoiceService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }
}
