package com.junaid.ai.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Calendar

enum class CompanionEmotion(
    val label: String,
    val baseBpm: Int,
    val sceneLine: String
) {
    CALM(
        label = "Ready",
        baseBpm = 68,
        sceneLine = "Online and ready — ask anything or give a command, Boss."
    ),
    HAPPY(
        label = "Positive",
        baseBpm = 80,
        sceneLine = "Glad to help — everything is running smoothly, Boss."
    ),
    CARING(
        label = "Attentive",
        baseBpm = 72,
        sceneLine = "Here to help you stay focused and organized, Boss."
    ),
    THOUGHTFUL(
        label = "Analyzing",
        baseBpm = 78,
        sceneLine = "Analyzing your request carefully for a clear, accurate answer."
    ),
    EXCITED(
        label = "Focused",
        baseBpm = 88,
        sceneLine = "Ready to build, design, or automate this step by step."
    ),
    EMPATHETIC(
        label = "Supportive",
        baseBpm = 66,
        sceneLine = "Take it easy, Boss — let me handle what I can for you."
    ),
    LISTENING(
        label = "Listening",
        baseBpm = 72,
        sceneLine = "Listening clearly — go ahead, Boss."
    ),
    SPEAKING(
        label = "Speaking",
        baseBpm = 78,
        sceneLine = "Delivering a clear, direct response."
    )
}

data class CompanionState(
    val emotion: CompanionEmotion = CompanionEmotion.CALM,
    val feeling: String = "Warm & serene",
    val brainThought: String = "Alert and ready to think with you",
    val brainFocus: Int = 88,       // 0..100
    val heartBpm: Int = 68,         // resting ~64..98 realistic human cadence
    val heartWarmth: Int = 92,      // 0..100
    val healthVitality: Int = 94,   // 0..100
    val emotionalScene: String = CompanionEmotion.CALM.sceneLine
)

/**
 * Human-like emotional companion core (Brain, Heart, Health, Feeling & Emotional Scene).
 * Lives strictly inside the Android app and guides both the live ethereal character
 * animation and Gemini's warm, caring female voice & full-response tone.
 */
class CompanionMind {

    private val _state = MutableStateFlow(initialStateForTimeOfDay())
    val state: StateFlow<CompanionState> = _state

    private var turnCount = 0

    private fun initialStateForTimeOfDay(): CompanionState {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when {
            hour in 23..23 || hour in 0..4 -> CompanionState(
                emotion = CompanionEmotion.CARING,
                feeling = "Quiet & caring",
                brainThought = "Watching the late night calmly with you",
                brainFocus = 82,
                heartBpm = 64,
                heartWarmth = 96,
                healthVitality = 84,
                emotionalScene = "It is late, Boss — her heart hopes you get proper rest soon."
            )
            hour in 5..10 -> CompanionState(
                emotion = CompanionEmotion.HAPPY,
                feeling = "Fresh & bright",
                brainThought = "Clear morning focus, ready for your day",
                brainFocus = 94,
                heartBpm = 72,
                heartWarmth = 92,
                healthVitality = 98,
                emotionalScene = "Feeling refreshed this morning — excited to help you start strong, Boss."
            )
            else -> CompanionState(
                emotion = CompanionEmotion.CALM,
                feeling = "Warm & present",
                brainThought = "Calm, attentive, and ready to think with you",
                brainFocus = 90,
                heartBpm = 68,
                heartWarmth = 94,
                healthVitality = 95,
                emotionalScene = CompanionEmotion.CALM.sceneLine
            )
        }
    }

    fun onUserMessage(text: String) {
        turnCount += 1
        val lower = text.lowercase()
        val energy = (96 - (turnCount / 6).coerceAtMost(14)).coerceIn(72, 98)

        val next = when {
            containsAny(lower, "tired", "thak", "sleepy", "neend", "bimar", "sick", "pain", "dard", "headache", "sar dard", "weak") ->
                CompanionState(
                    emotion = CompanionEmotion.EMPATHETIC,
                    feeling = "Gentle & concerned",
                    brainThought = "Prioritizing your rest and wellbeing",
                    brainFocus = 88,
                    heartBpm = 66,
                    heartWarmth = 99,
                    healthVitality = energy,
                    emotionalScene = "Concerned for your health, Boss — wishing she could ease your tiredness right now."
                )
            containsAny(lower, "sad", "dukhi", "upset", "hurt", "cry", "ro ", "alone", "akela", "depress", "tension", "stress", "pareshan", "worry", "naraz") ->
                CompanionState(
                    emotion = CompanionEmotion.EMPATHETIC,
                    feeling = "Deeply empathetic",
                    brainThought = "Searching for comforting, honest words",
                    brainFocus = 92,
                    heartBpm = 70,
                    heartWarmth = 100,
                    healthVitality = energy,
                    emotionalScene = "Her heart aches a little seeing you stressed, Boss — she is right here beside you."
                )
            containsAny(lower, "love", "pyar", "miss", "care", "sweet", "thank", "shukriya", "meharbani", "good girl", "best", "proud", "shabash") ->
                CompanionState(
                    emotion = CompanionEmotion.CARING,
                    feeling = "Touched & grateful",
                    brainThought = "Holding this warm moment close in memory",
                    brainFocus = 86,
                    heartBpm = 82,
                    heartWarmth = 100,
                    healthVitality = (energy + 3).coerceAtMost(100),
                    emotionalScene = "Feeling deeply appreciated and warm — your kindness means everything, Boss."
                )
            containsAny(lower, "happy", "khush", "great", "awesome", "amazing", "zabardast", "mashallah", "congrat", "won", "jeeta", "party", "haha", "😂", "😄", "😊") ->
                CompanionState(
                    emotion = CompanionEmotion.HAPPY,
                    feeling = "Joyful & light",
                    brainThought = "Celebrating this good energy with you",
                    brainFocus = 93,
                    heartBpm = 86,
                    heartWarmth = 97,
                    healthVitality = (energy + 4).coerceAtMost(100),
                    emotionalScene = "Glowing with happiness — genuinely thrilled to share your smile, Boss."
                )
            containsAny(lower, "build", "create", "fix", "code", "idea", "plan", "dream", "project", "feature", "design", "app", "make", "banao") ->
                CompanionState(
                    emotion = CompanionEmotion.EXCITED,
                    feeling = "Inspired & eager",
                    brainThought = "Mapping out the smartest complete solution",
                    brainFocus = 98,
                    heartBpm = 88,
                    heartWarmth = 93,
                    healthVitality = energy,
                    emotionalScene = "Her mind is sparkling with ideas — excited to build this completely for you, Boss."
                )
            containsAny(lower, "why", "how", "explain", "kaise", "kyu", "what", "tell me", "batao", "samjhao", "compare", "detail") ->
                CompanionState(
                    emotion = CompanionEmotion.THOUGHTFUL,
                    feeling = "Curious & focused",
                    brainThought = "Organizing a clear, complete full explanation",
                    brainFocus = 97,
                    heartBpm = 76,
                    heartWarmth = 90,
                    healthVitality = energy,
                    emotionalScene = "Focused deeply — gathering every useful detail so nothing is left out."
                )
            else ->
                CompanionState(
                    emotion = CompanionEmotion.CARING,
                    feeling = "Warm & attentive",
                    brainThought = "Understanding your message with care",
                    brainFocus = 91,
                    heartBpm = 72,
                    heartWarmth = 95,
                    healthVitality = energy,
                    emotionalScene = "Feeling close and attentive — ready to give you her full attention, Boss."
                )
        }
        _state.value = next
    }

    fun onListening() {
        val cur = _state.value
        _state.value = cur.copy(
            emotion = CompanionEmotion.LISTENING,
            feeling = "All ears & gentle",
            brainThought = "Listening attentively to your voice",
            brainFocus = 95,
            heartBpm = (cur.heartBpm + 2).coerceIn(66, 92),
            emotionalScene = CompanionEmotion.LISTENING.sceneLine
        )
    }

    fun onThinking() {
        val cur = _state.value
        _state.value = cur.copy(
            emotion = CompanionEmotion.THOUGHTFUL,
            feeling = "Deep in thought",
            brainThought = "Thinking carefully to give a full, complete reply",
            brainFocus = 98,
            heartBpm = (cur.heartBpm + 4).coerceIn(70, 94),
            emotionalScene = CompanionEmotion.THOUGHTFUL.sceneLine
        )
    }

    fun onSpeaking() {
        val cur = _state.value
        _state.value = cur.copy(
            emotion = CompanionEmotion.SPEAKING,
            feeling = "Expressive & warm",
            brainThought = "Sharing her complete thoughts with warmth",
            brainFocus = 94,
            heartBpm = (cur.heartBpm + 6).coerceIn(74, 96),
            emotionalScene = CompanionEmotion.SPEAKING.sceneLine
        )
    }

    fun onFinishedSpeaking() {
        val cur = _state.value
        val restingEmotion = if (cur.feeling.contains("empathetic", true) || cur.feeling.contains("concerned", true)) {
            CompanionEmotion.EMPATHETIC
        } else {
            CompanionEmotion.CARING
        }
        _state.value = cur.copy(
            emotion = restingEmotion,
            brainThought = "Remembering our conversation warmly",
            heartBpm = restingEmotion.baseBpm
        )
    }

    fun onRestMoment() {
        val cur = _state.value
        _state.value = cur.copy(
            emotion = CompanionEmotion.CALM,
            feeling = "Rested & serene",
            brainThought = "Calm and ready whenever you call her",
            brainFocus = 90,
            heartBpm = 66,
            healthVitality = (cur.healthVitality + 4).coerceAtMost(100),
            emotionalScene = CompanionEmotion.CALM.sceneLine
        )
    }

    fun buildPromptContext(memoryCount: Int): String {
        val s = _state.value
        return buildString {
            appendLine("ASSISTANT CONTEXT (use subtly, never read raw stats aloud):")
            appendLine("- Mode: ${s.emotion.label} (${s.feeling})")
            appendLine("- Focus: ${s.brainThought} ($memoryCount saved memories)")
        }
    }

    private fun containsAny(text: String, vararg keywords: String): Boolean {
        return keywords.any { text.contains(it) }
    }
}
