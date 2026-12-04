package com.cyeam.cnote

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderScheduler.ACTION_REMINDER_ALARM) return
        val id = intent.getStringExtra(ReminderScheduler.EXTRA_ID).orEmpty()
        if (id.isBlank()) return
        val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE).orEmpty()
        val notes = intent.getStringExtra(ReminderScheduler.EXTRA_NOTES).orEmpty()
        val kind = intent.getStringExtra(ReminderScheduler.EXTRA_KIND) ?: "once"
        val firedAt = intent.getLongExtra(ReminderScheduler.EXTRA_FIRED_AT, System.currentTimeMillis())
        ReminderNotifications.showTriggered(context, id, title, notes, kind, firedAt)
        // Re-sync so recurring reminders advance and schedule their next alarm.
        ReminderScheduler.enqueueImmediateSync(context)
    }
}

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            -> {
                ReminderScheduler.restoreFromCache(context)
                ReminderScheduler.schedulePeriodicSync(context)
                ReminderScheduler.enqueueImmediateSync(context)
            }
        }
    }
}
