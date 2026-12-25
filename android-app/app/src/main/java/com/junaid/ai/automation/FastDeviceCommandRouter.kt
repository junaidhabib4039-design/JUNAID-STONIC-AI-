package com.junaid.ai.automation

import com.junaid.ai.ai.LanguageResolver
import com.junaid.ai.integrations.DeviceActionsManager

data class FastCommandResult(
    val handled: Boolean,
    val replyText: String = "",
    val toolSummary: String = "",
    val pendingCallRecipient: String? = null,
    val pendingCallNumber: String? = null,
    val pendingChannel: String? = null,
    val pendingBody: String = ""
)

/**
 * Instant (<100ms) local command dispatcher for unambiguous Android phone control commands
 * in Hinglish, Hindi, Urdu, and English. Runs BEFORE Gemini so phone control works immediately
 * and reliably after APK installation without slow cloud latency or missed tool calls.
 */
object FastDeviceCommandRouter {

    suspend fun tryExecute(
        rawInput: String,
        targetLang: LanguageResolver.TargetLanguage,
        isFemale: Boolean,
        appControl: AppControlManager,
        deviceActions: DeviceActionsManager
    ): FastCommandResult {
        val text = rawInput.trim()
        if (text.isEmpty()) return FastCommandResult(handled = false)

        // Skip multi-question or long conversational prompts — let Gemini handle those intelligently
        val wordCount = text.split(Regex("\\s+")).size
        if (wordCount > 18 || text.contains("?")) return FastCommandResult(handled = false)

        val lower = text.lowercase()
            .replace(Regex("^(hey\\s+)?(jarvis|junaid(\\s+ai)?)[,:\\s]+"), "")
            .trim()

        // 1. Flashlight / Torch ON & OFF (real CameraManager hardware control)
        val wantsFlash = lower.contains("flashlight") || lower.contains("flash light") ||
            lower.contains("torch") || lower.contains("टॉर्च") || lower.contains("फ्लैशलाइट") ||
            (lower.contains("light") && (lower.contains("on") || lower.contains("off") || lower.contains("jalao") || lower.contains("band")))
        if (wantsFlash) {
            val turnOff = lower.contains("off") || lower.contains("band") || lower.contains("bujhao") ||
                lower.contains("बंद") || lower.contains("बुझा") || lower.contains("close")
            val turnOn = lower.contains("on") || lower.contains("jalao") || lower.contains("chalu") ||
                lower.contains("kholo") || lower.contains("जला") || lower.contains("चालू") || lower.contains("खोल")
            if (turnOff || turnOn) {
                val enable = !turnOff
                val ok = appControl.setFlashlight(enable)
                val msg = if (ok) {
                    if (enable) {
                        localized(targetLang, isFemale,
                            "Ji Boss, maine flashlight on kar di hai.",
                            "जी बॉस, मैंने टॉर्च चालू कर दी है।",
                            "Sure Boss, I have turned the flashlight on.",
                            "Ji Boss, maine torch on kar di hai.")
                    } else {
                        localized(targetLang, isFemale,
                            "Ji Boss, maine flashlight band kar di hai.",
                            "जी बॉस, मैंने टॉर्च बंद कर दी है।",
                            "Sure Boss, I have turned the flashlight off.",
                            "Ji Boss, maine torch band kar di hai.")
                    }
                } else {
                    localized(targetLang, isFemale,
                        "Boss, is phone par flashlight control nahi ho pa raha. Camera permission check kijiye.",
                        "बॉस, इस फ़ोन पर टॉर्च कंट्रोल नहीं हो पा रहा है। कृपया कैमरा अनुमति जांचें।",
                        "Boss, I could not toggle the flashlight on this device.",
                        "Boss, is phone par flashlight control nahi ho pa raha.")
                }
                return FastCommandResult(handled = true, replyText = msg, toolSummary = "Flashlight ${if (enable) "ON" else "OFF"}")
            }
        }

        // 2. Volume control (real AudioManager control)
        val mentionsVolume = lower.contains("volume") || lower.contains("awaz") || lower.contains("awaaz") ||
            lower.contains("sound") || lower.contains("आवाज़") || lower.contains("आवाज") || lower.contains("वॉल्यूम")
        if (mentionsVolume) {
            when {
                lower.contains("mute") || lower.contains("silent") || lower.contains("chup") || lower.contains("म्यूट") -> {
                    appControl.muteMediaVolume()
                    return FastCommandResult(
                        handled = true,
                        replyText = localized(targetLang, isFemale,
                            "Ji Boss, maine media volume mute kar diya hai.",
                            "जी बॉस, मैंने वॉल्यूम म्यूट कर दिया है।",
                            "Sure Boss, I have muted the media volume.",
                            "Ji Boss, maine volume mute kar diya hai."),
                        toolSummary = "Volume muted"
                    )
                }
                lower.contains("up") || lower.contains("increase") || lower.contains("badhao") ||
                    lower.contains("badha") || lower.contains("zyada") || lower.contains("tez") ||
                    lower.contains("बढ़ा") || lower.contains("ज्यादा") || lower.contains("तेज़") -> {
                    appControl.adjustMediaVolume(increase = true)
                    return FastCommandResult(
                        handled = true,
                        replyText = localized(targetLang, isFemale,
                            "Ji Boss, maine volume badha diya hai.",
                            "जी बॉस, मैंने वॉल्यूम बढ़ा दिया है।",
                            "Sure Boss, I turned the volume up.",
                            "Ji Boss, maine volume barha diya hai."),
                        toolSummary = "Volume up"
                    )
                }
                lower.contains("down") || lower.contains("decrease") || lower.contains("kam") ||
                    lower.contains("low") || lower.contains("dheere") || lower.contains("ghatao") ||
                    lower.contains("कम") || lower.contains("घटा") || lower.contains("धीमे") -> {
                    appControl.adjustMediaVolume(increase = false)
                    return FastCommandResult(
                        handled = true,
                        replyText = localized(targetLang, isFemale,
                            "Ji Boss, maine volume kam kar diya hai.",
                            "जी बॉस, मैंने वॉल्यूम कम कर दिया है।",
                            "Sure Boss, I turned the volume down.",
                            "Ji Boss, maine volume kam kar diya hai."),
                        toolSummary = "Volume down"
                    )
                }
            }
        }

        // 3. YouTube open & search ("YouTube kholo aur MrBeast search karo" / "open youtube and search ...")
        if (lower.contains("youtube") || lower.contains("यूट्यूब")) {
            val query = extractSearchQuery(lower, listOf("youtube", "यूट्यूब"))
            val ok = if (query.isNotBlank()) appControl.openYouTubeSearch(query) else appControl.openAppByName("YouTube")
            val msg = if (ok) {
                if (query.isNotBlank()) {
                    localized(targetLang, isFemale,
                        "Ji Boss, maine YouTube khol kar $query search kar diya hai.",
                        "जी बॉस, मैंने यूट्यूब खोलकर $query सर्च कर दिया है।",
                        "Done Boss, I opened YouTube and searched for $query.",
                        "Ji Boss, maine YouTube khol kar $query search kar diya hai.")
                } else {
                    localized(targetLang, isFemale,
                        "Ji Boss, maine YouTube open kar diya hai.",
                        "जी बॉस, मैंने यूट्यूब खोल दिया है।",
                        "Done Boss, I opened YouTube.",
                        "Ji Boss, maine YouTube open kar diya hai.")
                }
            } else {
                localized(targetLang, isFemale,
                    "Boss, aapke phone mein YouTube app nahi mila.",
                    "बॉस, आपके फ़ोन में यूट्यूब ऐप नहीं मिला।",
                    "Boss, I could not find the YouTube app on your phone.",
                    "Boss, aapke phone mein YouTube app nahi mila.")
            }
            return FastCommandResult(
                handled = true,
                replyText = msg,
                toolSummary = if (query.isNotBlank()) "YouTube search: $query" else "Opened YouTube"
            )
        }

        // 4. Direct Calling with Confirmation Card ("meri behan ko call lagao", "call mom")
        val isCallIntent = Regex("\\b(call|phone\\s+lagao|call\\s+lagao|call\\s+karo|dial|कॉल|फोन\\s+लगाओ)\\b")
            .containsMatchIn(lower) && !lower.contains("recall")
        if (isCallIntent) {
            val recipientRaw = lower
                .replace(Regex("(meri|mera|mere|my|please|abhi|zara|ko|to|call|lagao|laga|karo|kr|phone|dial|कॉल|फोन|लगाओ|को|मेरी|मेरा|मेरे)"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (recipientRaw.isNotBlank() && recipientRaw.length <= 40) {
                val contact = deviceActions.lookupContactPhone(recipientRaw)
                val resolvedName = contact?.first ?: recipientRaw.replaceFirstChar { it.uppercaseChar() }
                val resolvedNumber = contact?.second ?: recipientRaw
                val msg = if (contact != null) {
                    localized(targetLang, isFemale,
                        "Ji Boss, mujhe $resolvedName mil ${if (isFemale) "gayi" else "gaya"} hain. Confirm kijiye toh main call laga ${if (isFemale) "dungi" else "dunga"}.",
                        "जी बॉस, मुझे $resolvedName का नंबर मिल गया है। पुष्टि करें तो मैं कॉल लगा ${if (isFemale) "दूँगी" else "दूँगा"}।",
                        "Boss, I found $resolvedName. Please confirm to place the call.",
                        "Ji Boss, mujhe $resolvedName ka number mil gaya hai. Confirm kijiye toh main call mila ${if (isFemale) "dungi" else "dunga"}.")
                } else {
                    localized(targetLang, isFemale,
                        "Boss, $resolvedName ke naam se contact card ready hai. Number check karke confirm kijiye call lagane ke liye (Contacts permission bhi allow rakhein).",
                        "बॉस, $resolvedName के लिए कॉल कन्फ़र्मेशन तैयार है। नंबर जांचकर पुष्टि करें (कॉन्टैक्ट्स अनुमति आवश्यक है)।",
                        "Boss, I prepared a call confirmation for $resolvedName. Please grant Contacts permission or verify the number before calling.",
                        "Boss, $resolvedName ke liye call confirmation ready hai. Number confirm kijiye.")
                }
                return FastCommandResult(
                    handled = true,
                    replyText = msg,
                    toolSummary = "Prepared call confirmation",
                    pendingCallRecipient = resolvedName,
                    pendingCallNumber = resolvedNumber,
                    pendingChannel = "call"
                )
            }
        }

        // 5. Alarm parsing ("subah 7 baje alarm lagao", "set alarm for 6:30 am")
        if (lower.contains("alarm") || lower.contains("अलार्म")) {
            val parsed = parseAlarmTime(lower)
            if (parsed != null) {
                val (hour, minute) = parsed
                val ok = appControl.setAlarm(hour, minute, "JUNAID AI Alarm")
                val timeStr = String.format("%02d:%02d", hour, minute)
                val msg = if (ok) {
                    localized(targetLang, isFemale,
                        "Ji Boss, maine $timeStr ka alarm open kar diya hai.",
                        "जी बॉस, मैंने $timeStr का अलार्म सेट कर दिया है।",
                        "Done Boss, I opened your Clock app to set an alarm for $timeStr.",
                        "Ji Boss, maine $timeStr ka alarm set kar diya hai.")
                } else {
                    localized(targetLang, isFemale,
                        "Boss, Clock app alarm launch nahi ho saka.",
                        "बॉस, क्लॉक अलार्म खुल नहीं सका।",
                        "Boss, I could not open the Clock app for the alarm.",
                        "Boss, Clock alarm nahi khul saka.")
                }
                return FastCommandResult(handled = true, replyText = msg, toolSummary = "Alarm $timeStr")
            }
        }

        // 6. Accessibility Global Controls (Home / Back / Recents / Notifications / Scroll)
        val hasNavVerb = lower.contains("go ") || lower.contains("jao") || lower.contains("jaye") ||
            lower.contains("kholo") || lower.contains("open") || lower.contains("scroll") ||
            lower.contains("नीचे") || lower.contains("ऊपर") || lower.contains("होम") || lower.contains("बैक")
        if (hasNavVerb || lower == "home" || lower == "back" || lower == "scroll down" || lower == "scroll up") {
            val globalAction = when {
                lower == "home" || lower.contains("home screen") || lower.contains("home jao") || lower.contains("go home") || lower.contains("होम") -> "home"
                lower == "back" || lower.contains("go back") || lower.contains("back jao") || lower.contains("peeche jao") || lower.contains("बैक") -> "back"
                lower.contains("recents") || lower.contains("recent apps") -> "recents"
                lower.contains("notification") && (lower.contains("shade") || lower.contains("panel") || lower.contains("kholo") || lower.contains("open")) -> "notifications"
                lower.contains("scroll down") || lower.contains("neeche scroll") || lower.contains("नीचे स्क्रॉल") -> "scroll_down"
                lower.contains("scroll up") || lower.contains("upar scroll") || lower.contains("ऊपर स्क्रॉल") -> "scroll_up"
                else -> null
            }
            if (globalAction != null) {
                val svc = JunaidAccessibilityService.instance
                if (svc == null) {
                    appControl.openAccessibilitySettings()
                    return FastCommandResult(
                        handled = true,
                        replyText = localized(targetLang, isFemale,
                            "Boss, screen control ke liye 'JUNAID AI Screen Automation' Accessibility permission chahiye. Maine Settings khol di hai.",
                            "बॉस, स्क्रीन कंट्रोल के लिए एक्सेसिबिलिटी अनुमति चालू करें। मैंने सेटिंग्स खोल दी है।",
                            "Boss, please enable 'JUNAID AI Screen Automation' in Accessibility Settings for screen control. I opened Settings for you.",
                            "Boss, screen control ke liye Accessibility permission on kijiye. Maine Settings khol di hai."),
                        toolSummary = "Accessibility permission needed"
                    )
                }
                val ok = when (globalAction) {
                    "home" -> svc.goHome()
                    "back" -> svc.goBack()
                    "recents" -> svc.openRecents()
                    "notifications" -> svc.openNotifications()
                    "scroll_down" -> svc.scrollScreen(forward = true)
                    "scroll_up" -> svc.scrollScreen(forward = false)
                    else -> false
                }
                val msg = if (ok) {
                    localized(targetLang, isFemale,
                        "Ji Boss, maine $globalAction kar diya hai.",
                        "जी बॉस, मैंने यह कर दिया है।",
                        "Done Boss, executed $globalAction.",
                        "Ji Boss, maine $globalAction kar diya hai.")
                } else {
                    localized(targetLang, isFemale,
                        "Boss, abhi screen par yeh action complete nahi ho saka.",
                        "बॉस, अभी स्क्रीन पर यह एक्शन पूरा नहीं हो सका।",
                        "Boss, that screen action could not be completed right now.",
                        "Boss, abhi yeh action complete nahi ho saka.")
                }
                return FastCommandResult(handled = true, replyText = msg, toolSummary = "Screen: $globalAction")
            }
        }

        // 7. System Settings shortcuts ("wifi kholo", "bluetooth settings", "display settings")
        val settingTarget = when {
            lower.contains("wifi") || lower.contains("wi-fi") || lower.contains("वाईफाई") -> "wifi"
            lower.contains("bluetooth") || lower.contains("ब्लूटूथ") -> "bluetooth"
            lower.contains("airplane") || lower.contains("flight mode") -> "airplane"
            lower.contains("brightness") || lower.contains("display setting") -> "display"
            lower.contains("battery setting") -> "battery"
            lower.contains("location setting") || lower.contains("gps setting") -> "location"
            lower.contains("accessibility") -> "accessibility"
            lower == "settings" || lower.contains("settings kholo") || lower.contains("open settings") || lower.contains("सेटिंग्स खोलो") -> "system"
            else -> null
        }
        if (settingTarget != null && hasOpenOrControlWord(lower)) {
            val ok = appControl.openSystemSetting(settingTarget)
            return FastCommandResult(
                handled = true,
                replyText = if (ok) {
                    localized(targetLang, isFemale,
                        "Ji Boss, maine $settingTarget settings khol di hain.",
                        "जी बॉस, मैंने $settingTarget सेटिंग्स खोल दी हैं।",
                        "Done Boss, I opened $settingTarget settings.",
                        "Ji Boss, maine $settingTarget settings khol di hain.")
                } else {
                    localized(targetLang, isFemale,
                        "Boss, $settingTarget settings open nahi ho sakin.",
                        "बॉस, $settingTarget सेटिंग्स नहीं खुल सकीं।",
                        "Boss, I could not open $settingTarget settings.",
                        "Boss, $settingTarget settings nahi khul sakin.")
                },
                toolSummary = "Opened $settingTarget settings"
            )
        }

        // 8. Google Search / Direct App Launches ("Chrome kholo", "Gmail kholo", "Maps me Sopore dikhao", "WhatsApp kholo")
        if (!hasOpenOrControlWord(lower)) {
            return FastCommandResult(handled = false)
        }

        if (lower.contains("google search") || (lower.contains("google") && lower.contains("search"))) {
            val query = extractSearchQuery(lower, listOf("google search", "google", "गूगल"))
            val ok = appControl.openGoogleSearch(query)
            return FastCommandResult(
                handled = true,
                replyText = if (ok) {
                    localized(targetLang, isFemale,
                        "Ji Boss, maine Google par ${query.ifBlank { "search" }} khol diya hai.",
                        "जी बॉस, मैंने गूगल पर ${query.ifBlank { "सर्च" }} खोल दिया है।",
                        "Done Boss, I opened Google Search${if (query.isNotBlank()) " for $query" else ""}.",
                        "Ji Boss, maine Google par ${query.ifBlank { "search" }} khol diya hai.")
                } else {
                    localized(targetLang, isFemale,
                        "Boss, Google Search launch nahi ho saka.",
                        "बॉस, गूगल सर्च खुल नहीं सका।",
                        "Boss, I could not launch Google Search.",
                        "Boss, Google Search nahi khul saka.")
                },
                toolSummary = if (query.isNotBlank()) "Google Search: $query" else "Google Search"
            )
        }

        val appMatch: Pair<String, String?>? = when {
            lower.contains("google maps") || lower.contains("maps") || lower.contains("मैप्स") -> {
                val place = extractSearchQuery(lower, listOf("google maps", "maps", "मैप्स"))
                "Maps" to place.ifBlank { null }
            }
            lower.contains("play store") || lower.contains("playstore") || lower.contains("प्ले स्टोर") -> {
                val q = extractSearchQuery(lower, listOf("play store", "playstore", "प्ले स्टोर"))
                "Play Store" to q.ifBlank { null }
            }
            lower.contains("chrome") || lower.contains("क्रोम") -> "Chrome" to null
            lower.contains("gmail") || lower.contains("जीमेल") -> "Gmail" to null
            lower.contains("calendar") || lower.contains("कैलेंडर") -> "Calendar" to null
            lower.contains("drive") || lower.contains("ड्राइव") -> "Drive" to null
            lower.contains("photos") || lower.contains("gallery") || lower.contains("फोटो") -> "Photos" to null
            lower.contains("contacts") || lower.contains("कॉन्टैक्ट्स") -> "Contacts" to null
            lower.contains("whatsapp") || lower.contains("व्हाट्सएप") -> "WhatsApp" to null
            lower.contains("instagram") || lower.contains("insta") || lower.contains("इंस्टाग्राम") -> "Instagram" to null
            lower.contains("telegram") -> "Telegram" to null
            lower.contains("spotify") -> "Spotify" to null
            lower.contains("camera") || lower.contains("कैमरा") -> "Camera" to null
            lower.contains("facebook") -> "Facebook" to null
            lower.contains("snapchat") -> "Snapchat" to null
            lower.contains("calculator") || lower.contains("कैलकुलेटर") -> "Calculator" to null
            lower.contains("clock") -> "Clock" to null
            else -> null
        }

        if (appMatch != null) {
            val (appName, query) = appMatch
            val ok = appControl.openAppByName(appName, query)
            val label = if (!query.isNullOrBlank()) "$appName ($query)" else appName
            return FastCommandResult(
                handled = true,
                replyText = if (ok) {
                    localized(targetLang, isFemale,
                        "Ji Boss, maine $label khol diya hai.",
                        "जी बॉस, मैंने $label खोल दिया है।",
                        "Done Boss, I opened $label.",
                        "Ji Boss, maine $label khol diya hai.")
                } else {
                    localized(targetLang, isFemale,
                        "Boss, $appName aapke phone mein installed nahi mila.",
                        "बॉस, आपके फ़ोन में $appName इंस्टॉल नहीं मिला।",
                        "Boss, I could not find $appName installed on your phone.",
                        "Boss, $appName aapke phone mein installed nahi mila.")
                },
                toolSummary = if (ok) "Opened $label" else "$appName not found"
            )
        }

        return FastCommandResult(handled = false)
    }

    private fun hasOpenOrControlWord(lower: String): Boolean {
        return Regex("\\b(open|launch|start|kholo|khol|chalu|chalao|dikhao|search|navigate|on|off|खोलो|खोल|चालू|चलाओ|दिखाओ|सर्च)\\b")
            .containsMatchIn(lower)
    }

    private fun extractSearchQuery(lower: String, appTokens: List<String>): String {
        var s = lower
        appTokens.forEach { s = s.replace(it, " ") }
        s = s.replace(
            Regex("\\b(open|launch|and|aur|search|karo|kr|kholo|khol|mein|me|pe|par|dikhao|show|find|for|on|in|play|chalao|video|खोलो|खोलकर|और|सर्च|करो|पर|में|दिखाओ|चलाओ)\\b"),
            " "
        )
        return s.replace(Regex("\\s+"), " ").trim()
    }

    private fun parseAlarmTime(lower: String): Pair<Int, Int>? {
        val m = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.)?").find(lower) ?: return null
        var hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: 0
        val mer = m.groupValues[3].replace(".", "").lowercase()
        val isEvening = mer == "pm" || lower.contains("shaam") || lower.contains("raat") || lower.contains("dopahar") ||
            lower.contains("शाम") || lower.contains("रात")
        val isMorning = mer == "am" || lower.contains("subah") || lower.contains("सुबह")
        if (isEvening && hour in 1..11) hour += 12
        if (isMorning && hour == 12) hour = 0
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    private fun localized(
        target: LanguageResolver.TargetLanguage,
        isFemale: Boolean,
        hinglish: String,
        hindi: String,
        english: String,
        urdu: String
    ): String {
        return when (target) {
            LanguageResolver.TargetLanguage.HINGLISH -> hinglish
            LanguageResolver.TargetLanguage.HINDI -> hindi
            LanguageResolver.TargetLanguage.ENGLISH -> english
            LanguageResolver.TargetLanguage.URDU -> urdu
            LanguageResolver.TargetLanguage.ARABIC -> english
        }
    }
}
