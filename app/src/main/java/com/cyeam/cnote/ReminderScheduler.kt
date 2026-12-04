package com.cyeam.cnote

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal object ReminderScheduler {
    const val ACTION_REMINDER_ALARM = "com.cyeam.cnote.ACTION_REMINDER_ALARM"
    const val EXTRA_ID = "id"
    const val EXTRA_TITLE = "title"
    const val EXTRA_NOTES = "notes"
    const val EXTRA_KIND = "kind"
    const val EXTRA_FIRED_AT = "fired_at"

    private const val PREFS_NAME = "reminder_alarms"
    private const val KEY_SCHEDULED = "scheduled"
    private const val PERIODIC_WORK_NAME = "cnote_reminder_sync"
    private const val IMMEDIATE_WORK_NAME = "cnote_reminder_sync_now"
    // Small offset so the foreground poll() fires first when the app is open,
    // and ReminderNotifications deduplicates by (id, dueAt).
    private const val ALARM_OFFSET_MS = 3_000L

    @Synchronized
    fun syncAlarms(
        context: Context,
        items: List<ReminderItem>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val upcoming = selectUpcomingReminders(items, nowMs)
        applySchedule(context, upcoming)
    }

    @Synchronized
    fun restoreFromCache(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val cached = readCached(context).filter { it.dueAt > nowMs }
        applySchedule(context, cached)
    }

    fun schedulePeriodicSync(context: Context) {
        val request = PeriodicWorkRequestBuilder<ReminderSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun enqueueImmediateSync(context: Context) {
        val request = OneTimeWorkRequestBuilder<ReminderSyncWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    private fun applySchedule(context: Context, upcoming: List<ScheduledReminder>) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val previousIds = readCached(context).map { it.id }.toSet()
        val nextIds = upcoming.map { it.id }.toSet()

        for (staleId in previousIds - nextIds) {
            alarmManager.cancel(alarmPendingIntent(context, staleId))
        }

        val canExact = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()
        val serialized = JSONArray()
        for (item in upcoming) {
            val pending = alarmPendingIntent(context, item.id, item)
            val triggerAt = item.dueAt + ALARM_OFFSET_MS
            try {
                if (canExact) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                }
            } catch (_: SecurityException) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
            serialized.put(
                JSONObject()
                    .put(EXTRA_ID, item.id)
                    .put(EXTRA_TITLE, item.title)
                    .put(EXTRA_NOTES, item.notes)
                    .put(EXTRA_KIND, item.kind)
                    .put(EXTRA_FIRED_AT, item.dueAt)
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SCHEDULED, serialized.toString())
            .apply()
    }

    private fun alarmPendingIntent(
        context: Context,
        id: String,
        item: ScheduledReminder? = null,
    ): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_REMINDER_ALARM
            putExtra(EXTRA_ID, id)
            if (item != null) {
                putExtra(EXTRA_TITLE, item.title)
                putExtra(EXTRA_NOTES, item.notes)
                putExtra(EXTRA_KIND, item.kind)
                putExtra(EXTRA_FIRED_AT, item.dueAt)
            }
        }
        val requestCode = ("reminder_alarm:$id").hashCode()
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun readCached(context: Context): List<ScheduledReminder> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SCHEDULED, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val list = ArrayList<ScheduledReminder>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString(EXTRA_ID)
                if (id.isBlank()) continue
                list.add(
                    ScheduledReminder(
                        id = id,
                        title = obj.optString(EXTRA_TITLE),
                        notes = obj.optString(EXTRA_NOTES),
                        kind = obj.optString(EXTRA_KIND, "once"),
                        dueAt = obj.optLong(EXTRA_FIRED_AT),
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }
}
