package com.junaid.ai.integrations

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.junaid.ai.JunaidApplication
import com.junaid.ai.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.coroutines.resume

/**
 * Modules 18, 19, 20, 21 & 22:
 * - Confirmed SMS / WhatsApp message drafting
 * - Contact lookup & confirmed Calls
 * - Web page text retrieval
 * - Permission-gated Location & Maps Navigation
 * - AlarmManager exact Reminders
 */
class DeviceActionsManager(private val context: Context) {

    private val httpClient = OkHttpClient()

    fun lookupContactPhone(queryName: String): Pair<String, String>? {
        val matches = lookupContacts(queryName, limit = 1)
        return matches.firstOrNull()
    }

    fun lookupContacts(queryName: String, limit: Int = 5): List<Pair<String, String>> {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        if (!granted) return emptyList()

        val cleaned = queryName.trim()
        if (cleaned.isEmpty()) return emptyList()

        val candidates = expandRelationAliases(cleaned)
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val found = linkedMapOf<String, String>()
        for (term in candidates) {
            runCatching {
                context.contentResolver.query(
                    uri,
                    projection,
                    "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                    arrayOf("%$term%"),
                    "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
                )?.use { cursor ->
                    while (cursor.moveToNext() && found.size < limit) {
                        val name = cursor.getString(0).orEmpty()
                        val number = cursor.getString(1).orEmpty()
                        if (name.isNotBlank() && number.isNotBlank() && !found.containsKey(name)) {
                            found[name] = number
                        }
                    }
                }
            }
            if (found.size >= limit) break
        }
        return found.entries.map { it.key to it.value }
    }

    private fun expandRelationAliases(raw: String): List<String> {
        val lower = raw.lowercase()
            .replace("meri ", "")
            .replace("mera ", "")
            .replace("mere ", "")
            .replace("ko ", "")
            .trim()
        val aliases = mutableListOf(raw.trim(), lower)
        when {
            lower.contains("behan") || lower.contains("behen") || lower.contains("sister") || lower.contains("did") || lower.contains("baji") || lower.contains("aapi") ->
                aliases.addAll(listOf("Sister", "Behan", "Behen", "Didi", "Baji", "Aapi"))
            lower.contains("bhai") || lower.contains("brother") || lower.contains("bhaiya") ->
                aliases.addAll(listOf("Brother", "Bhai", "Bhaiya"))
            lower.contains("ammi") || lower.contains("maa") || lower.contains("mom") || lower.contains("mother") || lower.contains("mummy") ->
                aliases.addAll(listOf("Mom", "Mother", "Ammi", "Mummy", "Maa"))
            lower.contains("abbu") || lower.contains("papa") || lower.contains("dad") || lower.contains("father") || lower.contains("baba") ->
                aliases.addAll(listOf("Dad", "Father", "Abbu", "Papa", "Baba"))
            lower.contains("dost") || lower.contains("friend") ->
                aliases.addAll(listOf("Friend", "Dost"))
        }
        return aliases.filter { it.isNotBlank() }.distinct()
    }

    /**
     * Places a phone call strictly AFTER user confirmation.
     * Uses ACTION_CALL when CALL_PHONE permission is granted; safely falls back to ACTION_DIAL otherwise.
     */
    fun placePhoneCall(phoneNumber: String): Boolean {
        val clean = phoneNumber.trim()
        if (clean.isEmpty()) return false
        val hasCallPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:${Uri.encode(clean)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            openDialerWithNumber(clean)
            true
        }
    }

    fun openDialerWithNumber(phoneNumber: String) {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(phoneNumber)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openSmsComposer(phoneNumber: String, body: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phoneNumber)}")).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openWhatsAppDraft(phoneNumberOrEmpty: String, body: String) {
        val url = if (phoneNumberOrEmpty.isNotBlank()) {
            "https://wa.me/${phoneNumberOrEmpty.filter { it.isDigit() }}?text=${Uri.encode(body)}"
        } else {
            "https://wa.me/?text=${Uri.encode(body)}"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openMapsNavigation(destination: String) {
        val uri = Uri.parse("google.navigation:q=${Uri.encode(destination)}")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            val browserIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/search/?api=1&query=${Uri.encode(destination)}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(browserIntent)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(): Result<Location> {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            return Result.failure(SecurityException("Location permission not granted."))
        }
        val fused = LocationServices.getFusedLocationProviderClient(context)
        return suspendCancellableCoroutine { cont ->
            fused.lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null) cont.resume(Result.success(loc))
                    else cont.resume(Result.failure(IllegalStateException("Location unavailable right now.")))
                }
                .addOnFailureListener { err ->
                    cont.resume(Result.failure(err))
                }
        }
    }

    suspend fun fetchWebPageSnippet(url: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val html = resp.body?.string().orEmpty()
                html.replace(Regex("<[^>]*>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(4000)
            }
        }
    }

    fun scheduleReminderAlarm(id: Long, title: String, triggerAtMillis: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("reminder_id", id.toInt())
            putExtra("reminder_title", title)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }
    }

    fun cancelReminderAlarm(id: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pi)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("reminder_id", 2001)
        val title = intent.getStringExtra("reminder_title") ?: "JUNAID AI Reminder"

        val openPi = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = NotificationCompat.Builder(context, JunaidApplication.CHANNEL_REMINDERS)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("JUNAID AI Reminder")
            .setContentText(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .build()
        nm.notify(id, notification)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            com.junaid.ai.proactive.ProactiveWorker.schedule(context)
        }
    }
}
