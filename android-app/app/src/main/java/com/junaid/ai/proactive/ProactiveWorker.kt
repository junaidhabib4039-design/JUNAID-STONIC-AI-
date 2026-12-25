package com.junaid.ai.proactive

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.junaid.ai.JunaidApplication
import com.junaid.ai.MainActivity
import com.junaid.ai.data.local.JunaidDatabase
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Module 07: Proactive AI Check-In Engine.
 * Respects quiet hours and only surfaces genuine unfinished projects or upcoming reminders.
 */
class ProactiveWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = JunaidDatabase.getInstance(applicationContext)
        val prefs = db.preferenceDao().getAllOnce().associate { it.key to it.value }

        val freq = prefs["proactive_frequency"] ?: "balanced"
        if (freq == "off") return Result.success()

        val quietEnabled = (prefs["quiet_hours_enabled"] ?: "true") == "true"
        if (quietEnabled && isQuietHour(prefs["quiet_start"] ?: "23:00", prefs["quiet_end"] ?: "07:00")) {
            return Result.success()
        }

        val upcoming = db.reminderDao().getActive().firstOrNull()
        val pendingTask = db.productivityDao().getPending().firstOrNull()

        val message = when {
            upcoming != null -> "Ji Boss, waqt yaad dilana tha: ${upcoming.title}"
            pendingTask != null -> "Ji Boss, aapne yeh kaam mukammal kiya? (${pendingTask.title})"
            else -> "Boss, main background mein aapke baare mein soch raha tha—aaj aapka din kaisa raha? Sab theek hai na?"
        }

        val intent = Intent(applicationContext, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            applicationContext,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = NotificationCompat.Builder(applicationContext, JunaidApplication.CHANNEL_PROACTIVE)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("JUNAID AI · Ji Boss")
            .setContentText(message)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        nm.notify(4201, notification)
        return Result.success()
    }

    private fun isQuietHour(start: String, end: String): Boolean {
        val now = Calendar.getInstance()
        val curMins = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val s = parseMins(start, 23 * 60)
        val e = parseMins(end, 7 * 60)
        return if (s <= e) curMins in s..e else (curMins >= s || curMins <= e)
    }

    private fun parseMins(hhmm: String, fallback: Int): Int {
        val parts = hhmm.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return fallback
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return fallback
        return h * 60 + m
    }

    companion object {
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<ProactiveWorker>(6, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "junaid_proactive_checkin",
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }
    }
}
