package com.junaid.ai.automation

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings

/**
 * Module 16: Universal Native App Control Manager.
 * Opens YouTube in the native YouTube app (NEVER browser) and resolves ANY installed Android app.
 */
class AppControlManager(private val context: Context) {

    fun openAppByName(name: String, searchQuery: String? = null): Boolean {
        val lower = name.trim().lowercase()

        if (lower.contains("youtube")) {
            return if (!searchQuery.isNullOrBlank()) {
                openYouTubeSearch(searchQuery)
            } else {
                launchPackage("com.google.android.youtube")
            }
        }

        if (lower.contains("google search") || lower == "search") {
            return openGoogleSearch(searchQuery.orEmpty())
        }
        if (lower.contains("wifi") || lower.contains("wi-fi")) {
            return openSystemSetting("wifi")
        }
        if (lower.contains("bluetooth")) {
            return openSystemSetting("bluetooth")
        }
        if (lower.contains("display") || lower.contains("brightness")) {
            return openSystemSetting("display")
        }
        if (lower.contains("sound") || lower.contains("volume")) {
            return openSystemSetting("sound")
        }
        if (lower.contains("battery")) {
            return openSystemSetting("battery")
        }
        if (lower.contains("airplane") || lower.contains("flight mode")) {
            return openSystemSetting("airplane")
        }
        if (lower.contains("settings")) {
            return openSystemSetting("system")
        }
        if (lower.contains("camera")) {
            return startSafe(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) ||
                launchPackage(findInstalledPackageByLabel("camera") ?: "")
        }

        val packageName = when {
            lower.contains("chrome") -> "com.android.chrome"
            lower.contains("whatsapp") -> "com.whatsapp"
            lower.contains("instagram") || lower.contains("insta") -> "com.instagram.android"
            lower.contains("telegram") -> "org.telegram.messenger"
            lower.contains("facebook") || lower == "fb" -> "com.facebook.katana"
            lower.contains("snapchat") -> "com.snapchat.android"
            lower.contains("spotify") -> "com.spotify.music"
            lower.contains("maps") -> "com.google.android.apps.maps"
            lower.contains("gmail") || lower.contains("mail") -> "com.google.android.gm"
            lower.contains("play store") || lower == "playstore" -> "com.android.vending"
            lower.contains("calendar") -> "com.google.android.calendar"
            lower.contains("drive") -> "com.google.android.apps.docs"
            lower.contains("photos") || lower.contains("gallery") -> "com.google.android.apps.photos"
            lower.contains("contacts") -> "com.google.android.contacts"
            lower.contains("phone") || lower.contains("dialer") -> "com.google.android.dialer"
            lower.contains("message") || lower.contains("sms") -> "com.google.android.apps.messaging"
            else -> findInstalledPackageByLabel(lower)
        } ?: findInstalledPackageByLabel(lower) ?: return false

        if (packageName == "com.google.android.apps.maps" && !searchQuery.isNullOrBlank()) {
            val mapIntent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(searchQuery)}")).apply {
                setPackage("com.google.android.apps.maps")
            }
            if (startSafe(mapIntent)) return true
        }

        if (packageName == "com.android.vending" && !searchQuery.isNullOrBlank()) {
            val storeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=${Uri.encode(searchQuery)}")).apply {
                setPackage("com.android.vending")
            }
            if (startSafe(storeIntent)) return true
        }

        return launchPackage(packageName) ||
            (findInstalledPackageByLabel(lower)?.let { launchPackage(it) } ?: false)
    }

    /**
     * Opens YouTube strictly inside the native YouTube app (`com.google.android.youtube`), NEVER in a web browser.
     */
    fun openYouTubeSearch(query: String): Boolean {
        val clean = query.trim()
        if (clean.isEmpty()) return launchPackage("com.google.android.youtube")

        // 1. Native YouTube ACTION_SEARCH intent (jumps straight into in-app search results)
        val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra("query", clean)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (startSafe(searchIntent)) return true

        // 2. Native vnd.youtube deep link locked to com.google.android.youtube
        val vndIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("vnd.youtube://results?search_query=${Uri.encode(clean)}")
        ).apply {
            setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (startSafe(vndIntent)) return true

        // 3. HTTPS app link explicitly locked to com.google.android.youtube (never browser)
        val appLinkIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(clean)}")
        ).apply {
            setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (startSafe(appLinkIntent)) return true

        // 4. Fallback: launch native YouTube app so Accessibility search can enter the query
        return launchPackage("com.google.android.youtube")
    }

    fun openWebUrl(url: String): Boolean {
        val normalized = if (url.startsWith("http")) url else "https://$url"
        return startSafe(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
    }

    fun openGoogleSearch(query: String): Boolean {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return launchPackage("com.google.android.googlequicksearchbox") ||
                openWebUrl("https://www.google.com")
        }
        val webSearch = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(SearchManager.QUERY, clean)
        }
        return startSafe(webSearch) || openWebUrl("https://www.google.com/search?q=${Uri.encode(clean)}")
    }

    fun openSystemSetting(settingType: String): Boolean {
        val action = when (settingType.trim().lowercase()) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display", "brightness", "screen" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "volume", "audio" -> Settings.ACTION_SOUND_SETTINGS
            "battery", "power" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "airplane", "flight" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "location", "gps" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "apps", "applications" -> Settings.ACTION_APPLICATION_SETTINGS
            "notifications", "notification" -> Settings.ACTION_APP_NOTIFICATION_SETTINGS
            "date", "time" -> Settings.ACTION_DATE_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action)
        if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) {
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        return startSafe(intent) || startSafe(Intent(Settings.ACTION_SETTINGS))
    }

    fun setAlarm(hour: Int, minute: Int, label: String = "JUNAID AI Alarm"): Boolean {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, h)
            putExtra(AlarmClock.EXTRA_MINUTES, m)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "JUNAID AI Alarm" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        return startSafe(intent)
    }

    fun isPackageInstalled(packageName: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }

    fun openAccessibilitySettings() {
        startSafe(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openAutofillSettings() {
        startSafe(
            Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:${context.packageName}"))
        )
    }

    /**
     * Real device flashlight/torch control via Android CameraManager.
     */
    fun setFlashlight(enable: Boolean): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING)
                hasFlash && facing == android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull() ?: return@runCatching false
            cm.setTorchMode(cameraId, enable)
            true
        }.getOrDefault(false)
    }

    /**
     * Real media volume adjustment via Android AudioManager.
     */
    fun adjustMediaVolume(increase: Boolean): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val dir = if (increase) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER
            am.adjustStreamVolume(
                android.media.AudioManager.STREAM_MUSIC,
                dir,
                android.media.AudioManager.FLAG_SHOW_UI
            )
            true
        }.getOrDefault(false)
    }

    fun muteMediaVolume(): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            am.adjustStreamVolume(
                android.media.AudioManager.STREAM_MUSIC,
                android.media.AudioManager.ADJUST_MUTE,
                android.media.AudioManager.FLAG_SHOW_UI
            )
            true
        }.getOrDefault(false)
    }

    /**
     * Opens Gmail (or default email app) composer directly via official mailto: Intent.
     */
    fun openGmailCompose(to: String = "", subject: String = "", body: String = ""): Boolean {
        val mailUri = Uri.parse("mailto:${Uri.encode(to.trim())}")
        val intent = Intent(Intent.ACTION_SENDTO, mailUri).apply {
            setPackage("com.google.android.gm")
            if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body)
        }
        if (startSafe(intent)) return true
        val fallback = Intent(Intent.ACTION_SENDTO, mailUri).apply {
            if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body)
        }
        return startSafe(fallback)
    }

    /**
     * Opens Google Calendar event creation form directly via official CalendarContract.ACTION_INSERT Intent.
     */
    fun openCalendarAddEvent(title: String = "", description: String = "", location: String = ""): Boolean {
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = android.provider.CalendarContract.Events.CONTENT_URI
            if (title.isNotBlank()) putExtra(android.provider.CalendarContract.Events.TITLE, title)
            if (description.isNotBlank()) putExtra(android.provider.CalendarContract.Events.DESCRIPTION, description)
            if (location.isNotBlank()) putExtra(android.provider.CalendarContract.Events.EVENT_LOCATION, location)
        }
        return startSafe(intent) || launchPackage("com.google.android.calendar")
    }

    private fun launchPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val launch = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return startSafe(launch)
    }

    private fun startSafe(intent: Intent): Boolean {
        return runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun findInstalledPackageByLabel(query: String): String? {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        // Exact label match first, then substring match on label or package name
        for (info in apps) {
            val label = info.loadLabel(pm).toString().lowercase()
            if (label == query) return info.activityInfo.packageName
        }
        for (info in apps) {
            val label = info.loadLabel(pm).toString().lowercase()
            val pkg = info.activityInfo.packageName.lowercase()
            if (label.contains(query) || pkg.contains(query)) return info.activityInfo.packageName
        }
        return null
    }
}
