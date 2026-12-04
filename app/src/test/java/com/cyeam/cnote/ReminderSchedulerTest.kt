package com.cyeam.cnote

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderSchedulerTest {
    @Test
    fun parseAndSelectUpcomingRemindersFiltersAndSorts() {
        val now = 1_700_000_000_000L
        val items = JSONArray()
            .put(JSONObject().put("id", "later").put("title", "Later").put("notes", "n1").put("kind", "daily").put("trigger_at", now + 60_000).put("enabled", true).put("completed", false).put("deleted", false))
            .put(JSONObject().put("id", "sooner").put("title", "Sooner").put("notes", "").put("kind", "once").put("trigger_at", now + 10_000).put("enabled", true).put("completed", false).put("deleted", false))
            .put(JSONObject().put("id", "snoozed").put("title", "Snoozed").put("notes", "s").put("kind", "once").put("trigger_at", now - 5_000).put("snooze_until", now + 20_000).put("enabled", true).put("completed", false).put("deleted", false))
            .put(JSONObject().put("id", "disabled").put("title", "Off").put("trigger_at", now + 5_000).put("enabled", false).put("completed", false).put("deleted", false))
            .put(JSONObject().put("id", "done").put("title", "Done").put("trigger_at", now + 5_000).put("enabled", true).put("completed", true).put("deleted", false))
            .put(JSONObject().put("id", "deleted").put("title", "Del").put("trigger_at", now + 5_000).put("enabled", true).put("completed", false).put("deleted", true))
            .put(JSONObject().put("id", "past").put("title", "Past").put("trigger_at", now - 1_000).put("enabled", true).put("completed", false).put("deleted", false))
            .put(JSONObject().put("id", "far").put("title", "Far").put("trigger_at", now + 40L * 24 * 60 * 60 * 1000).put("enabled", true).put("completed", false).put("deleted", false))

        val parsed = parseReminderItems(items)
        assertEquals(8, parsed.size)

        val upcoming = selectUpcomingReminders(parsed, now)
        assertEquals(listOf("sooner", "snoozed", "later"), upcoming.map { it.id })
        assertEquals(now + 20_000, upcoming[1].dueAt)
    }

    @Test
    fun selectUpcomingRemindersRespectsLimit() {
        val now = 1_700_000_000_000L
        val items = (1..50).map { i ->
            ReminderItem(
                id = "r$i",
                title = "Reminder $i",
                notes = "",
                kind = "once",
                triggerAt = now + i * 1_000L,
                snoozeUntil = null,
                enabled = true,
                completed = false,
                deleted = false,
            )
        }
        val upcoming = selectUpcomingReminders(items, now)
        assertEquals(32, upcoming.size)
        assertEquals("r1", upcoming.first().id)
        assertEquals("r32", upcoming.last().id)
    }
}
