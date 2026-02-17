package com.docnest.app

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.absoluteValue

/**
 * FULLY LOCAL reminders + notifications.
 *
 * Strategy:
 * 1) Always schedule DAILY_TICK (inexact repeating) at 09:00 -> reliable across versions.
 * 2) Also attempt per-doc exact alarms when allowed (best effort).
 * 3) Receiver fires notification only once per reminder-key using SharedPreferences fired set.
 */
object RemindersScheduler {

    private const val PREFS = "dn_reminders_prefs"
    private const val K_FIRED_SET = "fired_keys_set"

    private const val CHANNEL_ID = "dn_reminders"
    private const val CHANNEL_NAME = "DocNest Reminders"
    private const val CHANNEL_DESC = "Expiry and due reminders"

    private const val ACTION_DAILY_TICK = "com.docnest.app.ACTION_DAILY_TICK"
    private const val ACTION_DOC_REMINDER = "com.docnest.app.ACTION_DOC_REMINDER"

    // Notify offsets before expiry (days)
    private val EXPIRY_OFFSETS_DAYS = intArrayOf(30, 7, 1, 0)
    // Additional hour-level offsets (same-day granularity); requires exact alarms to be meaningful
    private val EXPIRY_OFFSETS_HOURS = intArrayOf(5, 1)

    // ---------- Public API ----------

    fun onDocsChanged(context: Context) {
        val appCtx = context.applicationContext
        ensureChannel(appCtx)
        scheduleDailyTick(appCtx)
        schedulePerDocAlarmsBestEffort(appCtx)
        scheduleResyncWorker(appCtx)
    }

    fun rescheduleAll(context: Context) {
        onDocsChanged(context)
    }

    fun scheduleResyncWorker(context: Context) {
        // Periodic safety net so OEMs killing alarms still get at least one check
        val wm = androidx.work.WorkManager.getInstance(context)
        val req = androidx.work.PeriodicWorkRequestBuilder<ReminderResyncWorker>(
            6, java.util.concurrent.TimeUnit.HOURS,
            1, java.util.concurrent.TimeUnit.HOURS // flex
        ).setInitialDelay(15, java.util.concurrent.TimeUnit.MINUTES) // avoid immediate burst
            .addTag("reminders_resync")
            .build()
        wm.enqueueUniquePeriodicWork(
            "dn_reminders_resync",
            androidx.work.ExistingPeriodicWorkPolicy.UPDATE,
            req
        )
    }

    // ---------- Core scheduling ----------

    private fun scheduleDailyTick(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = nextNineAmMs()
        val pi = dailyTickPendingIntent(context)

        am.cancel(pi)

        am.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            triggerAt,
            AlarmManager.INTERVAL_DAY,
            pi
        )
    }

    private fun schedulePerDocAlarmsBestEffort(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val wm = WorkManager.getInstance(context)
        val reminders = scanExpiryReminders(context)
        val now = System.currentTimeMillis()
        val sixHoursMs = 6 * 60 * 60 * 1000L
        val todayIso = todayIso()

        // Cancel existing per-doc alarms (deterministic request codes)
        for (r in reminders) {
            for (offset in EXPIRY_OFFSETS_DAYS) {
                val pi = docReminderPendingIntent(context, r.docId, r.title, r.dateIso, r.kind, offset, null)
                am.cancel(pi)
            }
            for (h in EXPIRY_OFFSETS_HOURS) {
                val pi = docReminderPendingIntent(context, r.docId, r.title, r.dateIso, r.kind, null, h)
                am.cancel(pi)
            }
        }

        val canExact = canScheduleExact(am)

        for (r in reminders) {
            for (offset in EXPIRY_OFFSETS_DAYS) {
                val triggerAt = computeTriggerMs(r.dateIso, offset) ?: continue
                if (triggerAt < System.currentTimeMillis()) continue

                val pi = docReminderPendingIntent(context, r.docId, r.title, r.dateIso, r.kind, offset, null)

                enqueueWorkBackup(wm, r, triggerAt, offset, null)

                try {
                    if (canExact) {
                        if (Build.VERSION.SDK_INT >= 23) {
                            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                        } else {
                            am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                        }
                    } else {
                        if (Build.VERSION.SDK_INT >= 23) {
                            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                        } else {
                            am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                        }
                    }
                } catch (_: SecurityException) {
                    // Exact alarms may be blocked on some Android versions. DAILY_TICK still works.
                } catch (_: Throwable) {
                    // Ignore; DAILY_TICK still works.
                }
            }
            for (h in EXPIRY_OFFSETS_HOURS) {
                val triggerAt = computeTriggerMsHours(r.dateIso, h) ?: continue
                if (triggerAt < System.currentTimeMillis()) continue

                val pi = docReminderPendingIntent(context, r.docId, r.title, r.dateIso, r.kind, null, h)

                enqueueWorkBackup(wm, r, triggerAt, null, h)

                try {
                    if (canExact) {
                        if (Build.VERSION.SDK_INT >= 23) {
                            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                        } else {
                            am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                        }
                    } else {
                        if (Build.VERSION.SDK_INT >= 23) {
                            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                        } else {
                            am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                        }
                    }
                } catch (_: SecurityException) {
                    // Exact alarms may be blocked on some Android versions. DAILY_TICK still works.
                } catch (_: Throwable) {
                    // Ignore; DAILY_TICK still works.
                }
            }

            // Catch-up: if an hour-level reminder should have fired within the last 6h, fire now.
            for (h in EXPIRY_OFFSETS_HOURS) {
                val triggerAt = computeTriggerMsHours(r.dateIso, h) ?: continue
                val key = firedKey(r.docId, r.kind, r.dateIso, firedLabel(null, h))
                if (triggerAt <= now && now - triggerAt <= 6 * 60 * 60 * 1000L && !isFired(context, key)) {
                    handleDocReminder(context, r.docId, r.title, r.kind, r.dateIso, 0, h)
                }
            }

            // If expiry is within next 6h, fire an immediate “now” notification to avoid OEM delays
            val expiryStart = parseIsoToCal(r.dateIso)?.apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }?.timeInMillis

            if (expiryStart != null && expiryStart >= now && expiryStart - now <= sixHoursMs) {
                val key = firedKey(r.docId, r.kind, r.dateIso, firedLabel(null, 0))
                if (!isFired(context, key)) {
                    handleDocReminder(context, r.docId, r.title, r.kind, r.dateIso, 0, 0)
                }
            }

            // If the upload is for a doc due today/tomorrow, fire the nearest reminder immediately
            // so users get an instant nudge instead of waiting for the 09:00 tick.
            val daysLeft = daysBetween(todayIso, r.dateIso)
            if (daysLeft != null && daysLeft <= 1 && daysLeft >= -1) {
                val urgentOffset = if (daysLeft <= 0) 0 else 1
                val key = firedKey(r.docId, r.kind, r.dateIso, firedLabel(urgentOffset, null))
                if (!isFired(context, key)) {
                    handleDocReminder(context, r.docId, r.title, r.kind, r.dateIso, urgentOffset, null)
                }
            }
        }
    }

    private fun canScheduleExact(am: AlarmManager): Boolean {
        return if (Build.VERSION.SDK_INT >= 31) {
            runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
        } else true
    }

    // ---------- Receiver logic ----------

    internal fun handleDailyTick(context: Context) {
        ensureChannel(context)

        val today = todayIso()
        val reminders = scanExpiryReminders(context)

        for (r in reminders) {
            var sentForDoc = false

            // Prefer the most urgent offset first to avoid burst of multiple notifications at once
            for (offset in EXPIRY_OFFSETS_DAYS.sorted()) {
                val key = firedKey(r.docId, r.kind, r.dateIso, firedLabel(offsetDays = offset, offsetHours = null))
                if (isFired(context, key)) continue

                val triggerDateIso = shiftIso(r.dateIso, -offset) ?: continue

                // Fire if trigger date is today or already passed (catch-up behavior)
                if (triggerDateIso <= today) {
                    val lateDays = daysBetween(triggerDateIso, today)
                    if (lateDays != null && lateDays > 60) continue

                    postNotification(
                        context = context,
                        docId = r.docId,
                        title = r.title,
                        kind = r.kind,
                        expiryIso = r.dateIso,
                        offsetDays = offset,
                        offsetHours = null
                    )
                    markFired(context, key)
                    sentForDoc = true
                    break // avoid multiple day-offset notifications in one tick
                }
            }

            if (sentForDoc) continue

            for (h in EXPIRY_OFFSETS_HOURS.sorted()) {
                val key = firedKey(r.docId, r.kind, r.dateIso, firedLabel(offsetDays = null, offsetHours = h))
                if (isFired(context, key)) continue

                val triggerAt = computeTriggerMsHours(r.dateIso, h) ?: continue
                if (triggerAt <= System.currentTimeMillis()) {
                    // catch-up if missed due to doze/OEM kill
                    val lateHours = ((System.currentTimeMillis() - triggerAt) / (60 * 60 * 1000L)).toInt()
                    if (lateHours <= 24) { // don't spam very old ones
                        postNotification(
                            context = context,
                            docId = r.docId,
                            title = r.title,
                            kind = r.kind,
                            expiryIso = r.dateIso,
                            offsetDays = null,
                            offsetHours = h
                        )
                        markFired(context, key)
                        break // only the nearest missed hour-level reminder
                    }
                }
            }
        }
    }

    internal fun handleDocReminder(
        context: Context,
        docId: String,
        title: String,
        kind: String,
        dateIso: String,
        offsetDays: Int,
        offsetHours: Int?
    ) {
        ensureChannel(context)

        val label = firedLabel(offsetDays, offsetHours)
        val key = firedKey(docId, kind, dateIso, label)
        if (isFired(context, key)) return

        postNotification(
            context = context,
            docId = docId,
            title = title,
            kind = kind,
            expiryIso = dateIso,
            offsetDays = offsetDays,
            offsetHours = offsetHours
        )
        markFired(context, key)
    }

    // ---------- Notifications ----------

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return

        val ch = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
            description = CHANNEL_DESC
            enableVibration(true)
            enableLights(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        nm.createNotificationChannel(ch)
    }

    private fun postNotification(
        context: Context,
        docId: String,
        title: String,
        kind: String,
        expiryIso: String,
        offsetDays: Int?,
        offsetHours: Int?
    ) {
        // Android 13+ requires runtime permission
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        // Debounce: prevent accidental multiple notifications in a short burst for the same doc
        if (shouldThrottle(context, docId)) return

        val prettyKind = when (kind) {
            "EXPIRY" -> "Expiry"
            "WARRANTY" -> "Warranty"
            else -> "Reminder"
        }

        val daysLeft = daysBetween(todayIso(), expiryIso) ?: 0
        val statusMsg = when {
            daysLeft < 0 -> "Expired ${kotlin.math.abs(daysLeft)} day(s) ago"
            daysLeft == 0 -> "Due today"
            daysLeft == 1 -> "Due tomorrow"
            else -> "Due in $daysLeft days"
        }

        // Mirror the message style shown in Documents/Reminders list
        val msg = "Expires on $expiryIso • $statusMsg"

        // ✅ Open document screen directly (LockedActivity will enforce vault unlock if needed)
        val launch = Intent(context, DocumentsSecureViewActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("DOC_ID", docId)
        }

        val contentPi = PendingIntent.getActivity(
            context,
            ("open:$docId").hashCode(),
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or pendingImmutableFlag()
        )

        val notifId = ("rem:$docId:$kind:$expiryIso:$offsetDays").hashCode().absoluteValue

        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_warning)
            .setContentTitle(title)
            .setContentText(msg)
            .setStyle(NotificationCompat.BigTextStyle().bigText(msg))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(contentPi)
            .build()

        NotificationManagerCompat.from(context).notify(notifId, n)
        recordNotified(context, docId)
    }

    private fun pendingImmutableFlag(): Int {
        return if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
    }

    // ---------- PendingIntents ----------

    private fun dailyTickPendingIntent(context: Context): PendingIntent {
        val i = Intent(context, ReminderReceiver::class.java).apply { action = ACTION_DAILY_TICK }
        return PendingIntent.getBroadcast(
            context,
            10001,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or pendingImmutableFlag()
        )
    }

    private fun docReminderPendingIntent(
        context: Context,
        docId: String,
        title: String,
        dateIso: String,
        kind: String,
        offsetDays: Int?,
        offsetHours: Int?
    ): PendingIntent {
        val i = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_DOC_REMINDER
            putExtra("docId", docId)
            putExtra("title", title)
            putExtra("dateIso", dateIso)
            putExtra("kind", kind)
            putExtra("offsetDays", offsetDays ?: -1)
            putExtra("offsetHours", offsetHours ?: -1)
        }
        val label = firedLabel(offsetDays, offsetHours)
        val reqCode = ("doc:$docId:$kind:$dateIso:$label").hashCode()
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or pendingImmutableFlag()
        )
    }

    // ---------- Fired keys (prevent duplicates) ----------

    private fun firedLabel(offsetDays: Int?, offsetHours: Int?): String {
        return when {
            offsetHours != null && offsetHours >= 0 -> "H$offsetHours"
            offsetDays != null -> "D$offsetDays"
            else -> "D0"
        }
    }

    private fun firedKey(docId: String, kind: String, dateIso: String, label: String): String {
        return "$docId|$kind|$dateIso|$label"
    }

    private const val MIN_NOTIFY_GAP_MS = 2 * 60 * 1000L
    private const val K_LAST_TS_PREFIX = "last_ts_"

    private fun shouldThrottle(context: Context, docId: String): Boolean {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = p.getLong("$K_LAST_TS_PREFIX$docId", 0L)
        return last != 0L && System.currentTimeMillis() - last < MIN_NOTIFY_GAP_MS
    }

    private fun recordNotified(context: Context, docId: String) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putLong("$K_LAST_TS_PREFIX$docId", System.currentTimeMillis()).apply()
    }

    private fun enqueueWorkBackup(
        wm: WorkManager,
        r: ExpiryReminder,
        triggerAt: Long,
        offsetDays: Int?,
        offsetHours: Int?
    ) {
        val delay = triggerAt - System.currentTimeMillis()
        if (delay <= 0) return

        val input = Data.Builder()
            .putString("docId", r.docId)
            .putString("title", r.title)
            .putString("kind", r.kind)
            .putString("dateIso", r.dateIso)
            .putInt("offsetDays", offsetDays ?: -1)
            .putInt("offsetHours", offsetHours ?: -1)
            .build()

        val label = firedLabel(offsetDays, offsetHours)
        val work = OneTimeWorkRequestBuilder<ReminderFireWorker>()
            .setInitialDelay(delay, java.util.concurrent.TimeUnit.MILLISECONDS)
            .addTag("rem:$label:${r.docId}")
            .setInputData(input)
            .build()

        wm.enqueueUniqueWork(
            "rem_${r.docId}_${label}",
            ExistingWorkPolicy.REPLACE,
            work
        )
    }

    private fun isFired(context: Context, key: String): Boolean {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val set = p.getStringSet(K_FIRED_SET, emptySet()) ?: emptySet()
        return set.contains(key)
    }

    // ✅ FIXED: no takeLast on Set
    private fun markFired(context: Context, key: String) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val set = (p.getStringSet(K_FIRED_SET, emptySet()) ?: emptySet()).toMutableSet()
        if (set.add(key)) {
            if (set.size > 2000) {
                val trimmed = set.toList().sorted().takeLast(1500).toSet()
                p.edit().putStringSet(K_FIRED_SET, trimmed).apply()
            } else {
                p.edit().putStringSet(K_FIRED_SET, set).apply()
            }
        }
    }

    // ---------- Scanning secure_docs ----------

    data class ExpiryReminder(
        val docId: String,
        val title: String,
        val dateIso: String,
        val kind: String // EXPIRY/WARRANTY
    )

    fun scanExpiryReminders(context: Context): List<ExpiryReminder> {
        val dir = File(context.filesDir, "secure_docs")
        if (!dir.exists()) return emptyList()

        val metaFiles = dir.listFiles { f ->
            f.isFile && f.name.startsWith("doc_") && f.name.endsWith(".json")
        }?.toList().orEmpty()

        val out = ArrayList<ExpiryReminder>(metaFiles.size)

        for (mf in metaFiles) {
            try {
                val json = JSONObject(mf.readText())
                val docId = json.optString("docId", "")
                if (docId.isBlank()) continue

                val title = json.optString("title", "Document")

                val expiry = json.optString("expiryDate", "").trim()
                val warranty = json.optString("warrantyExpiry", "").trim()

                if (isIsoDate(expiry)) out.add(ExpiryReminder(docId, title, expiry, "EXPIRY"))
                if (isIsoDate(warranty)) out.add(ExpiryReminder(docId, title, warranty, "WARRANTY"))

            } catch (_: Throwable) {
                // skip
            }
        }

        return out
    }

    private fun isIsoDate(s: String): Boolean {
        if (!s.matches(Regex("""\d{4}-\d{2}-\d{2}"""))) return false
        return parseIsoToCal(s) != null
    }

    // ---------- Date helpers ----------

    private fun todayIso(): String {
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return df.format(Calendar.getInstance().time)
    }

    private fun nextNineAmMs(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.set(Calendar.HOUR_OF_DAY, 9)
        cal.set(Calendar.MINUTE, 0)
        if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    private fun computeTriggerMs(dateIso: String, offsetDays: Int): Long? {
        val cal = parseIsoToCal(dateIso) ?: return null
        cal.set(Calendar.HOUR_OF_DAY, 9)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.DAY_OF_YEAR, -offsetDays)
        return cal.timeInMillis
    }

    private fun computeTriggerMsHours(dateIso: String, offsetHours: Int): Long? {
        val cal = parseIsoToCal(dateIso) ?: return null
        cal.set(Calendar.HOUR_OF_DAY, 0) // anchor at start of expiry date
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.HOUR_OF_DAY, -offsetHours)
        return cal.timeInMillis
    }

    private fun shiftIso(dateIso: String, deltaDays: Int): String? {
        val cal = parseIsoToCal(dateIso) ?: return null
        cal.add(Calendar.DAY_OF_YEAR, deltaDays)
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return df.format(cal.time)
    }

    private fun parseIsoToCal(dateIso: String): Calendar? {
        return try {
            val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            df.isLenient = false
            val d = df.parse(dateIso) ?: return null
            Calendar.getInstance().apply { time = d }
        } catch (_: Throwable) {
            null
        }
    }

    private fun daysBetween(aIso: String, bIso: String): Int? {
        val a = parseIsoToCal(aIso) ?: return null
        val b = parseIsoToCal(bIso) ?: return null
        val diff = b.timeInMillis - a.timeInMillis
        return (diff / (24L * 60L * 60L * 1000L)).toInt()
    }

    // ---------- Receivers ----------

    class ReminderReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val i = intent ?: return
            when (i.action) {
                ACTION_DAILY_TICK -> handleDailyTick(context.applicationContext)
                ACTION_DOC_REMINDER -> {
                    val docId = i.getStringExtra("docId") ?: return
                    val title = i.getStringExtra("title") ?: "Document"
                    val dateIso = i.getStringExtra("dateIso") ?: return
                    val kind = i.getStringExtra("kind") ?: "EXPIRY"
                    val offsetDays = i.getIntExtra("offsetDays", -1).takeIf { it >= 0 }
                    val offsetHours = i.getIntExtra("offsetHours", -1).takeIf { it >= 0 }
                    handleDocReminder(context.applicationContext, docId, title, kind, dateIso, offsetDays ?: 0, offsetHours)
                }
            }
        }
    }

    class BootReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            rescheduleAll(context.applicationContext)
        }
    }
}
