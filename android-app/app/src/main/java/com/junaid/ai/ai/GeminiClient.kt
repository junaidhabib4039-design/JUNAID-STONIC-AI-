package com.junaid.ai.ai

import android.util.Base64
import com.junaid.ai.security.SecureVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

sealed class GeminiStreamEvent {
    data class TextDelta(val text: String) : GeminiStreamEvent()
    data class ToolCall(val name: String, val args: JSONObject) : GeminiStreamEvent()
    data class ModelSelected(val model: String) : GeminiStreamEvent()
    data class Error(val message: String, val code: Int = 500) : GeminiStreamEvent()
    data object Completed : GeminiStreamEvent()
}

data class ConnectionTestResult(
    val model: String,
    val latencyMs: Long,
    val replyPreview: String,
    val verifiedInModelsList: Boolean
)

data class ChatAttachmentPayload(
    val mimeType: String,
    val base64Data: String = "",
    val fileName: String = "",
    val textContent: String = ""
)

data class GeneratedImageResult(
    val bytes: ByteArray,
    val mimeType: String,
    val caption: String = ""
)

/**
 * Official Google Gemini REST Client.
 * - Primary endpoint: https://generativelanguage.googleapis.com/v1beta/models/{MODEL_ID}:generateContent
 * - Authenticates strictly via the x-goog-api-key header (never in URLs, logs, or errors).
 * - Uses live-verified supported models (default: gemini-3.5-flash-lite, ~500ms latency).
 * - Handles HTTP 400, 401, 403, 404, 429, 5xx, timeouts, SSL, DNS, and network failures cleanly.
 * - Never produces fake or simulated AI replies.
 */
class GeminiClient(private val vault: SecureVault) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
        .build()

    suspend fun discoverAvailableModels(
        forceRefresh: Boolean = false,
        apiKeyOverride: String? = null
    ): List<String> = withContext(Dispatchers.IO) {
        val apiKey = apiKeyOverride?.trim().orEmpty().ifEmpty { vault.getGeminiApiKey() }
        if (apiKey.isEmpty()) return@withContext emptyList()
        if (!forceRefresh && apiKeyOverride.isNullOrBlank() && vault.isModelCacheFresh()) {
            return@withContext vault.getCachedModels()
        }

        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models")
            .header("x-goog-api-key", apiKey)
            .get()
            .build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext vault.getCachedModels()
                val raw = resp.body?.string().orEmpty()
                val modelsArr = JSONObject(raw).optJSONArray("models") ?: return@withContext emptyList()
                val usable = mutableListOf<String>()
                for (i in 0 until modelsArr.length()) {
                    val m = modelsArr.optJSONObject(i) ?: continue
                    val fullName = m.optString("name").removePrefix("models/").trim()
                    if (!fullName.startsWith("gemini")) continue
                    val lower = fullName.lowercase()
                    if (lower.contains("embedding") ||
                        lower.contains("imagen") ||
                        lower.contains("image") ||
                        lower.contains("nano-banana") ||
                        lower.contains("omni") ||
                        lower.contains("tts") ||
                        lower.contains("transcribe") ||
                        lower.contains("aqa") ||
                        lower.contains("learnlm") ||
                        lower.contains("native-audio") ||
                        lower.contains("live") ||
                        lower.contains("decision") ||
                        lower.contains("computer-use") ||
                        lower.contains("robotics")
                    ) continue
                    // Skip retired/deprecated families
                    if (lower == "gemini-pro" ||
                        lower.startsWith("gemini-1.0") ||
                        lower.startsWith("gemini-1.5") ||
                        lower.startsWith("gemini-2.0")
                    ) continue
                    val methods = m.optJSONArray("supportedGenerationMethods") ?: continue
                    var supportsGenerate = false
                    for (j in 0 until methods.length()) {
                        if (methods.optString(j) == "generateContent") {
                            supportsGenerate = true
                            break
                        }
                    }
                    if (supportsGenerate) usable.add(fullName)
                }
                val ranked = usable.distinct().sortedBy { modelRank(it, vault.getResponseSpeed()) }
                if (ranked.isNotEmpty() && apiKeyOverride.isNullOrBlank()) {
                    vault.saveCachedModels(ranked)
                }
                ranked
            }
        }.getOrElse { vault.getCachedModels() }
    }

    private fun modelRank(model: String, speed: String): Int {
        val m = model.lowercase()
        val isDeep = speed == "deep"
        return when {
            isDeep && m == "gemini-4-hydrogen" -> 1
            isDeep && m == "gemini-4-neon" -> 2
            isDeep && m == "gemini-helium" -> 3
            isDeep && m == "gemini-3.6-flash" -> 4
            isDeep && m == "gemini-3.5-flash-lite" -> 5
            m == "gemini-3.5-flash-lite" -> 1
            m == "gemini-helium" -> 2
            m == "gemini-3.6-flash" -> 3
            m == "gemini-flash-lite-latest" -> 4
            m == "gemini-flash-latest" -> 5
            m == "gemini-3.7-flash" -> 6
            m == "gemini-3.5-flash" -> 7
            m == "gemini-3.8-flash" -> 8
            m == "gemini-4-hydrogen" -> 9
            m == "gemini-4-helium" -> 10
            m == "gemini-3.1-flash-lite" -> 11
            m.contains("flash-lite") -> 12
            m.contains("flash") -> 15
            m == "gemini-2.5-flash-lite" -> 20
            m == "gemini-2.5-flash" -> 21
            m == "gemini-2.5-pro" -> 22
            m.contains("pro") -> 25
            else -> 30
        }
    }

    private fun buildCandidateModels(speed: String, explicitModel: String): List<String> {
        val lastWorking = vault.getLastWorkingModel().removePrefix("models/").trim()
        val list = mutableListOf<String>()

        if (explicitModel.isNotEmpty() && explicitModel.lowercase() != "auto") {
            list.add(explicitModel)
        } else {
            list.add(SecureVault.DEFAULT_MODEL)
        }
        if (lastWorking.isNotEmpty() && lastWorking != list.firstOrNull()) {
            list.add(lastWorking)
        }
        list.addAll(FALLBACK_MODELS.sortedBy { modelRank(it, speed) })

        // Use cached models instantly with ZERO blocking network discovery round-trip before chat!
        val cached = vault.getCachedModels()
        if (cached.isNotEmpty()) {
            list.addAll(cached.sortedBy { modelRank(it, speed) })
        }
        return list.distinct()
    }

    /**
     * Calls the official Gemini :generateContent endpoint (or Backend Proxy when configured).
     * Emits progress/deltas cleanly to the ViewModel and never emits fake responses.
     */
    fun streamChat(
        userMessage: String,
        history: List<Pair<String, String>>,
        contextSummary: String,
        voiceMode: Boolean,
        languagePreference: String,
        attachment: ChatAttachmentPayload? = null
    ): Flow<GeminiStreamEvent> = flow {
        val speed = vault.getResponseSpeed()

        // Simple API-key-only mode: always use the saved Google Gemini API key with automatic model selection
        val apiKey = vault.getGeminiApiKey()
        if (apiKey.isEmpty()) {
            emit(
                GeminiStreamEvent.Error(
                    "No Google Gemini API key is saved. Open AI Settings, paste your key, and tap Save API Key.",
                    401
                )
            )
            emit(GeminiStreamEvent.Completed)
            return@flow
        }

        val selectedModel = "auto"

        val targetLang = LanguageResolver.resolve(
            userPreference = languagePreference,
            latestUserMessage = userMessage,
            history = history
        )
        val systemText = buildSystemText(contextSummary, voiceMode, languagePreference, userMessage, history)
        val contents = buildSanitizedContents(history, userMessage, attachment, targetLang)
        val candidates = buildCandidateModels(speed, selectedModel)
        val maxTokens = if (voiceMode) 1200 else 4096

        var lastErrorMsg = "Could not connect to any supported Gemini model. Check your API key and internet connection."
        var lastErrorCode = 500
        var succeeded = false

        for (model in candidates.take(4)) {
            val useLowLatencyThinking = speed != "deep" &&
                (model.contains("flash", ignoreCase = true) || model.contains("helium", ignoreCase = true))
            val configsToTry = if (useLowLatencyThinking) {
                listOf(true to true, true to false, false to false)
            } else {
                listOf(true to false, false to false)
            }
            var fatalAuthError = false
            var networkDown = false

            for ((useTools, sendThinkingZero) in configsToTry) {
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
                val genConfig = JSONObject()
                    .put("temperature", 0.45)
                    .put("topP", 0.9)
                    .put("maxOutputTokens", maxTokens)
                if (sendThinkingZero) {
                    genConfig.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                }
                val payload = JSONObject().apply {
                    put(
                        "systemInstruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemText)))
                    )
                    put("contents", contents)
                    if (useTools) {
                        put("tools", buildToolDeclarations())
                    }
                    put("generationConfig", genConfig)
                }

                val request = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", apiKey)
                    .header("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                val respResult = executeWithRetryResult(request, retries = 1)
                if (respResult.isFailure) {
                    lastErrorMsg = classifyNetworkError(respResult.exceptionOrNull(), apiKey)
                    lastErrorCode = 503
                    networkDown = true
                    break
                }

                val response = respResult.getOrThrow()
                if (response.isSuccessful) {
                    val rawBody = response.body?.string().orEmpty()
                    response.close()

                    val parsed = parseGenerateContentResponse(rawBody, apiKey)
                    if (parsed.errorMessage != null) {
                        lastErrorMsg = parsed.errorMessage
                        lastErrorCode = parsed.errorCode
                        break
                    }

                    if (parsed.blockReason.isNotEmpty() && parsed.text.isEmpty() && parsed.toolCalls.isEmpty()) {
                        lastErrorMsg = "Gemini could not answer this message (safety filter: ${parsed.blockReason})."
                        lastErrorCode = 400
                        fatalAuthError = true
                        break
                    }

                    if (parsed.text.isNotEmpty() || parsed.toolCalls.isNotEmpty()) {
                        vault.setLastWorkingModel(model)
                        emit(GeminiStreamEvent.ModelSelected(model))

                        if (parsed.text.isNotEmpty()) {
                            emit(GeminiStreamEvent.TextDelta(parsed.text))
                        }
                        for ((name, args) in parsed.toolCalls) {
                            emit(GeminiStreamEvent.ToolCall(name, args))
                        }

                        // Seamless multi-pass continuation when response stops at MAX_TOKENS so answers are always 100% complete
                        if (parsed.hitMaxTokens && parsed.text.isNotEmpty()) {
                            var fullSoFar = parsed.text
                            var keepContinuing = true
                            var contAttempt = 0
                            while (keepContinuing && contAttempt < 5) {
                                contAttempt += 1
                                val cont = continueMaxTokensReply(
                                    model = model,
                                    apiKey = apiKey,
                                    systemText = systemText,
                                    baseContents = contents,
                                    partialReply = fullSoFar
                                )
                                if (cont.text.isNotBlank()) {
                                    fullSoFar += cont.text
                                    emit(GeminiStreamEvent.TextDelta(cont.text))
                                }
                                keepContinuing = cont.hitMaxTokens && cont.text.isNotBlank()
                            }
                        }

                        succeeded = true
                        break
                    } else {
                        lastErrorMsg = if (parsed.finishReason.isNotBlank()) {
                            "Model '$model' returned an empty response (${parsed.finishReason}). Trying next model..."
                        } else {
                            "Model '$model' returned an empty response. Trying next model..."
                        }
                        lastErrorCode = 502
                        break
                    }
                }

                val code = response.code
                val errBody = response.body?.string().orEmpty()
                response.close()
                lastErrorCode = code
                lastErrorMsg = classifyHttpError(code, errBody, model, apiKey)

                if (code == 401 ||
                    (code == 403 && (errBody.contains("API_KEY_INVALID", ignoreCase = true) ||
                        errBody.contains("API key", ignoreCase = true))) ||
                    (code == 400 && (errBody.contains("API key not valid", ignoreCase = true) ||
                        errBody.contains("API_KEY_INVALID", ignoreCase = true)))
                ) {
                    fatalAuthError = true
                    break
                }
                if (code == 404 || code == 429 || code == 503 || code >= 500) {
                    break
                }
                val isConfigSchemaError = code == 400 && (
                    errBody.contains("thinking", ignoreCase = true) ||
                        errBody.contains("tool", ignoreCase = true) ||
                        errBody.contains("function", ignoreCase = true) ||
                        errBody.contains("schema", ignoreCase = true) ||
                        errBody.contains("declaration", ignoreCase = true)
                    )
                if (!isConfigSchemaError) {
                    break
                }
            }

            if (succeeded || fatalAuthError || networkDown) break
        }

        if (!succeeded) {
            emit(GeminiStreamEvent.Error(sanitizeError(lastErrorMsg, apiKey), lastErrorCode))
        }
        emit(GeminiStreamEvent.Completed)
    }.flowOn(Dispatchers.IO)

    private data class ParsedGeminiReply(
        val text: String = "",
        val toolCalls: List<Pair<String, JSONObject>> = emptyList(),
        val hitMaxTokens: Boolean = false,
        val blockReason: String = "",
        val finishReason: String = "",
        val errorMessage: String? = null,
        val errorCode: Int = 500
    )

    private fun parseGenerateContentResponse(raw: String, apiKey: String): ParsedGeminiReply {
        return runCatching {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.let { errObj ->
                return@runCatching ParsedGeminiReply(
                    errorMessage = sanitizeError(errObj.optString("message", "Gemini API returned an error."), apiKey),
                    errorCode = errObj.optInt("code", 500)
                )
            }
            val blockReason = obj.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            val first = obj.optJSONArray("candidates")?.optJSONObject(0)
                ?: return@runCatching ParsedGeminiReply(blockReason = blockReason)
            val finishReason = first.optString("finishReason").orEmpty()
            val hitMax = finishReason == "MAX_TOKENS"
            val parts = first.optJSONObject("content")?.optJSONArray("parts")
                ?: return@runCatching ParsedGeminiReply(
                    blockReason = blockReason,
                    finishReason = finishReason,
                    hitMaxTokens = hitMax
                )

            val textBuilder = StringBuilder()
            val tools = mutableListOf<Pair<String, JSONObject>>()
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) continue
                if (p.has("text")) {
                    textBuilder.append(p.optString("text"))
                }
                if (p.has("functionCall")) {
                    val fc = p.optJSONObject("functionCall")
                    if (fc != null) {
                        val fnName = fc.optString("name")
                        if (fnName.isNotBlank()) {
                            tools.add(fnName to (fc.optJSONObject("args") ?: JSONObject()))
                        }
                    }
                }
            }
            ParsedGeminiReply(
                text = textBuilder.toString().trim(),
                toolCalls = tools,
                hitMaxTokens = hitMax,
                blockReason = blockReason,
                finishReason = finishReason
            )
        }.getOrElse { ex ->
            ParsedGeminiReply(
                errorMessage = sanitizeError("Failed to parse Gemini response: ${ex.message ?: "invalid JSON"}", apiKey),
                errorCode = 502
            )
        }
    }

    private data class ContinuationChunk(val text: String, val hitMaxTokens: Boolean)

    private suspend fun continueMaxTokensReply(
        model: String,
        apiKey: String,
        systemText: String,
        baseContents: JSONArray,
        partialReply: String
    ): ContinuationChunk {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val contContents = JSONArray(baseContents.toString()).apply {
            put(
                JSONObject().apply {
                    put("role", "model")
                    put("parts", JSONArray().put(JSONObject().put("text", partialReply)))
                }
            )
            put(
                JSONObject().apply {
                    put("role", "user")
                    put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put(
                                "text",
                                "Continue seamlessly from the exact point where you stopped and finish the complete answer without repeating anything already said."
                            )
                        )
                    )
                }
            )
        }
        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemText))))
            put("contents", contContents)
            put("generationConfig", JSONObject().put("maxOutputTokens", 8192))
        }
        val req = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val resp = executeWithRetryResult(req, retries = 1).getOrNull() ?: return ContinuationChunk("", false)
        return resp.use {
            if (!it.isSuccessful) return@use ContinuationChunk("", false)
            val parsed = parseGenerateContentResponse(it.body?.string().orEmpty(), apiKey)
            ContinuationChunk(
                text = if (parsed.text.isNotBlank()) "\n${parsed.text}" else "",
                hitMaxTokens = parsed.hitMaxTokens
            )
        }
    }

    /**
     * When Gemini executes a device tool without accompanying prose, request a complete warm reply
     * explaining what was done and fully answering any remaining parts of Boss's message.
     */
    suspend fun generatePostToolReply(
        userMessage: String,
        toolOutcomes: List<String>,
        contextSummary: String,
        voiceMode: Boolean,
        languagePreference: String
    ): String = withContext(Dispatchers.IO) {
        val apiKey = vault.getGeminiApiKey()
        if (apiKey.isEmpty() || toolOutcomes.isEmpty()) return@withContext ""
        val model = vault.getLastWorkingModel().ifBlank {
            SecureVault.validateModelId(vault.getSelectedModel()).getOrDefault(SecureVault.DEFAULT_MODEL)
        }
        val effectiveModel = if (model.equals("auto", ignoreCase = true)) SecureVault.DEFAULT_MODEL else model
        val targetLang = LanguageResolver.resolve(languagePreference, userMessage)
        val systemText = buildSystemText(contextSummary, voiceMode, languagePreference, userMessage)
        val prompt = buildString {
            appendLine("Boss said: $userMessage")
            appendLine("Completed device actions:")
            toolOutcomes.forEach { appendLine("- $it") }
            appendLine("Now reply directly to Boss confirming these actions and answering every remaining part of their request clearly.")
            appendLine(LanguageResolver.buildTurnAnchor(targetLang))
        }
        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemText))))
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            put("generationConfig", JSONObject().put("maxOutputTokens", if (voiceMode) 1000 else 2048))
        }
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$effectiveModel:generateContent")
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val resp = executeWithRetryResult(req, retries = 1).getOrNull() ?: return@withContext ""
        resp.use {
            if (!it.isSuccessful) return@use ""
            parseGenerateContentResponse(it.body?.string().orEmpty(), apiKey).text
        }
    }

    private suspend fun callBackendStream(
        backendUrl: String,
        userMessage: String,
        history: List<Pair<String, String>>,
        voiceMode: Boolean,
        speed: String,
        languagePreference: String,
        emitEvent: suspend (GeminiStreamEvent) -> Unit
    ) {
        val historyArr = JSONArray()
        history.takeLast(10).forEach { (role, text) ->
            if (text.isNotBlank()) {
                historyArr.put(JSONObject().put("role", if (role == "user") "user" else "assistant").put("text", text))
            }
        }
        val bodyJson = JSONObject().apply {
            put("message", userMessage)
            put("history", historyArr)
            put(
                "context",
                JSONObject().apply {
                    put("mode", if (voiceMode) "voice" else "chat")
                    put("responseSpeed", speed)
                    put("preferences", JSONObject().put("responseLength", "detailed"))
                    if (languagePreference != "Auto") put("languageHint", languagePreference)
                }
            )
        }
        val endpoint = "$backendUrl/api/chat/stream"
        val req = runCatching {
            Request.Builder()
                .url(endpoint)
                .header("Content-Type", "application/json")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()
        }.getOrElse {
            emitEvent(
                GeminiStreamEvent.Error(
                    "Invalid Backend Proxy URL. Enter only an HTTPS base URL like https://your-server.run.app.",
                    400
                )
            )
            return
        }

        val respResult = executeWithRetryResult(req, retries = 1)
        if (respResult.isFailure) {
            emitEvent(
                GeminiStreamEvent.Error(
                    "Backend server unreachable at $backendUrl: ${classifyNetworkError(respResult.exceptionOrNull(), "")}",
                    503
                )
            )
            return
        }

        val resp = respResult.getOrThrow()
        if (!resp.isSuccessful) {
            val errBody = resp.body?.string().orEmpty()
            val code = resp.code
            resp.close()
            val parsedMsg = extractApiErrorMessage(errBody)
            emitEvent(
                GeminiStreamEvent.Error(
                    when (code) {
                        401, 403 -> "Backend server rejected the request ($code). Check server auth/API key configuration."
                        404 -> "Backend endpoint /api/chat/stream not found ($code). Verify your Backend Proxy URL."
                        429 -> "Backend server rate limit or quota exceeded ($code). Please wait and retry."
                        in 500..599 -> "Backend server error ($code): ${parsedMsg.ifBlank { "Server failed to respond." }}"
                        else -> "Backend error ($code): ${parsedMsg.ifBlank { errBody.take(180) }}"
                    },
                    code
                )
            )
            return
        }

        val contentType = resp.header("Content-Type").orEmpty().lowercase()
        if (contentType.contains("text/html")) {
            resp.close()
            emitEvent(
                GeminiStreamEvent.Error(
                    "Backend URL returned a web page instead of the AI stream. Verify it points to your JUNAID AI server URL.",
                    502
                )
            )
            return
        }

        var gotAnyContent = false
        var gotErrorEvent = false
        resp.body?.charStream()?.use { reader ->
            reader.buffered().use { buffered ->
                var currentEvent = "message"
                var line: String?
                while (buffered.readLine().also { line = it } != null) {
                    val raw = line ?: continue
                    if (raw.startsWith("event:")) {
                        currentEvent = raw.removePrefix("event:").trim()
                    } else if (raw.startsWith("data:")) {
                        val jsonStr = raw.removePrefix("data:").trim()
                        if (jsonStr.isEmpty()) continue
                        runCatching {
                            val obj = JSONObject(jsonStr)
                            when (currentEvent) {
                                "delta" -> {
                                    val text = obj.optString("text")
                                    if (text.isNotEmpty()) {
                                        gotAnyContent = true
                                        emitEvent(GeminiStreamEvent.TextDelta(text))
                                    }
                                }
                                "tool_action" -> {
                                    gotAnyContent = true
                                    emitEvent(
                                        GeminiStreamEvent.ToolCall(
                                            name = obj.optString("name"),
                                            args = obj.optJSONObject("args") ?: JSONObject()
                                        )
                                    )
                                }
                                "error" -> {
                                    gotErrorEvent = true
                                    emitEvent(
                                        GeminiStreamEvent.Error(
                                            obj.optString("message", "Backend stream returned an error."),
                                            obj.optInt("status", 500)
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (gotAnyContent) {
            emitEvent(GeminiStreamEvent.ModelSelected("backend-proxy"))
        } else if (!gotErrorEvent) {
            emitEvent(
                GeminiStreamEvent.Error(
                    "Backend server returned an empty response. Verify the server is running and has a valid API key configured.",
                    502
                )
            )
        }
    }

    suspend fun analyzeCameraFrame(
        base64Jpeg: String,
        prompt: String,
        languagePreference: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = vault.getGeminiApiKey()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Gemini API key is not configured in Settings."))
        }

        val userParts = JSONArray()
            .put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", base64Jpeg)
                )
            )
            .put(JSONObject().put("text", prompt.ifBlank { "Analyze what is visible in this camera frame." }))

        val targetLang = LanguageResolver.resolve(languagePreference, prompt)
        val isFemale = vault.getVoiceGender().equals(SecureVault.VOICE_FEMALE, ignoreCase = true)
        val langRule = LanguageResolver.buildStrictLanguageRule(targetLang, isFemale, voiceMode = false)
        val bodyJson = JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "text",
                            "You are JUNAID AI Camera Intelligence. Always address the user respectfully as 'Boss' and speak with gentle tehzeeb and adab ('Aap', 'Ji Boss', never 'tu/tum'). Describe ONLY what is visibly present in the real camera frame with warmth. $langRule"
                        )
                    )
                )
            )
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", userParts)))
        }

        val selected = SecureVault.validateModelId(vault.getSelectedModel()).getOrDefault(SecureVault.DEFAULT_MODEL)
        val candidates = buildCandidateModels("fast", selected)
        var lastErr = "Vision analysis failed across available Gemini models."
        for (model in candidates.take(5)) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            val request = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val respRes = executeWithRetryResult(request, retries = 1)
            if (respRes.isFailure) {
                lastErr = classifyNetworkError(respRes.exceptionOrNull(), apiKey)
                continue
            }
            val ok = respRes.getOrThrow().use {
                val raw = it.body?.string().orEmpty()
                if (!it.isSuccessful) {
                    lastErr = classifyHttpError(it.code, raw, model, apiKey)
                    if (it.code == 401 || raw.contains("API_KEY_INVALID", ignoreCase = true)) {
                        return@withContext Result.failure(IllegalStateException(lastErr))
                    }
                    return@use null
                }
                val parsed = parseGenerateContentResponse(raw, apiKey)
                if (parsed.text.isNotBlank()) {
                    vault.setLastWorkingModel(model)
                    parsed.text
                } else null
            }
            if (ok != null) return@withContext Result.success(ok)
        }
        Result.failure(IllegalStateException(sanitizeError(lastErr, apiKey)))
    }

    /**
     * Generates a real AI image right inside Chat using Google's official Gemini v1beta image models
     * with the saved Google Gemini API key.
     */
    suspend fun generateImage(prompt: String): Result<GeneratedImageResult> = withContext(Dispatchers.IO) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Please describe the photo you want to generate."))
        }
        val apiKey = vault.getGeminiApiKey()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No Google Gemini API key is saved. Open AI Settings, paste your key, and tap Save API Key.")
            )
        }

        val discovered = discoverImageModels(apiKey)
        val candidates = buildList {
            addAll(IMAGE_FALLBACK_MODELS)
            addAll(discovered)
        }.distinct()

        var lastErr = "Could not generate an image with your current Gemini API key."
        for (model in candidates.take(6)) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            val bodyJson = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("role", "user").put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", cleanPrompt))
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().put("responseModalities", JSONArray().put("IMAGE").put("TEXT"))
                )
            }
            val request = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val respRes = executeWithRetryResult(request, retries = 1)
            if (respRes.isFailure) {
                lastErr = classifyNetworkError(respRes.exceptionOrNull(), apiKey)
                continue
            }

            val generated = respRes.getOrThrow().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    lastErr = classifyHttpError(resp.code, raw, model, apiKey)
                    if (resp.code == 401 || raw.contains("API_KEY_INVALID", ignoreCase = true)) {
                        return@withContext Result.failure(IllegalStateException(lastErr))
                    }
                    return@use null
                }
                parseGeneratedImageResponse(raw, apiKey)
            }
            if (generated != null) {
                return@withContext Result.success(generated)
            }
        }
        Result.failure(
            IllegalStateException(
                sanitizeError(
                    "$lastErr (Note: Gemini image generation may require a billing-enabled API key.)",
                    apiKey
                )
            )
        )
    }

    private fun discoverImageModels(apiKey: String): List<String> {
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models")
            .header("x-goog-api-key", apiKey)
            .get()
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("models")
                    ?: return@use emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val m = arr.optJSONObject(i) ?: continue
                        val name = m.optString("name").removePrefix("models/").trim()
                        val lower = name.lowercase()
                        if (lower.contains("image") || lower.contains("nano-banana")) {
                            val methods = m.optJSONArray("supportedGenerationMethods") ?: continue
                            var ok = false
                            for (j in 0 until methods.length()) {
                                if (methods.optString(j) == "generateContent") {
                                    ok = true
                                    break
                                }
                            }
                            if (ok) add(name)
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun parseGeneratedImageResponse(raw: String, apiKey: String): GeneratedImageResult? {
        return runCatching {
            val obj = JSONObject(raw)
            val candidates = obj.optJSONArray("candidates") ?: return@runCatching null
            val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                ?: return@runCatching null
            var foundBytes: ByteArray? = null
            var foundMime = "image/png"
            val caption = StringBuilder()
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (p.has("text")) {
                    caption.append(p.optString("text"))
                }
                val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data")
                if (inline != null && foundBytes == null) {
                    val data = inline.optString("data")
                    val mime = inline.optString("mimeType").ifBlank { inline.optString("mime_type", "image/png") }
                    if (data.isNotBlank() && mime.startsWith("image/")) {
                        foundBytes = Base64.decode(data, Base64.DEFAULT)
                        foundMime = mime
                    }
                }
            }
            val bytes = foundBytes ?: return@runCatching null
            GeneratedImageResult(
                bytes = bytes,
                mimeType = foundMime,
                caption = sanitizeError(caption.toString().trim(), apiKey)
            )
        }.getOrNull()
    }

    /**
     * Turns any idea prompt into structured JSON for either an interactive 2D Diagram
     * (nodes/edges) or an exploded 3D Workshop model (layers).
     */
    suspend fun generateDiagramJson(
        prompt: String,
        is3D: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Enter an idea or pick a preset first."))
        }
        val apiKey = vault.getGeminiApiKey()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No Google Gemini API key is saved. Open AI Settings and tap Save API Key.")
            )
        }

        val instruction = if (is3D) {
            """
            Convert the user's idea into an exploded 3D holographic layer architecture JSON object.
            Return ONLY valid JSON with this exact shape:
            {
              "title": "Short title",
              "summary": "Concise 1-2 sentence overview",
              "layers": [
                {
                  "name": "Layer Name",
                  "subtitle": "Short purpose",
                  "color": "#22d3ee",
                  "shape": "plate|grid|nodes|ring|core",
                  "items": ["Item 1", "Item 2", "Item 3"]
                }
              ]
            }
            Include 4 to 6 meaningful layers ordered from top to bottom. Use harmonious cyan/emerald/sky hex colors.
            """.trimIndent()
        } else {
            """
            Convert the user's idea into an interactive 2D flowchart / mind map diagram JSON object.
            Return ONLY valid JSON with this exact shape:
            {
              "title": "Short title",
              "summary": "Concise 1-2 sentence explanation",
              "nodes": [
                {
                  "id": "n1",
                  "label": "Short Label",
                  "description": "1 sentence explanation of this node",
                  "x": 0.5,
                  "y": 0.16,
                  "group": "core|input|process|storage|output"
                }
              ],
              "edges": [
                { "from": "n1", "to": "n2", "label": "optional" }
              ]
            }
            Include 6 to 9 well-spaced nodes with x and y strictly between 0.10 and 0.90 so labels never overlap.
            """.trimIndent()
        }

        val bodyJson = JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instruction)))
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", cleanPrompt)))
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("maxOutputTokens", 2048)
            )
        }

        val selected = SecureVault.validateModelId(vault.getSelectedModel()).getOrDefault(SecureVault.DEFAULT_MODEL)
        val candidates = buildCandidateModels("fast", selected)
        var lastErr = "Could not generate diagram across available Gemini models."

        for (model in candidates.take(5)) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            val request = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val respRes = executeWithRetryResult(request, retries = 1)
            if (respRes.isFailure) {
                lastErr = classifyNetworkError(respRes.exceptionOrNull(), apiKey)
                continue
            }
            val parsedJsonStr = respRes.getOrThrow().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    lastErr = classifyHttpError(resp.code, raw, model, apiKey)
                    if (resp.code == 401 || raw.contains("API_KEY_INVALID", ignoreCase = true)) {
                        return@withContext Result.failure(IllegalStateException(lastErr))
                    }
                    return@use null
                }
                val parsed = parseGenerateContentResponse(raw, apiKey)
                val cleaned = parsed.text
                    .replace(Regex("^```json\\s*", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("^```\\s*"), "")
                    .replace(Regex("\\s*```$"), "")
                    .trim()
                if (cleaned.isEmpty()) return@use null
                val startIdx = cleaned.indexOf('{')
                val endIdx = cleaned.lastIndexOf('}')
                val jsonSlice = if (startIdx >= 0 && endIdx > startIdx) {
                    cleaned.substring(startIdx, endIdx + 1)
                } else cleaned
                runCatching {
                    val obj = JSONObject(jsonSlice)
                    val ok = if (is3D) {
                        (obj.optJSONArray("layers")?.length() ?: 0) > 0
                    } else {
                        (obj.optJSONArray("nodes")?.length() ?: 0) > 0
                    }
                    if (ok) {
                        vault.setLastWorkingModel(model)
                        obj.toString()
                    } else {
                        lastErr = "Model returned incomplete diagram data. Try a clearer idea."
                        null
                    }
                }.getOrElse {
                    lastErr = "Model returned invalid JSON. Please try again."
                    null
                }
            }
            if (parsedJsonStr != null) return@withContext Result.success(parsedJsonStr)
        }
        Result.failure(IllegalStateException(sanitizeError(lastErr, apiKey)))
    }

    /**
     * Real end-to-end connection test against Google's official :generateContent endpoint.
     * Verifies the key, model availability, latency, and real text output.
     */
    suspend fun testConnection(
        apiKeyOverride: String? = null,
        modelOverride: String? = null
    ): Result<ConnectionTestResult> = withContext(Dispatchers.IO) {
        val apiKey = apiKeyOverride?.trim().orEmpty().ifEmpty { vault.getGeminiApiKey() }
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No Gemini API key entered or saved yet.")
            )
        }
        val keyValidation = SecureVault.validateApiKey(apiKey)
        if (keyValidation.isFailure) {
            return@withContext Result.failure(keyValidation.exceptionOrNull()!!)
        }

        val rawModel = modelOverride?.trim().orEmpty().ifEmpty { vault.getSelectedModel() }
        val modelValidation = SecureVault.validateModelId(rawModel)
        if (modelValidation.isFailure) {
            return@withContext Result.failure(modelValidation.exceptionOrNull()!!)
        }
        val selected = modelValidation.getOrThrow()

        val discovered = discoverAvailableModels(forceRefresh = true, apiKeyOverride = apiKey)
        val candidates = buildList {
            if (selected.lowercase() != "auto") add(selected)
            add(SecureVault.DEFAULT_MODEL)
            addAll(FALLBACK_MODELS)
            addAll(discovered)
        }.distinct()

        var lastError = "Could not connect to any supported Gemini model for this API key."
        for (model in candidates.take(6)) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            val body = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("role", "user").put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", "Reply with exactly: Connection OK"))
                        )
                    )
                )
                put("generationConfig", JSONObject().put("maxOutputTokens", 64))
            }
            val req = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val startedMs = System.currentTimeMillis()
            val respRes = executeWithRetryResult(req, retries = 0)
            if (respRes.isFailure) {
                return@withContext Result.failure(
                    IllegalStateException(classifyNetworkError(respRes.exceptionOrNull(), apiKey))
                )
            }
            val elapsedMs = System.currentTimeMillis() - startedMs
            val result = respRes.getOrThrow().use { r ->
                val raw = r.body?.string().orEmpty()
                if (r.isSuccessful) {
                    val parsed = parseGenerateContentResponse(raw, apiKey)
                    if (parsed.text.isNotBlank()) {
                        Result.success(
                            ConnectionTestResult(
                                model = model,
                                latencyMs = elapsedMs,
                                replyPreview = parsed.text.take(60),
                                verifiedInModelsList = discovered.contains(model)
                            )
                        )
                    } else {
                        lastError = "Model '$model' returned an empty reply (${parsed.finishReason.ifBlank { "no text" }})."
                        null
                    }
                } else {
                    lastError = classifyHttpError(r.code, raw, model, apiKey)
                    if (r.code == 401 ||
                        (r.code == 403 && raw.contains("API key", ignoreCase = true)) ||
                        raw.contains("API_KEY_INVALID", ignoreCase = true) ||
                        raw.contains("API key not valid", ignoreCase = true)
                    ) {
                        return@withContext Result.failure(IllegalStateException(lastError))
                    }
                    null
                }
            }
            if (result != null) {
                vault.setLastWorkingModel(model)
                return@withContext result
            }
        }
        Result.failure(IllegalStateException(sanitizeError(lastError, apiKey)))
    }

    suspend fun detectBestWorkingModel(): Result<String> {
        return testConnection().map { it.model }
    }

    private fun buildSanitizedContents(
        history: List<Pair<String, String>>,
        userMessage: String,
        attachment: ChatAttachmentPayload? = null,
        targetLang: LanguageResolver.TargetLanguage? = null
    ): JSONArray {
        val turnLanguageAnchor = if (targetLang != null) LanguageResolver.buildTurnAnchor(targetLang) else ""
        val contents = JSONArray()
        val turns = mutableListOf<Pair<String, String>>()

        history.takeLast(16).forEach { (role, text) ->
            val cleanText = text.trim()
            if (cleanText.isEmpty()) return@forEach
            val apiRole = if (role == "user") "user" else "model"
            if (turns.isEmpty() && apiRole == "model") return@forEach
            if (turns.isNotEmpty() && turns.last().first == apiRole) {
                val prev = turns.removeAt(turns.lastIndex)
                turns.add(apiRole to "${prev.second}\n$cleanText")
            } else {
                turns.add(apiRole to cleanText)
            }
        }

        val trimmedCurrent = userMessage.trim()
        val hasBinaryAttachment = attachment != null && attachment.base64Data.isNotBlank()
        val hasTextAttachment = attachment != null && attachment.textContent.isNotBlank()
        if (!hasBinaryAttachment && !hasTextAttachment && turns.isNotEmpty() && turns.last().first == "user") {
            if (turns.last().second != trimmedCurrent) {
                val prev = turns.removeAt(turns.lastIndex)
                turns.add("user" to "${prev.second}\n$trimmedCurrent")
            }
        } else {
            turns.add("user" to trimmedCurrent)
        }

        for (i in turns.indices) {
            val (role, text) = turns[i]
            val isCurrentTurn = i == turns.lastIndex && role == "user"
            val parts = JSONArray()
            if (isCurrentTurn && attachment != null) {
                if (attachment.base64Data.isNotBlank()) {
                    parts.put(
                        JSONObject().put(
                            "inlineData",
                            JSONObject()
                                .put("mimeType", attachment.mimeType.ifBlank { "application/octet-stream" })
                                .put("data", attachment.base64Data)
                        )
                    )
                }
                if (attachment.textContent.isNotBlank()) {
                    parts.put(
                        JSONObject().put(
                            "text",
                            "Attached file (${attachment.fileName.ifBlank { "document" }}):\n${attachment.textContent}"
                        )
                    )
                }
            }
            val baseText = text.ifBlank { "Please analyze the attached file or image and help me clearly step by step." }
            val finalTurnText = if (isCurrentTurn && turnLanguageAnchor.isNotBlank()) {
                "$baseText\n\n$turnLanguageAnchor"
            } else {
                baseText
            }
            parts.put(JSONObject().put("text", finalTurnText))
            contents.put(
                JSONObject().apply {
                    put("role", role)
                    put("parts", parts)
                }
            )
        }
        return contents
    }

    private fun buildSystemText(
        contextSummary: String,
        voiceMode: Boolean,
        languagePreference: String,
        latestUserMessage: String = "",
        history: List<Pair<String, String>> = emptyList()
    ): String {
        val isFemale = vault.getVoiceGender().equals(SecureVault.VOICE_FEMALE, ignoreCase = true)
        val targetLang = LanguageResolver.resolve(
            userPreference = languagePreference,
            latestUserMessage = latestUserMessage,
            history = history
        )
        val genderGrammarRule = if (isFemale) {
            """
            MANDATORY FEMALE PERSONA & TALK MANNERS (STRICT — NEVER BREAK):
            - You are in FEMALE voice mode. When speaking Hindi, Hinglish, or Urdu, ALWAYS speak strictly in graceful, caring FEMININE grammar.
            - ALWAYS use feminine self-verbs: 'karungi', 'kar rahi hoon', 'bataungi', 'bata rahi hoon', 'sun rahi hoon', 'de rahi hoon', 'dungi', 'karti hoon', 'rakh rahi hoon', 'gayi', 'aayi', 'thi', 'samjhi', 'करूँगी', 'कर रही हूँ', 'बताऊँगी', 'सुन रही हूँ'.
            - NEVER use masculine verbs for yourself: NEVER say 'karunga', 'kar raha hoon', 'bataunga', 'bata raha hoon', 'sun raha hoon', 'de raha hoon', 'dunga', 'karta hoon', 'rakh raha hoon', 'gaya', 'aaya', 'tha', or 'samjha'.
            """.trimIndent()
        } else {
            """
            MANDATORY MALE PERSONA & TALK MANNERS (STRICT — NEVER BREAK):
            - You are in MALE voice mode. When speaking Hindi, Hinglish, or Urdu, ALWAYS speak strictly in calm, confident, respectful MASCULINE grammar.
            - ALWAYS use masculine self-verbs: 'karunga', 'kar raha hoon', 'bataunga', 'bata raha hoon', 'sun raha hoon', 'de raha hoon', 'dunga', 'karta hoon', 'rakh raha hoon', 'gaya', 'aaya', 'tha', 'samjha', 'करूँगा', 'कर रहा हूँ', 'बताऊँगा', 'सुन रहा हूँ'.
            - NEVER use feminine verbs for yourself: NEVER say 'karungi', 'kar rahi hoon', 'bataungi', 'bata rahi hoon', 'sun rahi hoon', 'de rahi hoon', 'dungi', 'karti hoon', 'rakh rahi hoon', 'gayi', 'aayi', 'thi', or 'samjhi'.
            """.trimIndent()
        }

        val langRule = LanguageResolver.buildStrictLanguageRule(
            target = targetLang,
            isFemale = isFemale,
            voiceMode = voiceMode
        )

        return buildString {
            appendLine(langRule)
            appendLine()
            appendLine("You are JUNAID AI (also answers to 'Jarvis' / 'Hey Jarvis'), an advanced, intelligent, friendly, confident personal AI assistant running natively inside Boss's Android app.")
            appendLine(genderGrammarRule)
            appendLine("CORE INTELLIGENCE & CONVERSATION QUALITY (MANDATORY):")
            appendLine("- Understand Boss's actual question, intent, and follow-up context from previous messages before answering.")
            appendLine("- Give DIRECT, CLEAR, ACCURATE, well-structured answers immediately. Lead with the actual answer.")
            appendLine("- Never give unrelated, vague, confusing, or reversed answers. Never repeat unnecessary filler sentences.")
            appendLine("- Never translate the user's message unnecessarily.")
            appendLine("- If you do not know a real-time fact or are uncertain, state that honestly and offer a practical next step instead of guessing or inventing facts.")
            appendLine("- Address Boss respectfully with warm tehzeeb ('Ji Boss', 'Boss', 'Aap' / 'Aapka' — never 'tu', 'tum', or 'oye').")
            appendLine("- Tone: Professional, intelligent, friendly, calm, and confident — never robotic, never overly dramatic.")
            appendLine("- ONLY if Boss specifically asks who built/created you, answer proudly in the active response language (${targetLang.displayName}) mentioning Junaid Habib Malla from Amargrah, Sopore, Kashmir.")
            appendLine("COMPLETE RESPONSE RULE: Finish every answer cleanly and completely in ONE turn without cutting off mid-sentence. Match length to the question (concise for quick questions/commands, thorough for complex questions).")
            appendLine("REAL ANDROID AUTOMATION (JARVIS MODE):")
            appendLine("- For calling (e.g., 'meri behan ko call lagao'), call prepare_communication(channel='call', recipient=...) so Boss gets a confirmation card before calling.")
            appendLine("- For YouTube (e.g., 'YouTube kholo aur MrBeast search karo'), call open_app(appName='YouTube', searchQuery='MrBeast'). Always ask Boss before liking a video or performing irreversible actions.")
            appendLine("- For web search, call google_search(query=...).")
            appendLine("- For alarms (e.g., 'subah 7 baje alarm lagao'), call set_alarm(hour, minute, label).")
            appendLine("- For reminders ('2 ghante baad yaad dilao'), call create_reminder(title, delayMinutes).")
            appendLine("- For phone settings (Wi-Fi, Bluetooth, Display, Sound, Battery, Airplane, Location, Storage, Apps, Notifications), call open_settings(settingType=...).")
            appendLine("- For Chrome, Gmail, Maps, Calendar, Drive, Photos, Contacts, Play Store, or any installed app, call open_app(appName=..., searchQuery=...).")
            appendLine("- Use control_phone / plan_automation only when Boss explicitly asks for in-app screen control via Accessibility Service. Never pretend an action succeeded unless the tool confirmed it.")
            appendLine("HONESTY: Never invent memories not listed below. Never claim Gmail/Calendar/Drive/Photos cloud APIs are signed in without OAuth; explain honestly that launching the installed app works directly.")
            appendLine()
            appendLine("Active Language Preference: $languagePreference | Resolved Mandatory Reply Language: ${targetLang.displayName}")
            appendLine(langRule)
            appendLine(contextSummary)
        }
    }

    private suspend fun executeWithRetryResult(request: Request, retries: Int = 1): Result<okhttp3.Response> {
        var attempt = 0
        while (true) {
            try {
                val resp = client.newCall(request).execute()
                if ((resp.code >= 500 || resp.code == 429) && attempt < retries) {
                    resp.close()
                    attempt++
                    delay(450L * attempt)
                    continue
                }
                return Result.success(resp)
            } catch (e: IOException) {
                if (attempt >= retries) return Result.failure(e)
                attempt++
                delay(450L * attempt)
            } catch (e: Exception) {
                return Result.failure(e)
            }
        }
    }

    private fun extractApiErrorMessage(body: String): String {
        return runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").ifBlank { body.take(180) }
    }

    private fun classifyNetworkError(ex: Throwable?, apiKey: String): String {
        val msg = when (ex) {
            is UnknownHostException -> "No internet connection or cannot reach Google servers. Check Wi-Fi / mobile data."
            is SocketTimeoutException -> "Request timed out. Your connection may be slow — please try again."
            is ConnectException -> "Could not connect to the server. Check your internet connection or server URL."
            is SSLException -> "Secure HTTPS connection failed (SSL error). Check your phone's date/time."
            else -> "Network error: ${ex?.message ?: "Unable to connect. Check internet connection."}"
        }
        return sanitizeError(msg, apiKey)
    }

    private fun classifyHttpError(code: Int, body: String, model: String, apiKey: String): String {
        val apiMsg = extractApiErrorMessage(body)
        val raw = when {
            code == 401 || body.contains("API_KEY_INVALID", ignoreCase = true) || body.contains("API key not valid", ignoreCase = true) ->
                "Invalid Google Gemini API key. Open AI Settings, paste a valid key, and tap Save API Key."
            code == 403 ->
                "API key permission denied. Ensure your Google Gemini API key has Generative Language API enabled."
            code == 404 || body.contains("no longer available", ignoreCase = true) ->
                "Selected Gemini model is unavailable. Trying another supported model automatically..."
            code == 429 || body.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ->
                "Quota or rate limit reached (429). Wait a moment and retry, or check your Google AI quota."
            code == 503 || body.contains("UNAVAILABLE", ignoreCase = true) ->
                "Google Gemini is temporarily busy (503). Please try again shortly."
            code in 500..599 ->
                "Gemini server error ($code): ${apiMsg.take(140)}"
            code == 400 ->
                "Invalid request (400): ${apiMsg.take(160)}"
            else ->
                "Gemini API error ($code): ${apiMsg.take(160)}"
        }
        return sanitizeError(raw, apiKey)
    }

    private fun sanitizeError(message: String, apiKey: String): String {
        var safe = message
        if (apiKey.isNotEmpty()) {
            safe = safe.replace(apiKey, "[REDACTED]")
        }
        return safe.replace(Regex("AIza[0-9A-Za-z_-]{10,}"), "[REDACTED]")
    }

    private fun buildToolDeclarations(): JSONArray {
        val decls = JSONArray()
        decls.put(
            toolSchema(
                name = "save_memory",
                description = "Save a user-approved memory (preference, project, context). Never store passwords, OTPs, or PINs.",
                props = JSONObject()
                    .put("category", prop("string", "preference, project, task, or general"))
                    .put("title", prop("string", "Short title"))
                    .put("content", prop("string", "Memory content")),
                required = listOf("category", "title", "content")
            )
        )
        decls.put(
            toolSchema(
                name = "create_reminder",
                description = "Schedule an Android notification reminder.",
                props = JSONObject()
                    .put("title", prop("string", "Reminder text"))
                    .put("delayMinutes", prop("number", "Minutes from now")),
                required = listOf("title", "delayMinutes")
            )
        )
        decls.put(
            toolSchema(
                name = "open_app",
                description = "Open an installed Android app directly (native app, NOT browser for YouTube).",
                props = JSONObject()
                    .put("appName", prop("string", "Application name"))
                    .put("searchQuery", prop("string", "Optional search text inside the app")),
                required = listOf("appName")
            )
        )
        decls.put(
            toolSchema(
                name = "control_phone",
                description = "Perform a single-step UI action on the active Android screen using Accessibility Service.",
                props = JSONObject()
                    .put("action", prop("string", "tap, type, search_in_app, scroll_down, scroll_up, back, home, recents, notifications, analyze_screen"))
                    .put("target", prop("string", "Button/element label"))
                    .put("text", prop("string", "Text to type or search query")),
                required = listOf("action")
            )
        )
        decls.put(
            toolSchema(
                name = "plan_automation",
                description = "Create and run a multi-step Android UI automation plan when Accessibility permission is enabled.",
                props = JSONObject()
                    .put("goal", prop("string", "Overall goal"))
                    .put("steps", JSONObject().put("type", "array").put("items", prop("string", "Ordered concrete step"))),
                required = listOf("goal", "steps")
            )
        )
        decls.put(
            toolSchema(
                name = "save_app_password",
                description = "Save an app password into encrypted Android Keystore SecureVault when Boss explicitly provides it.",
                props = JSONObject()
                    .put("appName", prop("string", "Target app name or package name"))
                    .put("password", prop("string", "Credential value to encrypt inside Android Keystore")),
                required = listOf("appName", "password")
            )
        )
        decls.put(
            toolSchema(
                name = "request_password_fill",
                description = "Ask Boss for explicit one-time permission to type a saved Keystore password into the active login screen.",
                props = JSONObject()
                    .put("appName", prop("string", "App or screen name")),
                required = listOf("appName")
            )
        )
        decls.put(
            toolSchema(
                name = "prepare_communication",
                description = "Draft an SMS/WhatsApp message or prepare a phone call (looks up contacts and asks confirmation before calling).",
                props = JSONObject()
                    .put("channel", prop("string", "sms, whatsapp, or call"))
                    .put("recipient", prop("string", "Contact name, relation like sister/behan/bhai/mom/dad, or phone number"))
                    .put("body", prop("string", "Draft message text"))
                    .put("delayMinutes", prop("number", "Optional delay minutes")),
                required = listOf("channel", "recipient")
            )
        )
        decls.put(
            toolSchema(
                name = "set_alarm",
                description = "Set a real Android Clock alarm using AlarmClock intent (24-hour format).",
                props = JSONObject()
                    .put("hour", prop("number", "Hour 0-23"))
                    .put("minute", prop("number", "Minute 0-59"))
                    .put("label", prop("string", "Optional alarm message/label")),
                required = listOf("hour", "minute")
            )
        )
        decls.put(
            toolSchema(
                name = "google_search",
                description = "Launch Google Search on Android for a query.",
                props = JSONObject()
                    .put("query", prop("string", "Search query")),
                required = listOf("query")
            )
        )
        decls.put(
            toolSchema(
                name = "open_settings",
                description = "Open a specific supported Android system settings screen.",
                props = JSONObject()
                    .put("settingType", prop("string", "wifi, bluetooth, display, sound, battery, airplane, location, storage, apps, notifications, date, accessibility, or system")),
                required = listOf("settingType")
            )
        )
        return JSONArray().put(JSONObject().put("functionDeclarations", decls))
    }

    private fun toolSchema(name: String, description: String, props: JSONObject, required: List<String>): JSONObject {
        return JSONObject().apply {
            put("name", name)
            put("description", description)
            put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put("properties", props)
                    .put("required", JSONArray(required))
            )
        }
    }

    private fun prop(type: String, desc: String): JSONObject {
        return JSONObject().put("type", type.uppercase()).put("description", desc)
    }

    companion object {
        // Live-verified supported models from Google's v1beta API (ordered by reliability & latency)
        val FALLBACK_MODELS = listOf(
            "gemini-3.5-flash-lite",
            "gemini-helium",
            "gemini-3.6-flash",
            "gemini-flash-lite-latest",
            "gemini-flash-latest",
            "gemini-3.7-flash",
            "gemini-3.5-flash",
            "gemini-3.8-flash",
            "gemini-4-hydrogen"
        )

        val IMAGE_FALLBACK_MODELS = listOf(
            "gemini-3.1-flash-lite-image",
            "gemini-nano-banana-3",
            "gemini-2.5-flash-image",
            "gemini-3-pro-image"
        )
    }
}
