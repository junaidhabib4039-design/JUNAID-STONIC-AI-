package com.junaid.ai.ai

/**
 * Single deterministic language detector and prompt rule builder for JUNAID AI.
 * Used identically across Normal Chat, Normal Voice, Background Voice, Live Voice, and Camera Vision.
 *
 * Core contract:
 * - Explicit user language preference (Hinglish, Hindi, Urdu, English, Arabic) is strictly honored.
 * - In Auto mode, mirrors the latest user message's language and falls back to previous user turns
 *   when the latest message is short/ambiguous — NEVER auto-switches to English.
 * - Hinglish ALWAYS responds in natural Hinglish using Roman English letters (never Devanagari).
 * - Hindi ALWAYS responds in natural Hindi (Devanagari script).
 * - English ALWAYS responds in natural English.
 * - Urdu ALWAYS responds in polite Urdu.
 */
object LanguageResolver {

    enum class TargetLanguage(val displayName: String) {
        HINGLISH("Hinglish"),
        HINDI("Hindi"),
        ENGLISH("English"),
        URDU("Urdu"),
        ARABIC("Arabic")
    }

    private val devanagariRegex = Regex("[\\u0900-\\u097F]")
    private val arabicBlockRegex = Regex("[\\u0600-\\u06FF]")
    private val urduSpecificLetters = Regex("[\\u0679\\u0688\\u0691\\u06BA\\u06BE\\u06C1\\u06D2\\u06CC\\u06AF\\u067E\\u0686\\u0698]")

    private val hinglishStrongWords = Regex(
        "\\b(kya|hai|hain|hoon|hun|tha|thi|the|hoga|hogi|kaise|kaisa|kaisi|kyun|kyu|kab|kahan|kidhar|kaun|" +
            "mera|meri|mere|tera|teri|tere|aap|aapka|aapki|aapke|mujhe|mujhko|tum|tumhara|hum|humara|hamara|" +
            "yeh|ye|woh|wo|aur|lekin|magar|nahi|nhi|haan|han|karo|karna|karke|karta|karti|karunga|karungi|" +
            "raha|rahi|rahe|acha|accha|theek|thik|bilkul|zaroor|abhi|aaj|kal|subah|shaam|raat|baje|" +
            "batao|bata|btao|bataunga|bataungi|kholo|khol|lagao|laga|banao|bana|chalao|chala|suno|dekho|dekh|" +
            "dikhao|dikha|bhejo|bhej|yaad|dilao|dila|bhai|behan|behen|ammi|abbu|papa|mummy|dost|naam|mausam|" +
            "samajh|pata|chahiye|sakta|sakti|bahut|bohot|zyada|thoda|kuch|wapas|neeche|upar|band|chalu|" +
            "awaz|awaaz|badhao|ghatao|rakho|bolo|baat|kaam|waqt|zindagi|khush|naraz|shukriya|meherbani|" +
            "salam|assalamualaikum|namaste|madad|salah|jawab|sawaal|sawal|jalao|bujhao|jaldi|dheere|mein|" +
            "kuchh|saari|sari|sabhi|kitna|kitni|kitne|kaunsa|kaunsi|wala|wali|wale|pehle|baad|saath|sath|" +
            "liye|apna|apni|apne|isko|usko|isse|usse|yahan|wahan|idhar|udhar|sirf|bhi|toh|karenge|karoge|" +
            "kar sakte|kar sakti|mil|milega|milegi|chahie|lagta|lagti|hoon|hu|hogaya|hogyi)\\b",
        RegexOption.IGNORE_CASE
    )

    private val englishMarkerWords = Regex(
        "\\b(what|where|when|why|how|which|who|please|could|would|should|can|tell|explain|give|show|write|" +
            "make|help|about|because|something|everything|today|tomorrow|yesterday|weather|morning|evening|" +
            "hello|hey|good|great|thanks|thank|sorry|please|open|search|call|alarm|remind|settings|" +
            "create|summary|tip|productivity|question|answer|english|mean|means|is|are|was|were|have|has|had|" +
            "the|with|from|that|this|your|my|for|and|but|not|don't|can't|won't|didn't)\\b",
        RegexOption.IGNORE_CASE
    )

    private val wordRegex = Regex("[\\p{L}]+")

    fun detectScriptOrLexical(text: String): TargetLanguage? {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return null

        if (devanagariRegex.containsMatchIn(cleaned)) {
            return TargetLanguage.HINDI
        }

        if (arabicBlockRegex.containsMatchIn(cleaned)) {
            return if (urduSpecificLetters.containsMatchIn(cleaned)) {
                TargetLanguage.URDU
            } else {
                TargetLanguage.ARABIC
            }
        }

        val hinglishMatches = hinglishStrongWords.findAll(cleaned).count()
        val englishMatches = englishMarkerWords.findAll(cleaned).count()
        val totalWords = wordRegex.findAll(cleaned).count().coerceAtLeast(1)

        if (hinglishMatches >= 2) {
            return TargetLanguage.HINGLISH
        }
        if (hinglishMatches == 1) {
            // Single strong Hinglish word on a short phrase or with low English dominance => Hinglish
            if (totalWords <= 6 || hinglishMatches * 2 >= englishMatches) {
                return TargetLanguage.HINGLISH
            }
        }

        // Check for common short Hinglish tokens not overlapped by English
        val lower = cleaned.lowercase()
        if (Regex("\\b(ji|ha|na|ya|ko|se|ki|ka|ke|ne|pe|par|kr|kro|bt|bta|pls batao)\\b").containsMatchIn(lower) &&
            englishMatches <= 1
        ) {
            return TargetLanguage.HINGLISH
        }

        if (englishMatches >= 2 || (englishMatches == 1 && totalWords <= 4)) {
            return TargetLanguage.ENGLISH
        }

        return null
    }

    /**
     * Resolves the exact mandatory output language for the current turn.
     *
     * @param userPreference Value from UI selector: "Auto", "Hinglish", "Hindi", "English", "Urdu", "Arabic".
     * @param latestUserMessage The user's latest message/transcript.
     * @param history Recent conversation pairs (role to text), used to preserve sticky language in Auto mode.
     * @param lastStickyLanguage Optional remembered language from prior turns.
     */
    fun resolve(
        userPreference: String,
        latestUserMessage: String = "",
        history: List<Pair<String, String>> = emptyList(),
        lastStickyLanguage: TargetLanguage? = null
    ): TargetLanguage {
        val prefNorm = userPreference.trim().lowercase()
        when (prefNorm) {
            "hinglish" -> return TargetLanguage.HINGLISH
            "hindi" -> return TargetLanguage.HINDI
            "english" -> return TargetLanguage.ENGLISH
            "urdu" -> return TargetLanguage.URDU
            "arabic" -> return TargetLanguage.ARABIC
        }

        // Auto mode: detect latest user message first
        val latestDetected = detectScriptOrLexical(latestUserMessage)
        if (latestDetected != null) return latestDetected

        // Short/ambiguous turn (e.g., "ok", "next", "MrBeast"): preserve previous user message language
        for ((role, text) in history.asReversed()) {
            if (role == "user") {
                val prevDetected = detectScriptOrLexical(text)
                if (prevDetected != null) return prevDetected
            }
        }
        // Fallback to last assistant turn language if user turns didn't reveal one
        for ((role, text) in history.asReversed()) {
            if (role != "user") {
                val prevDetected = detectScriptOrLexical(text)
                if (prevDetected != null) return prevDetected
            }
        }

        return lastStickyLanguage ?: TargetLanguage.HINGLISH
    }

    fun buildStrictLanguageRule(
        target: TargetLanguage,
        isFemale: Boolean,
        voiceMode: Boolean
    ): String {
        val verbSampleHinglish = if (isFemale) {
            "'karungi', 'kar rahi hoon', 'bataungi', 'bata rahi hoon', 'dungi', 'sun rahi hoon'"
        } else {
            "'karunga', 'kar raha hoon', 'bataunga', 'bata raha hoon', 'dunga', 'sun raha hoon'"
        }
        val exampleHinglish = if (isFemale) {
            "Ji Boss, main abhi aapki madad karungi aur poora jawab bata rahi hoon."
        } else {
            "Ji Boss, main abhi aapki madad karunga aur poora jawab bata raha hoon."
        }
        val exampleHindi = if (isFemale) {
            "जी बॉस, मैं अभी आपकी मदद करूँगी और पूरा जवाब बता रही हूँ।"
        } else {
            "जी बॉस, मैं अभी आपकी मदद करूँगा और पूरा जवाब बता रहा हूँ।"
        }

        val voiceExtra = if (voiceMode) {
            " Speak in short, crisp, natural sentences with clean pauses. NEVER output emojis, markdown (*, #, _, backticks), bullet points, or raw URLs."
        } else {
            ""
        }

        return when (target) {
            TargetLanguage.HINGLISH -> buildString {
                append("ABSOLUTE MANDATORY LANGUAGE RULE (HINGLISH — ROMAN ENGLISH LETTERS ONLY — NEVER BREAK): ")
                append("You MUST reply 100% in natural everyday Hinglish written in ROMAN ENGLISH LETTERS ONLY (example: \"$exampleHinglish\"). ")
                append("DO NOT reply in pure English! DO NOT translate your reply into English! DO NOT write Devanagari Hindi script in text! ")
                append("Keep Hindi grammar 100% natural, warm, desi Indian Hindi with respectful 'Aap' and gender-correct self-verbs ($verbSampleHinglish). ")
                if (voiceMode) {
                    append("ACCENT MANDATE: Speak with a 100% PURE NATIVE INDIAN HINDI accent — NEVER use an American, British, or English accent on Hindi/Hinglish words! ")
                }
                append(voiceExtra)
            }
            TargetLanguage.HINDI -> buildString {
                append("ABSOLUTE MANDATORY LANGUAGE RULE (PURE HINDI — DEVANAGARI SCRIPT ONLY — NEVER BREAK): ")
                append("You MUST reply 100% in pure, natural, polite Hindi written in DEVANAGARI script (example: \"$exampleHindi\"). ")
                append("DO NOT mix English sentences! DO NOT switch to English! Use 'आप' and 'जी बॉस' naturally.")
                if (voiceMode) {
                    append(" ACCENT MANDATE: Speak with a 100% PURE NATIVE INDIAN HINDI accent — zero English accent!")
                }
                append(voiceExtra)
            }
            TargetLanguage.ENGLISH -> buildString {
                append("ABSOLUTE MANDATORY LANGUAGE RULE (ENGLISH ONLY — NEVER BREAK): ")
                append("You MUST reply 100% in clear, natural, friendly English addressing the user respectfully as 'Boss'. ")
                append("Do not switch to Hindi or Hinglish unless explicitly asked.")
                append(voiceExtra)
            }
            TargetLanguage.URDU -> buildString {
                append("ABSOLUTE MANDATORY LANGUAGE RULE (PURE URDU — URDU SCRIPT — NEVER BREAK): ")
                append("You MUST reply 100% in pure, polite, tehzeeb-filled Urdu written in proper Urdu script (اردو) addressing the user as 'جی باس' and 'آپ'. ")
                append("DO NOT switch to English! DO NOT use an English accent!")
                if (voiceMode) {
                    append(" ACCENT MANDATE: Speak with a 100% PURE NATIVE URDU accent (authentic South Asian Urdu phonology) — zero English accent!")
                }
                append(voiceExtra)
            }
            TargetLanguage.ARABIC -> buildString {
                append("ABSOLUTE MANDATORY LANGUAGE RULE (ARABIC — NEVER BREAK): ")
                append("You MUST reply 100% in clear, polite, respectful Arabic addressing the user as 'Boss'. DO NOT switch to English.")
                append(voiceExtra)
            }
        }
    }

    /**
     * Compact per-turn language anchor appended to the user message content sent to Gemini API
     * (never shown in chat UI) so English tool schemas/history can NEVER pull Gemini back to English.
     */
    fun buildTurnAnchor(target: TargetLanguage): String {
        return when (target) {
            TargetLanguage.HINGLISH -> "[Reply strictly in natural Hinglish using Roman English letters ONLY. Pure native Hindi grammar, NOT English!]"
            TargetLanguage.HINDI -> "[Reply strictly in PURE natural Hindi using Devanagari script ONLY. Do NOT use English!]"
            TargetLanguage.ENGLISH -> "[Reply strictly in clear natural English.]"
            TargetLanguage.URDU -> "[Reply strictly in PURE polite Urdu script (اردو) ONLY. Do NOT use English!]"
            TargetLanguage.ARABIC -> "[Reply strictly in clear polite Arabic. Do NOT switch to English.]"
        }
    }

    fun toTtsLocaleCode(text: String, fallbackTarget: TargetLanguage): String {
        if (devanagariRegex.containsMatchIn(text)) return "hi-IN"
        if (arabicBlockRegex.containsMatchIn(text)) {
            return if (fallbackTarget == TargetLanguage.ARABIC && !urduSpecificLetters.containsMatchIn(text)) {
                "ar-SA"
            } else {
                "ur-PK"
            }
        }
        val detected = detectScriptOrLexical(text)
        return when (detected ?: fallbackTarget) {
            // Hinglish MUST ALWAYS use hi-IN native Hindi voice (NEVER en-IN English accent!)
            TargetLanguage.HINDI, TargetLanguage.HINGLISH -> "hi-IN"
            TargetLanguage.URDU -> "ur-PK"
            TargetLanguage.ARABIC -> "ar-SA"
            TargetLanguage.ENGLISH -> "en-US"
        }
    }
}
