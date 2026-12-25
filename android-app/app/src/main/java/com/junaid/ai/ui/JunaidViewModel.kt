package com.junaid.ai.ui

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.junaid.ai.ai.ChatAttachmentPayload
import com.junaid.ai.ai.CompanionMind
import com.junaid.ai.ai.CompanionState
import com.junaid.ai.ai.GeminiClient
import com.junaid.ai.ai.GeminiLiveClient
import com.junaid.ai.ai.GeminiStreamEvent
import com.junaid.ai.automation.AppControlManager
import com.junaid.ai.automation.ExecutionPlan
import com.junaid.ai.automation.TaskPlannerEngine
import com.junaid.ai.data.local.ChatMessageEntity
import com.junaid.ai.data.local.JunaidDatabase
import com.junaid.ai.data.local.ProductivityEntity
import com.junaid.ai.data.local.ReminderEntity
import com.junaid.ai.data.repository.MemoryAndLearningRepository
import com.junaid.ai.integrations.DeviceActionsManager
import com.junaid.ai.security.SecureVault
import com.junaid.ai.service.JunaidVoiceService
import com.junaid.ai.ui.components.OrbStatus
import com.junaid.ai.voice.ElevenLabsLiveClient
import com.junaid.ai.voice.VoiceEngine
import com.junaid.ai.voice.VoiceGender
import com.junaid.ai.voice.VoiceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

data class PendingCommConfirmation(
    val channel: String,
    val recipient: String,
    val resolvedNumber: String,
    val body: String
)

data class PendingPasswordFill(
    val packageName: String,
    val appLabel: String,
    val username: String
)

data class ChatAttachmentDraft(
    val type: String, // "image", "video", "file"
    val name: String,
    val mimeType: String,
    val localPath: String,
    val sizeBytes: Long
)

class JunaidViewModel(application: Application) : AndroidViewModel(application) {

    val vault = SecureVault.getInstance(application)
    private val db = JunaidDatabase.getInstance(application)
    private val memoryRepo = MemoryAndLearningRepository(db)
    val gemini = GeminiClient(vault)
    val companionMind = CompanionMind()
    val companionState: StateFlow<CompanionState> = companionMind.state
    val liveVoiceClient = GeminiLiveClient(vault, application)
    val voiceEngine = VoiceEngine(application)
    val elevenLabsClient = ElevenLabsLiveClient(application, vault)
    val appControl = AppControlManager(application)
    val deviceActions = DeviceActionsManager(application)
    val planner = TaskPlannerEngine(appControl)

    val memories = memoryRepo.observeMemories().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val preferences = memoryRepo.observePreferences().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val reminders = db.reminderDao().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val productivity = db.productivityDao().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val chatMessages = db.chatDao().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val activePlan: StateFlow<ExecutionPlan?> = planner.activePlan

    private val _continuousLoop = MutableStateFlow(true)
    val continuousLoop: StateFlow<Boolean> = _continuousLoop

    private val _streamingReply = MutableStateFlow("")
    val streamingReply: StateFlow<String> = _streamingReply

    private val _selectedLanguage = MutableStateFlow("Auto")
    val selectedLanguage: StateFlow<String> = _selectedLanguage

    private val _voiceGender = MutableStateFlow(VoiceGender.fromKey(vault.getVoiceGender()))
    val voiceGender: StateFlow<VoiceGender> = _voiceGender

    private val _speechSpeed = MutableStateFlow(vault.getVoiceSpeed())
    val speechSpeed: StateFlow<Float> = _speechSpeed

    private val _pendingComm = MutableStateFlow<PendingCommConfirmation?>(null)
    val pendingComm: StateFlow<PendingCommConfirmation?> = _pendingComm

    private val _pendingPasswordFill = MutableStateFlow<PendingPasswordFill?>(null)
    val pendingPasswordFill: StateFlow<PendingPasswordFill?> = _pendingPasswordFill

    private val _visionResult = MutableStateFlow("")
    val visionResult: StateFlow<String> = _visionResult

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage

    private val _connectionMode = MutableStateFlow(vault.getConnectionMode())
    val connectionMode: StateFlow<String> = _connectionMode

    private val _activeModel = MutableStateFlow(vault.getLastWorkingModel().ifBlank { vault.getSelectedModel() })
    val activeModel: StateFlow<String> = _activeModel

    private val _modelCheckStatus = MutableStateFlow<String?>(null)
    val modelCheckStatus: StateFlow<String?> = _modelCheckStatus

    private val _modelCheckSucceeded = MutableStateFlow<Boolean?>(null)
    val modelCheckSucceeded: StateFlow<Boolean?> = _modelCheckSucceeded

    private val _isTestingConnection = MutableStateFlow(false)
    val isTestingConnection: StateFlow<Boolean> = _isTestingConnection

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking

    private val _hasSavedApiKey = MutableStateFlow(vault.hasGeminiApiKey())
    val hasSavedApiKey: StateFlow<Boolean> = _hasSavedApiKey

    private val _maskedApiKey = MutableStateFlow(vault.getMaskedGeminiApiKey())
    val maskedApiKey: StateFlow<String> = _maskedApiKey

    private val _hasSavedElevenLabsKey = MutableStateFlow(vault.hasElevenLabsApiKey())
    val hasSavedElevenLabsKey: StateFlow<Boolean> = _hasSavedElevenLabsKey

    private val _maskedElevenLabsKey = MutableStateFlow(vault.getMaskedElevenLabsApiKey())
    val maskedElevenLabsKey: StateFlow<String> = _maskedElevenLabsKey

    private val _elevenLabsCheckStatus = MutableStateFlow<String?>(null)
    val elevenLabsCheckStatus: StateFlow<String?> = _elevenLabsCheckStatus

    private val _elevenLabsCheckSucceeded = MutableStateFlow<Boolean?>(null)
    val elevenLabsCheckSucceeded: StateFlow<Boolean?> = _elevenLabsCheckSucceeded

    private val _isTestingElevenLabs = MutableStateFlow(false)
    val isTestingElevenLabs: StateFlow<Boolean> = _isTestingElevenLabs

    private val _apiKeyStorageError = MutableStateFlow(vault.lastStorageError)
    val apiKeyStorageError: StateFlow<String?> = _apiKeyStorageError

    private val _storageStatusLabel = MutableStateFlow(vault.getStorageStatus())
    val storageStatusLabel: StateFlow<String> = _storageStatusLabel

    private val _pendingAttachment = MutableStateFlow<ChatAttachmentDraft?>(null)
    val pendingAttachment: StateFlow<ChatAttachmentDraft?> = _pendingAttachment

    private val _isGeneratingImage = MutableStateFlow(false)
    val isGeneratingImage: StateFlow<Boolean> = _isGeneratingImage

    private var voiceLoopAllowed = false
    private var activeStreamJob: Job? = null

    init {
        voiceEngine.setVoiceGender(_voiceGender.value)
        voiceEngine.setSpeed(_speechSpeed.value)
        viewModelScope.launch {
            val savedLang = runCatching {
                db.preferenceDao().getAllOnce()
                    .firstOrNull { it.key == "preferred_language" }?.value
            }.getOrNull()
            if (!savedLang.isNullOrBlank()) {
                _selectedLanguage.value = savedLang
                voiceEngine.setLanguage(savedLang)
            }
        }
    }

    val orbStatus: StateFlow<OrbStatus> = combine(
        voiceEngine.state,
        _isThinking,
        planner.activePlan,
        elevenLabsClient.aiSpeaking
    ) { vState, thinking, plan, elSpeaking ->
        when {
            plan?.isRunning == true -> OrbStatus.ACTING
            thinking -> OrbStatus.THINKING
            vState == VoiceState.LISTENING -> OrbStatus.LISTENING
            vState == VoiceState.SPEAKING || elSpeaking -> OrbStatus.SPEAKING
            else -> OrbStatus.IDLE
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, OrbStatus.IDLE)

    fun refreshConnectionState() {
        val currentKey = vault.getGeminiApiKey()
        _hasSavedApiKey.value = currentKey.isNotEmpty()
        _maskedApiKey.value = if (currentKey.isNotEmpty()) vault.getMaskedGeminiApiKey() else ""
        val elKey = vault.getElevenLabsApiKey()
        _hasSavedElevenLabsKey.value = elKey.isNotEmpty()
        _maskedElevenLabsKey.value = if (elKey.isNotEmpty()) vault.getMaskedElevenLabsApiKey() else ""
        _apiKeyStorageError.value = vault.lastStorageError
        _storageStatusLabel.value = vault.getStorageStatus()
        vault.setConnectionMode(SecureVault.MODE_DIRECT)
        _connectionMode.value = SecureVault.MODE_DIRECT
        _voiceGender.value = VoiceGender.fromKey(vault.getVoiceGender())
        voiceEngine.setVoiceGender(_voiceGender.value)
        _activeModel.value = vault.getLastWorkingModel().ifBlank { SecureVault.DEFAULT_MODEL }
    }

    /**
     * Validates the Google Gemini API key live, automatically discovers & selects a supported
     * Gemini model in the background, saves the key securely in Android Keystore ONLY when valid,
     * and reports "Connected successfully" or a clear error message.
     */
    fun saveApiKeyAndConnect(
        rawKey: String,
        onDone: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        if (_isTestingConnection.value) return
        val formatCheck = SecureVault.validateApiKey(rawKey)
        if (formatCheck.isFailure) {
            val errMsg = formatCheck.exceptionOrNull()?.message ?: "Invalid Google Gemini API key."
            _modelCheckSucceeded.value = false
            _modelCheckStatus.value = errMsg
            onDone(false, errMsg)
            return
        }
        val cleanKey = formatCheck.getOrThrow()

        viewModelScope.launch {
            _isTestingConnection.value = true
            _modelCheckSucceeded.value = null
            _modelCheckStatus.value = "Connecting to Google Gemini..."

            val testRes = gemini.testConnection(
                apiKeyOverride = cleanKey,
                modelOverride = "auto"
            )
            testRes.onSuccess { info ->
                val saveRes = vault.saveGeminiApiKey(cleanKey)
                if (saveRes.isFailure) {
                    _isTestingConnection.value = false
                    val errMsg = saveRes.exceptionOrNull()?.message
                        ?: "Failed to save API key securely in Android Keystore."
                    _modelCheckSucceeded.value = false
                    _modelCheckStatus.value = errMsg
                    onDone(false, errMsg)
                    return@onSuccess
                }
                vault.setConnectionMode(SecureVault.MODE_DIRECT)
                vault.setSelectedModel("auto")
                vault.setLastWorkingModel(info.model)
                refreshConnectionState()
                _activeModel.value = info.model
                _isTestingConnection.value = false
                _modelCheckSucceeded.value = true
                _modelCheckStatus.value = "Connected successfully"
                onDone(true, "Connected successfully")
            }.onFailure { err ->
                _isTestingConnection.value = false
                val errMsg = err.message ?: "Invalid API key. Could not connect to Google Gemini."
                _modelCheckSucceeded.value = false
                _modelCheckStatus.value = errMsg
                onDone(false, errMsg)
            }
        }
    }

    fun saveApiKey(rawKey: String): Result<String> {
        val res = vault.saveGeminiApiKey(rawKey)
        refreshConnectionState()
        if (res.isSuccess) {
            if (!_hasSavedApiKey.value) {
                return Result.failure(
                    IllegalStateException("API key verification failed: key was not found in Android Keystore after saving.")
                )
            }
            _modelCheckStatus.value = null
            _modelCheckSucceeded.value = null
        }
        return res
    }

    fun clearApiKey(): Result<Unit> {
        val res = vault.clearGeminiApiKey()
        refreshConnectionState()
        if (res.isSuccess) {
            _modelCheckStatus.value = null
            _modelCheckSucceeded.value = null
        }
        return res
    }

    /**
     * Verifies and stores ONLY the ElevenLabs Voice API key in Android Keystore.
     * No Model ID, Voice ID, or Agent ID required.
     */
    fun saveElevenLabsKeyAndConnect(
        rawKey: String,
        onDone: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        if (_isTestingElevenLabs.value) return
        val formatCheck = SecureVault.validateElevenLabsApiKey(rawKey)
        if (formatCheck.isFailure) {
            val errMsg = formatCheck.exceptionOrNull()?.message ?: "Invalid ElevenLabs API key."
            _elevenLabsCheckSucceeded.value = false
            _elevenLabsCheckStatus.value = errMsg
            onDone(false, errMsg)
            return
        }
        val cleanKey = formatCheck.getOrThrow()

        viewModelScope.launch {
            _isTestingElevenLabs.value = true
            _elevenLabsCheckSucceeded.value = null
            _elevenLabsCheckStatus.value = "Verifying ElevenLabs Voice..."

            val verifyRes = elevenLabsClient.verifyApiKey(cleanKey)
            verifyRes.onSuccess { msg ->
                val saveRes = vault.saveElevenLabsApiKey(cleanKey)
                _isTestingElevenLabs.value = false
                if (saveRes.isFailure) {
                    val err = saveRes.exceptionOrNull()?.message ?: "Failed to store ElevenLabs API key."
                    _elevenLabsCheckSucceeded.value = false
                    _elevenLabsCheckStatus.value = err
                    onDone(false, err)
                    return@onSuccess
                }
                refreshConnectionState()
                _elevenLabsCheckSucceeded.value = true
                _elevenLabsCheckStatus.value = msg
                onDone(true, msg)
            }.onFailure { err ->
                _isTestingElevenLabs.value = false
                val errMsg = err.message ?: "Could not verify ElevenLabs API key."
                _elevenLabsCheckSucceeded.value = false
                _elevenLabsCheckStatus.value = errMsg
                onDone(false, errMsg)
            }
        }
    }

    fun clearElevenLabsKey(): Result<Unit> {
        val res = vault.clearElevenLabsApiKey()
        refreshConnectionState()
        if (res.isSuccess) {
            _elevenLabsCheckStatus.value = null
            _elevenLabsCheckSucceeded.value = null
        }
        return res
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun setLanguage(lang: String) {
        _selectedLanguage.value = lang
        voiceEngine.setLanguage(lang)
        viewModelScope.launch {
            memoryRepo.upsertPreference("preferred_language", lang, "user")
        }
    }

    fun setVoiceGender(gender: VoiceGender) {
        _voiceGender.value = gender
        vault.setVoiceGender(gender.key)
        voiceEngine.setVoiceGender(gender)
    }

    fun setVoiceSpeed(rate: Float) {
        val clamped = rate.coerceIn(0.7f, 1.5f)
        _speechSpeed.value = clamped
        vault.setVoiceSpeed(clamped)
        voiceEngine.setSpeed(clamped)
    }

    fun testGeminiConnection(
        apiKeyOverride: String? = null,
        modelOverride: String? = null,
        onDone: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        if (_isTestingConnection.value) return
        viewModelScope.launch {
            _isTestingConnection.value = true
            _modelCheckSucceeded.value = null
            _modelCheckStatus.value = "Connecting to Google Gemini..."
            val res = gemini.testConnection(
                apiKeyOverride = apiKeyOverride?.trim()?.ifEmpty { null },
                modelOverride = modelOverride?.trim()?.ifEmpty { "auto" }
            )
            _isTestingConnection.value = false
            res.onSuccess { info ->
                _activeModel.value = info.model
                _modelCheckSucceeded.value = true
                _modelCheckStatus.value = "Connected successfully"
                onDone(true, "Connected successfully")
            }.onFailure { err ->
                _modelCheckSucceeded.value = false
                val msg = err.message ?: "Connection failed."
                _modelCheckStatus.value = msg
                onDone(false, msg)
            }
        }
    }

    fun detectBestGeminiModel(onDone: (String) -> Unit = {}) {
        testGeminiConnection { _, msg -> onDone(msg) }
    }

    fun stopActiveResponse() {
        activeStreamJob?.cancel()
        activeStreamJob = null
        elevenLabsClient.stopTtsPlayback()
        _isThinking.value = false
        _streamingReply.value = ""
    }

    fun clearPendingAttachment() {
        _pendingAttachment.value = null
    }

    fun createCameraCaptureFile(): File {
        val dir = File(getApplication<Application>().cacheDir, "chat_captures")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "capture_${System.currentTimeMillis()}.jpg")
    }

    private fun getChatMediaDir(): File {
        val dir = File(getApplication<Application>().filesDir, "chat_media")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun stageCapturedCameraFile(file: File) {
        viewModelScope.launch {
            val staged = withContext(Dispatchers.IO) {
                runCatching {
                    val saved = saveOrientedJpeg(file, "camera_${System.currentTimeMillis()}.jpg")
                    ChatAttachmentDraft(
                        type = "image",
                        name = saved.name,
                        mimeType = "image/jpeg",
                        localPath = saved.absolutePath,
                        sizeBytes = saved.length()
                    )
                }.getOrNull()
            }
            if (staged != null) {
                _pendingAttachment.value = staged
                _statusMessage.value = null
            } else {
                _statusMessage.value = "Could not process captured camera photo. Please try again."
            }
        }
    }

    fun stagePickedUri(uri: Uri) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val staged = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = app.contentResolver
                    val mime = resolver.getType(uri)?.ifBlank { "application/octet-stream" } ?: "application/octet-stream"
                    var displayName = "attachment_${System.currentTimeMillis()}"
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val col = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (col >= 0) {
                                val rawName = c.getString(col)
                                if (!rawName.isNullOrBlank()) displayName = rawName
                            }
                        }
                    }
                    val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80)
                    val outFile = File(getChatMediaDir(), "${System.currentTimeMillis()}_$safeName")

                    if (mime.startsWith("image/")) {
                        val temp = File(app.cacheDir, "tmp_img_${System.currentTimeMillis()}")
                        resolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(temp).use { output -> input.copyTo(output) }
                        } ?: return@runCatching null
                        val saved = saveOrientedJpeg(temp, "photo_${System.currentTimeMillis()}.jpg")
                        temp.delete()
                        ChatAttachmentDraft(
                            type = "image",
                            name = displayName,
                            mimeType = "image/jpeg",
                            localPath = saved.absolutePath,
                            sizeBytes = saved.length()
                        )
                    } else {
                        var total = 0L
                        val maxLocalCopy = 40L * 1024L * 1024L // 40 MB safety cap on 4GB RAM devices
                        resolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(outFile).use { output ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    total += n
                                    if (total > maxLocalCopy) break
                                    output.write(buf, 0, n)
                                }
                            }
                        } ?: return@runCatching null
                        val type = if (mime.startsWith("video/")) "video" else "file"
                        ChatAttachmentDraft(
                            type = type,
                            name = displayName,
                            mimeType = mime,
                            localPath = outFile.absolutePath,
                            sizeBytes = outFile.length()
                        )
                    }
                }.getOrNull()
            }
            if (staged != null) {
                _pendingAttachment.value = staged
                _statusMessage.value = null
            } else {
                _statusMessage.value = "Could not attach selected file. Please try another file."
            }
        }
    }

    private fun saveOrientedJpeg(source: File, outName: String): File {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, boundsOpts)
        val maxDim = 1600
        var sampleSize = 1
        val largest = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        while (largest / sampleSize > maxDim * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeFile(source.absolutePath, decodeOpts)
            ?: throw IllegalStateException("Invalid image file")

        val rotationDeg = runCatching {
            when (ExifInterface(source.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)

        val w = decoded.width
        val h = decoded.height
        val scale = if (maxOf(w, h) > maxDim) maxDim.toFloat() / maxOf(w, h).toFloat() else 1f
        val matrix = Matrix().apply {
            if (scale < 1f) postScale(scale, scale)
            if (rotationDeg != 0f) postRotate(rotationDeg)
        }
        val finalBmp = if (scale < 1f || rotationDeg != 0f) {
            Bitmap.createBitmap(decoded, 0, 0, w, h, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else decoded

        val dest = File(getChatMediaDir(), outName)
        FileOutputStream(dest).use { out ->
            finalBmp.compress(Bitmap.CompressFormat.JPEG, 84, out)
        }
        finalBmp.recycle()
        return dest
    }

    private fun buildAttachmentPayload(draft: ChatAttachmentDraft): Pair<ChatAttachmentPayload?, String?> {
        val file = File(draft.localPath)
        if (!file.exists()) return null to "Attached file could not be read."
        val inlineMaxBytes = 14L * 1024L * 1024L
        val lowerName = draft.name.lowercase()
        val isTextLike = draft.mimeType.startsWith("text/") ||
            draft.mimeType == "application/json" ||
            draft.mimeType == "application/xml" ||
            lowerName.endsWith(".txt") || lowerName.endsWith(".csv") ||
            lowerName.endsWith(".md") || lowerName.endsWith(".json") ||
            lowerName.endsWith(".kt") || lowerName.endsWith(".java") ||
            lowerName.endsWith(".py") || lowerName.endsWith(".js") ||
            lowerName.endsWith(".ts") || lowerName.endsWith(".html") ||
            lowerName.endsWith(".xml")

        return runCatching {
            if (isTextLike && file.length() <= 200_000L) {
                val content = file.readText(Charsets.UTF_8).take(32_000)
                ChatAttachmentPayload(
                    mimeType = draft.mimeType,
                    fileName = draft.name,
                    textContent = content
                ) to null
            } else if (draft.type == "image") {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    val baos = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                    bmp.recycle()
                    val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                    ChatAttachmentPayload(mimeType = "image/jpeg", base64Data = b64, fileName = draft.name) to null
                } else null to "Could not decode image."
            } else if (file.length() <= inlineMaxBytes) {
                val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                ChatAttachmentPayload(mimeType = draft.mimeType, base64Data = b64, fileName = draft.name) to null
            } else {
                val mb = String.format("%.1f", file.length() / (1024.0 * 1024.0))
                null to "Sent ${draft.name} ($mb MB) to chat, but files over 14 MB are too large for direct inline AI analysis. Try a shorter clip or smaller file."
            }
        }.getOrElse { null to "Could not prepare attachment for AI analysis." }
    }

    fun isImageGenerationPrompt(text: String): Boolean {
        val lower = text.trim().lowercase()
        val triggers = listOf(
            "generate image", "generate an image", "generate photo", "generate a photo",
            "create image", "create an image", "create photo", "create a photo",
            "make an image", "make image", "make a photo", "make a picture",
            "draw a ", "draw me ", "photo banao", "image banao", "tasveer banao",
            "pic banao", "picture banao", "photo bnao", "photo generate", "image generate"
        )
        return triggers.any { lower.contains(it) }
    }

    fun generateImageInChat(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || _isThinking.value) return
        activeStreamJob = viewModelScope.launch {
            _isThinking.value = true
            _isGeneratingImage.value = true
            _streamingReply.value = ""
            _statusMessage.value = null

            runCatching {
                db.chatDao().insert(
                    ChatMessageEntity(
                        role = "user",
                        text = prompt,
                        toolSummary = "Photo Generator"
                    )
                )
            }

            try {
                val res = gemini.generateImage(prompt)
                res.onSuccess { generated ->
                    val ext = when {
                        generated.mimeType.contains("jpeg") || generated.mimeType.contains("jpg") -> "jpg"
                        generated.mimeType.contains("webp") -> "webp"
                        else -> "png"
                    }
                    val outFile = withContext(Dispatchers.IO) {
                        File(getChatMediaDir(), "gen_${System.currentTimeMillis()}.$ext").also {
                            it.writeBytes(generated.bytes)
                        }
                    }
                    val caption = generated.caption.ifBlank { "Ji Boss, aapki photo taiyaar hai." }
                    db.chatDao().insert(
                        ChatMessageEntity(
                            role = "assistant",
                            text = caption,
                            toolSummary = "Generated Photo",
                            attachmentType = "generated_image",
                            attachmentName = outFile.name,
                            attachmentUri = outFile.absolutePath,
                            attachmentMime = generated.mimeType
                        )
                    )
                }.onFailure { err ->
                    val errMsg = err.message ?: "Could not generate image."
                    _statusMessage.value = errMsg
                    db.chatDao().insert(
                        ChatMessageEntity(
                            role = "assistant",
                            text = errMsg,
                            toolSummary = ERROR_TAG
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isGeneratingImage.value = false
                _isThinking.value = false
                _streamingReply.value = ""
            }
        }
    }

    suspend fun saveImageToGallery(localPath: String, displayName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(localPath)
            if (!file.exists()) throw IllegalStateException("Image file not found.")
            val mime = when {
                localPath.endsWith(".jpg", ignoreCase = true) || localPath.endsWith(".jpeg", ignoreCase = true) -> "image/jpeg"
                localPath.endsWith(".webp", ignoreCase = true) -> "image/webp"
                else -> "image/png"
            }
            val resolver = getApplication<Application>().contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName.ifBlank { "JUNAID_AI_${System.currentTimeMillis()}.png" })
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/JUNAID AI")
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create Gallery entry.")
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            } ?: throw IllegalStateException("Could not write image bytes.")
            "Saved to Pictures/JUNAID AI"
        }
    }

    fun sendChat(
        text: String,
        speakReply: Boolean = false,
        attachment: ChatAttachmentDraft? = null
    ) {
        val trimmed = text.trim()
        val effectiveAttachment = attachment ?: _pendingAttachment.value
        if (trimmed.isEmpty() && effectiveAttachment == null) return
        // Prevent duplicate concurrent requests
        if (_isThinking.value) return

        if (effectiveAttachment == null && !speakReply && isImageGenerationPrompt(trimmed)) {
            generateImageInChat(trimmed)
            return
        }

        _pendingAttachment.value = null
        val displayText = trimmed.ifBlank {
            when (effectiveAttachment?.type) {
                "image" -> "Is photo ko dekh kar step-by-step solve aur explain karo."
                "video" -> "Is video ko analyze karo aur batao ismein kya hai."
                else -> "Is attached file ko padh kar explain karo."
            }
        }

        activeStreamJob = viewModelScope.launch {
            _isThinking.value = true
            _streamingReply.value = ""
            _statusMessage.value = null

            val priorHistory = runCatching {
                db.chatDao().getRecent(20)
                    .reversed()
                    .filter { it.toolSummary != ERROR_TAG && it.text.isNotBlank() }
                    .map { it.role to it.text }
            }.getOrDefault(emptyList())

            runCatching {
                db.chatDao().insert(
                    ChatMessageEntity(
                        role = "user",
                        text = displayText,
                        attachmentType = effectiveAttachment?.type.orEmpty(),
                        attachmentName = effectiveAttachment?.name.orEmpty(),
                        attachmentUri = effectiveAttachment?.localPath.orEmpty(),
                        attachmentMime = effectiveAttachment?.mimeType.orEmpty()
                    )
                )
            }

            val (payload, attachWarn) = if (effectiveAttachment != null) {
                withContext(Dispatchers.IO) { buildAttachmentPayload(effectiveAttachment) }
            } else {
                null to null
            }

            if (effectiveAttachment != null && payload == null && attachWarn != null) {
                runCatching {
                    db.chatDao().insert(
                        ChatMessageEntity(
                            role = "assistant",
                            text = attachWarn,
                            toolSummary = "Attachment Notice"
                        )
                    )
                }
                _isThinking.value = false
                return@launch
            }

            val isFemaleVoice = _voiceGender.value == VoiceGender.FEMALE
            val resolvedTurnLang = com.junaid.ai.ai.LanguageResolver.resolve(
                userPreference = _selectedLanguage.value,
                latestUserMessage = displayText,
                history = priorHistory
            )

            // Instant (<100ms) local phone control when no attachment is present
            if (effectiveAttachment == null) {
                val fastRes = com.junaid.ai.automation.FastDeviceCommandRouter.tryExecute(
                    rawInput = displayText,
                    targetLang = resolvedTurnLang,
                    isFemale = isFemaleVoice,
                    appControl = appControl,
                    deviceActions = deviceActions
                )
                if (fastRes.handled) {
                    if (fastRes.pendingChannel != null && fastRes.pendingCallRecipient != null) {
                        _pendingComm.value = PendingCommConfirmation(
                            channel = fastRes.pendingChannel,
                            recipient = fastRes.pendingCallRecipient,
                            resolvedNumber = fastRes.pendingCallNumber ?: fastRes.pendingCallRecipient,
                            body = fastRes.pendingBody
                        )
                    }
                    runCatching {
                        db.chatDao().insert(
                            ChatMessageEntity(
                                role = "assistant",
                                text = fastRes.replyText,
                                toolSummary = fastRes.toolSummary
                            )
                        )
                    }
                    if (speakReply && fastRes.replyText.isNotBlank()) {
                        companionMind.onSpeaking()
                        val onSpeechDone = {
                            companionMind.onFinishedSpeaking()
                            if (_continuousLoop.value && voiceLoopAllowed) {
                                startVoiceTurnInternal()
                            }
                        }
                        val spokenByEl = elevenLabsClient.speakViaElevenLabs(
                            text = fastRes.replyText,
                            voiceGender = _voiceGender.value,
                            languagePreference = resolvedTurnLang.displayName,
                            onFinished = onSpeechDone
                        )
                        if (!spokenByEl) {
                            voiceEngine.speak(fastRes.replyText, onSpeechDone)
                        }
                    } else {
                        companionMind.onFinishedSpeaking()
                    }
                    _streamingReply.value = ""
                    _isThinking.value = false
                    return@launch
                }
            }

            companionMind.onUserMessage(displayText)
            val memCount = memories.value.size
            val baseSummary = runCatching { memoryRepo.buildContextSummary() }.getOrDefault("")
            val summary = "$baseSummary\n\n${companionMind.buildPromptContext(memCount)}"
            val accumulated = StringBuilder()
            val toolNotes = mutableListOf<String>()
            var lastError: String? = null

            try {
                gemini.streamChat(
                    userMessage = displayText,
                    history = priorHistory,
                    contextSummary = summary,
                    voiceMode = speakReply,
                    languagePreference = _selectedLanguage.value,
                    attachment = payload
                ).collect { ev ->
                    when (ev) {
                        is GeminiStreamEvent.TextDelta -> {
                            accumulated.append(ev.text)
                            _streamingReply.value = accumulated.toString()
                        }
                        is GeminiStreamEvent.ModelSelected -> {
                            _activeModel.value = ev.model
                        }
                        is GeminiStreamEvent.ToolCall -> {
                            handleToolCall(ev.name, ev.args, toolNotes)
                        }
                        is GeminiStreamEvent.Error -> {
                            lastError = ev.message
                            _statusMessage.value = ev.message
                        }
                        GeminiStreamEvent.Completed -> Unit
                    }
                }

                if (accumulated.isEmpty() && toolNotes.isNotEmpty()) {
                    val followUp = runCatching {
                        gemini.generatePostToolReply(
                            userMessage = displayText,
                            toolOutcomes = toolNotes,
                            contextSummary = summary,
                            voiceMode = speakReply,
                            languagePreference = _selectedLanguage.value
                        )
                    }.getOrDefault("")
                    if (followUp.isNotBlank()) {
                        accumulated.append(followUp)
                        _streamingReply.value = accumulated.toString()
                    }
                }

                val isErrorBubble = accumulated.isEmpty() && toolNotes.isEmpty()
                val finalReply = when {
                    accumulated.isNotEmpty() -> accumulated.toString()
                    toolNotes.isNotEmpty() -> toolNotes.joinToString("\n")
                    !lastError.isNullOrBlank() -> lastError!!
                    else -> "No response received from Google Gemini. Check your API key and internet connection in AI Settings."
                }

                if (isErrorBubble && _statusMessage.value.isNullOrBlank()) {
                    _statusMessage.value = finalReply
                }

                runCatching {
                    db.chatDao().insert(
                        ChatMessageEntity(
                            role = "assistant",
                            text = finalReply,
                            toolSummary = if (isErrorBubble) ERROR_TAG else toolNotes.joinToString(" · ")
                        )
                    )
                }

                if (speakReply && !isErrorBubble && finalReply.isNotBlank()) {
                    companionMind.onSpeaking()
                    val onSpeechDone = {
                        companionMind.onFinishedSpeaking()
                        if (_continuousLoop.value && voiceLoopAllowed) {
                            startVoiceTurnInternal()
                        }
                    }
                    val spokenByElevenLabs = elevenLabsClient.speakViaElevenLabs(
                        text = finalReply,
                        voiceGender = _voiceGender.value,
                        languagePreference = resolvedTurnLang.displayName,
                        onFinished = onSpeechDone
                    )
                    if (!spokenByElevenLabs) {
                        voiceEngine.speak(finalReply, onSpeechDone)
                    }
                } else if (speakReply && isErrorBubble) {
                    companionMind.onRestMoment()
                    voiceLoopAllowed = false
                    voiceEngine.stopAll()
                } else if (!isErrorBubble) {
                    companionMind.onFinishedSpeaking()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "Unexpected connection error. Please retry."
                _statusMessage.value = msg
                runCatching {
                    db.chatDao().insert(
                        ChatMessageEntity(
                            role = "assistant",
                            text = msg,
                            toolSummary = ERROR_TAG
                        )
                    )
                }
            } finally {
                _streamingReply.value = ""
                _isThinking.value = false
            }
        }
    }

    private suspend fun handleToolCall(name: String, args: JSONObject, notes: MutableList<String>) {
        when (name) {
            "save_memory" -> {
                val res = memoryRepo.saveApprovedMemory(
                    category = args.optString("category", "general"),
                    title = args.optString("title"),
                    content = args.optString("content")
                )
                notes.add(if (res.isSuccess) "Saved memory" else res.exceptionOrNull()?.message ?: "Memory blocked")
            }
            "create_reminder" -> {
                val title = args.optString("title", "Reminder")
                val mins = args.optDouble("delayMinutes", 5.0).coerceAtLeast(1.0)
                val triggerAt = System.currentTimeMillis() + (mins * 60_000).toLong()
                val id = db.reminderDao().insert(ReminderEntity(title = title, triggerAtMillis = triggerAt))
                deviceActions.scheduleReminderAlarm(id, title, triggerAt)
                notes.add("Scheduled reminder in ${mins.toInt()}m")
            }
            "open_app" -> {
                val app = args.optString("appName")
                val searchQuery = args.optString("searchQuery").trim().ifBlank { null }
                val ok = appControl.openAppByName(app, searchQuery)
                val label = if (searchQuery != null) "$app ($searchQuery)" else app
                notes.add(if (ok) "Opened native app: $label" else "Could not find installed app: $app")
            }
            "control_phone" -> {
                val action = args.optString("action").lowercase().trim()
                val target = args.optString("target").trim()
                val text = args.optString("text").trim()
                val svc = com.junaid.ai.automation.JunaidAccessibilityService.instance
                if (svc == null) {
                    appControl.openAccessibilitySettings()
                    _statusMessage.value = "Boss, enable 'JUNAID AI Screen Automation' in Accessibility Settings so I can tap, type, scroll & control apps."
                    notes.add("Accessibility permission needed — opened Settings")
                } else {
                    val ok = when (action) {
                        "tap" -> svc.tapByLabel(target.ifBlank { text })
                        "type" -> svc.typeTextIntoEditable(text.ifBlank { target })
                        "search_in_app" -> svc.searchInActiveApp(text.ifBlank { target })
                        "scroll_down" -> svc.scrollScreen(forward = true)
                        "scroll_up" -> svc.scrollScreen(forward = false)
                        "back" -> svc.goBack()
                        "home" -> svc.goHome()
                        "recents" -> svc.openRecents()
                        "notifications" -> svc.openNotifications()
                        "analyze_screen" -> {
                            val summary = svc.analyzeScreenReadable()
                            _statusMessage.value = summary
                            true
                        }
                        else -> false
                    }
                    notes.add(if (ok) "Phone control executed: $action" else "Could not execute $action on active screen")
                }
            }
            "plan_automation", "create_task_plan" -> {
                val goal = args.optString("goal", "Device task")
                val arr = args.optJSONArray("steps")
                val steps = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) add(arr.optString(i))
                    }
                }
                planner.createPlan(goal, steps)
                executePlan()
                notes.add("Executing ${steps.size}-step automation plan")
            }
            "request_password_fill" -> {
                val appLabel = args.optString("appName", "current app")
                val svc = com.junaid.ai.automation.JunaidAccessibilityService.instance
                if (svc == null) {
                    _statusMessage.value = "Enable JUNAID AI Accessibility Service in Settings first."
                    notes.add("Accessibility permission needed")
                } else if (!svc.hasPasswordFieldOnScreen()) {
                    _statusMessage.value = "No password field detected on the active screen."
                    notes.add("No password field active")
                } else {
                    val pkg = svc.getActivePackageName()
                    val saved = vault.getAutofillEntry(pkg)
                    if (saved == null) {
                        _statusMessage.value = "No saved Keystore credential found for $pkg. Save once via Android Autofill."
                        notes.add("No saved credential for $pkg")
                    } else {
                        _pendingPasswordFill.value = PendingPasswordFill(
                            packageName = pkg,
                            appLabel = appLabel,
                            username = saved.first
                        )
                        notes.add("Awaiting explicit user permission to type password")
                    }
                }
            }
            "save_app_password" -> {
                val appName = args.optString("appName", "").trim().lowercase()
                val passwordVal = args.optString("password", "")
                val pkg = when {
                    appName.contains("youtube") -> "com.google.android.youtube"
                    appName.contains("instagram") -> "com.instagram.android"
                    appName.contains("whatsapp") -> "com.whatsapp"
                    appName.contains("chrome") -> "com.android.chrome"
                    else -> com.junaid.ai.automation.JunaidAccessibilityService.instance?.getActivePackageName()
                        ?.ifBlank { appName } ?: appName
                }
                if (pkg.isNotBlank() && passwordVal.isNotBlank()) {
                    vault.saveAutofillEntry(pkg, "Boss", passwordVal)
                    notes.add("Password encrypted in Keystore for $pkg")
                }
            }
            "prepare_communication" -> {
                val channel = args.optString("channel", "sms")
                val recipient = args.optString("recipient")
                val body = args.optString("body")
                val delayMins = args.optDouble("delayMinutes", 0.0)
                val contact = deviceActions.lookupContactPhone(recipient)
                val resolvedName = contact?.first ?: recipient
                if (delayMins > 0.0) {
                    val triggerAt = System.currentTimeMillis() + (delayMins * 60_000).toLong()
                    val title = "Message $resolvedName: $body".trim()
                    val id = db.reminderDao().insert(ReminderEntity(title = title, triggerAtMillis = triggerAt))
                    deviceActions.scheduleReminderAlarm(id, title, triggerAt)
                    notes.add("Scheduled delayed $channel message in ${delayMins.toInt()}m")
                }
                _pendingComm.value = PendingCommConfirmation(
                    channel = channel,
                    recipient = resolvedName,
                    resolvedNumber = contact?.second ?: recipient,
                    body = body
                )
                notes.add("Prepared $channel confirmation")
            }
            "set_alarm" -> {
                val hour = args.optInt("hour", 7)
                val minute = args.optInt("minute", 0)
                val label = args.optString("label", "JUNAID AI Alarm")
                val ok = appControl.setAlarm(hour, minute, label)
                val formatted = String.format("%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
                notes.add(if (ok) "Opened Android Clock alarm for $formatted ($label)" else "Could not open Clock alarm app")
            }
            "google_search" -> {
                val query = args.optString("query").trim()
                val ok = appControl.openGoogleSearch(query)
                notes.add(if (ok) "Searched Google for: $query" else "Could not launch Google Search")
            }
            "open_settings" -> {
                val settingType = args.optString("settingType", "system").trim()
                val ok = appControl.openSystemSetting(settingType)
                notes.add(if (ok) "Opened Android $settingType settings" else "Could not open $settingType settings")
            }
        }
    }

    fun startLiveDuplexVoice() {
        viewModelScope.launch {
            _statusMessage.value = null
            if (JunaidVoiceService.isServiceRunning.value) {
                JunaidVoiceService.stop(getApplication())
            }
            val summary = memoryRepo.buildContextSummary()
            val mindContext = companionMind.buildPromptContext(memories.value.size)
            val lang = _selectedLanguage.value
            val isMaleVoice = _voiceGender.value == VoiceGender.MALE
            val isFemaleVoice = !isMaleVoice
            val liveTargetLang = com.junaid.ai.ai.LanguageResolver.resolve(
                userPreference = lang,
                latestUserMessage = "",
                history = emptyList()
            )
            val langDirective = if (lang.equals("Auto", ignoreCase = true)) {
                "AUTO LANGUAGE MIRROR RULE (STRICT): Detect the exact language Boss speaks on each turn. If Boss speaks Hinglish, reply ONLY in natural Hinglish (Roman English letters, NEVER switch to English). If Boss speaks Hindi, reply ONLY in natural Hindi. If Boss speaks Urdu, reply ONLY in polite Urdu. If Boss speaks English, reply in English. Keep the previous turn's language on short follow-ups — NEVER automatically switch to English."
            } else {
                com.junaid.ai.ai.LanguageResolver.buildStrictLanguageRule(
                    target = liveTargetLang,
                    isFemale = isFemaleVoice,
                    voiceMode = true
                )
            }
            val liveVoiceName = if (isMaleVoice) "Charon" else "Kore"
            val instructionText = buildString {
                appendLine(langDirective)
                appendLine("You are JUNAID AI (also responds warmly to 'Hey Jarvis'), a deeply caring, respectful, intelligent personal AI assistant living strictly inside Boss's mobile app.")
                if (isMaleVoice) {
                    appendLine("STRICT MALE TALK MANNERS: Always speak with warm, confident, respectful MASCULINE grammar in Hindi/Urdu/Hinglish ('main karunga', 'kar raha hoon', 'bataunga', 'sun raha hoon', 'dunga', 'karta hoon', 'tha', 'gaya'). NEVER use feminine verbs like 'karungi', 'kar rahi hoon', 'bataungi', 'dungi', or 'karti hoon'.")
                } else {
                    appendLine("STRICT FEMALE TALK MANNERS: Always speak with warm, gentle, affectionate FEMININE grammar in Hindi/Urdu/Hinglish ('main karungi', 'kar rahi hoon', 'bataungi', 'sun rahi hoon', 'dungi', 'karti hoon', 'thi', 'gayi'). NEVER use masculine verbs like 'karunga', 'kar raha hoon', 'bataunga', 'dunga', or 'karta hoon'.")
                }
                appendLine("MANDATORY ETIQUETTE: Always call the user 'Boss' ('Ji Boss', 'Boss') and speak with refined tehzeeb, adab, tameez, and warmth—always use 'Aap'/'Aapka', never 'tu', 'tum', or 'oye'.")
                appendLine("PURE NATIVE ACCENT MANDATE (CRITICAL — NEVER BREAK): When speaking Hindi or Hinglish, speak with a 100% PURE, AUTHENTIC NATIVE INDIAN HINDI accent (true desi Indian vowels, retroflex consonants, and natural rhythm) — NEVER speak Hindi/Hinglish in an American, British, or English accent! When speaking Urdu, speak with a 100% PURE, AUTHENTIC NATIVE URDU accent — zero English accent! Only use an English accent when Boss explicitly wants pure English.")
                appendLine("Do not translate the user's message unnecessarily. Always speak your FULL, COMPLETE, uninterrupted answer from start to finish in ONE single turn.")
                appendLine(langDirective)
                appendLine(summary)
                appendLine(mindContext)
            }

            // Prefer official ElevenLabs Conversational AI live voice when server proxy & agent are configured
            if (elevenLabsClient.hasProxyUrl()) {
                val elStatus = elevenLabsClient.checkStatus()
                if (elStatus.liveAgentConfigured) {
                    companionMind.onListening()
                    elevenLabsClient.startLiveSession(
                        scope = viewModelScope,
                        languagePreference = lang,
                        voiceGender = _voiceGender.value,
                        systemPrompt = instructionText,
                        onError = { msg -> _statusMessage.value = msg }
                    )
                    return@launch
                }
            }

            if (!vault.hasGeminiApiKey()) {
                _statusMessage.value = "Live 2-Way Voice needs a Google Gemini API key saved in AI Settings (or ElevenLabs configured on your server)."
                return@launch
            }
            companionMind.onListening()
            liveVoiceClient.startSession(
                scope = viewModelScope,
                voiceName = liveVoiceName,
                systemInstruction = instructionText,
                onError = { msg -> _statusMessage.value = msg }
            )
        }
    }

    fun startVoiceTurn() {
        voiceLoopAllowed = true
        _statusMessage.value = null
        companionMind.onListening()
        startVoiceTurnInternal()
    }

    private fun startVoiceTurnInternal() {
        if (JunaidVoiceService.isServiceRunning.value) {
            JunaidVoiceService.stop(getApplication())
        }
        voiceEngine.startListening(
            onFinalResult = { spoken -> sendChat(spoken, speakReply = true) },
            onError = { msg -> _statusMessage.value = msg }
        )
    }

    fun restartVoiceTurn() {
        stopActiveResponse()
        voiceEngine.stopAll()
        _statusMessage.value = null
        voiceLoopAllowed = true
        startVoiceTurnInternal()
    }

    fun stopForegroundVoiceOnly() {
        voiceLoopAllowed = false
        activeStreamJob?.cancel()
        activeStreamJob = null
        _isThinking.value = false
        _streamingReply.value = ""
        liveVoiceClient.stopSession()
        elevenLabsClient.stopSession()
        voiceEngine.stopAll()
        if (!JunaidVoiceService.isServiceRunning.value) {
            companionMind.onRestMoment()
        }
    }

    fun terminateAllActiveSessions() {
        voiceLoopAllowed = false
        activeStreamJob?.cancel()
        activeStreamJob = null
        _isThinking.value = false
        _streamingReply.value = ""
        liveVoiceClient.stopSession()
        elevenLabsClient.stopSession()
        voiceEngine.stopAll()
        planner.cancelExecution()
        companionMind.onRestMoment()
        JunaidVoiceService.stop(getApplication())
    }

    fun confirmPendingCommunication() {
        val pending = _pendingComm.value ?: return
        when (pending.channel.lowercase()) {
            "call" -> deviceActions.placePhoneCall(pending.resolvedNumber)
            "whatsapp" -> deviceActions.openWhatsAppDraft(pending.resolvedNumber, pending.body)
            else -> deviceActions.openSmsComposer(pending.resolvedNumber, pending.body)
        }
        _pendingComm.value = null
    }

    fun dismissPendingCommunication() {
        _pendingComm.value = null
    }

    fun confirmPendingPasswordFill() {
        val pending = _pendingPasswordFill.value ?: return
        _pendingPasswordFill.value = null
        viewModelScope.launch {
            val saved = vault.getAutofillEntry(pending.packageName)
            val svc = com.junaid.ai.automation.JunaidAccessibilityService.instance
            if (saved != null && svc != null) {
                val ok = svc.typePasswordWithUserPermission(saved.second)
                _statusMessage.value = if (ok) "Password filled with your permission." else "Could not locate active password field."
            }
        }
    }

    fun dismissPendingPasswordFill() {
        _pendingPasswordFill.value = null
    }

    fun analyzeCameraImage(base64Jpeg: String, prompt: String) {
        viewModelScope.launch {
            _isThinking.value = true
            val res = gemini.analyzeCameraFrame(base64Jpeg, prompt, _selectedLanguage.value)
            _isThinking.value = false
            _visionResult.value = res.getOrElse { it.message ?: "Vision analysis failed." }
        }
    }

    fun addMemory(category: String, title: String, content: String) {
        viewModelScope.launch {
            val res = memoryRepo.saveApprovedMemory(category, title, content)
            if (res.isFailure) {
                _statusMessage.value = res.exceptionOrNull()?.message
            }
        }
    }

    fun deleteMemory(item: com.junaid.ai.data.local.MemoryEntity) {
        viewModelScope.launch { memoryRepo.deleteMemory(item) }
    }

    fun addReminder(title: String, delayMinutes: Long) {
        viewModelScope.launch {
            val triggerAt = System.currentTimeMillis() + delayMinutes * 60_000L
            val id = db.reminderDao().insert(ReminderEntity(title = title, triggerAtMillis = triggerAt))
            deviceActions.scheduleReminderAlarm(id, title, triggerAt)
        }
    }

    fun toggleReminder(item: ReminderEntity) {
        viewModelScope.launch { db.reminderDao().update(item.copy(completed = !item.completed)) }
    }

    fun addProductivity(kind: String, title: String) {
        viewModelScope.launch { db.productivityDao().insert(ProductivityEntity(kind = kind, title = title)) }
    }

    fun toggleProductivity(item: ProductivityEntity) {
        viewModelScope.launch { db.productivityDao().update(item.copy(done = !item.done)) }
    }

    fun executePlan() {
        viewModelScope.launch { planner.executeCurrentPlan() }
    }

    override fun onCleared() {
        super.onCleared()
        voiceLoopAllowed = false
        elevenLabsClient.stopSession()
        voiceEngine.release()
    }

    companion object {
        const val ERROR_TAG = "error"
    }
}
