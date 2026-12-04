package com.cyeam.cnote

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

internal data class ReminderItem(
    val id: String,
    val title: String,
    val notes: String,
    val kind: String,
    val triggerAt: Long,
    val snoozeUntil: Long?,
    val enabled: Boolean,
    val completed: Boolean,
    val deleted: Boolean,
) {
    fun effectiveDueAt(): Long? {
        if (deleted || !enabled || completed) return null
        return snoozeUntil ?: triggerAt
    }
}

internal data class ScheduledReminder(
    val id: String,
    val title: String,
    val notes: String,
    val kind: String,
    val dueAt: Long,
)

internal fun parseReminderItems(items: JSONArray): List<ReminderItem> {
    val result = ArrayList<ReminderItem>(items.length())
    for (i in 0 until items.length()) {
        val obj = items.optJSONObject(i) ?: continue
        val id = obj.optString("id")
        if (id.isBlank()) continue
        val snooze = if (obj.isNull("snooze_until")) null else obj.optLong("snooze_until").takeIf { it > 0L }
        result.add(
            ReminderItem(
                id = id,
                title = obj.optString("title"),
                notes = obj.optString("notes"),
                kind = obj.optString("kind", "once"),
                triggerAt = obj.optLong("trigger_at"),
                snoozeUntil = snooze,
                enabled = obj.optBoolean("enabled", true),
                completed = obj.optBoolean("completed", false),
                deleted = obj.optBoolean("deleted", false),
            )
        )
    }
    return result
}

internal fun selectUpcomingReminders(
    items: List<ReminderItem>,
    nowMs: Long,
    limit: Int = 32,
    horizonMs: Long = 30L * 24 * 60 * 60 * 1000,
): List<ScheduledReminder> {
    return items.mapNotNull { item ->
        val due = item.effectiveDueAt() ?: return@mapNotNull null
        if (due <= nowMs || due - nowMs > horizonMs) return@mapNotNull null
        ScheduledReminder(
            id = item.id,
            title = item.title,
            notes = item.notes,
            kind = item.kind,
            dueAt = due,
        )
    }.sortedBy { it.dueAt }.take(limit)
}

internal object ReminderNotifications {
    const val CHANNEL_ID = "cnote_reminders"
    private const val PREFS_NAME = "reminder_notified"
    private const val DEDUP_TTL_MS = 7L * 24 * 60 * 60 * 1000

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.reminders_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.reminders_channel_description)
        }
        manager.createNotificationChannel(channel)
    }

    fun showTriggered(context: Context, item: JSONObject) {
        val id = item.optString("id").ifBlank { "reminder" }
        val title = item.optString("title")
        val notes = item.optString("notes")
        val kind = item.optString("kind", "once")
        val firedAt = item.optLong("fired_at", System.currentTimeMillis())
        showTriggered(context, id, title, notes, kind, firedAt)
    }

    fun showTriggered(
        context: Context,
        id: String,
        title: String,
        notes: String,
        kind: String,
        firedAt: Long,
    ) {
        if (!markIfNew(context, id, firedAt)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notifier = NotificationManagerCompat.from(context)
        if (!notifier.areNotificationsEnabled()) return

        ensureChannel(context)
        val openIntent = Intent(context, SharedActivity::class.java).apply {
            putExtra("workspace", 6)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            6000,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val contentTitle = title.ifBlank { context.getString(R.string.reminders_workspace) }
        val contentText = notes.ifBlank {
            if (kind == "once") context.getString(R.string.reminder_due_once)
            else context.getString(R.string.reminder_due_recurring)
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.note_icon)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(pendingIntent)
        if (notes.length > 40) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(notes))
        }
        val notificationId = ("reminder:$id:$firedAt").hashCode()
        try {
            notifier.notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked concurrently; ignore gracefully.
        }
    }

    @Synchronized
    private fun markIfNew(context: Context, id: String, firedAt: Long): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "$id:$firedAt"
        val now = System.currentTimeMillis()
        if (prefs.contains(key)) return false
        val editor = prefs.edit()
        for ((existingKey, value) in prefs.all) {
            val timestamp = (value as? Long) ?: 0L
            if (now - timestamp > DEDUP_TTL_MS) {
                editor.remove(existingKey)
            }
        }
        editor.putLong(key, now).apply()
        return true
    }
}
