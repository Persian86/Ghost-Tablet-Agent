package com.adam.ghosttablet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class LocalAlarmsTest {
    private val zone = ZoneId.of("Australia/Melbourne")
    private val now = at(2026, 12, 23, 6, 0)
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) = ZonedDateTime.of(y, m, d, h, min, 0, 0, zone).toInstant().toEpochMilli()
    private fun t(id: String, left: Long, status: String = "running", device: String = "me", days: String = "") =
        JSONObject().put("id", id).put("kind", "alarm").put("label", "").put("device_id", device)
            .put("remaining", left).put("status", status).put("days", days)
    private fun e(id: String, ends: Long, days: String = "") = LocalAlarms.Entry(id, "alarm", "", days, ends)
    private fun plan(vararg items: JSONObject, kept: List<LocalAlarms.Entry> = emptyList(), handled: Map<String, Long> = emptyMap(), ringing: String = "") =
        LocalAlarms.plan(JSONArray(items.toList()), "me", now, kept, handled, ringing)

    @Test fun keepsOnlyThisDevicesRunningTimers() {
        val p = plan(t("a", 60), t("b", 60, device = "other"), t("c", 0, "ringing"))
        assertEquals(listOf("a"), p.entries.map { it.id })
        assertEquals(now + 60_000, p.entries[0].endsAt)
        assertTrue(p.finished.isEmpty())
    }

    @Test fun aSnapshotReplacesTheOldCopySoCancelledTimersDontRing() {
        assertTrue(plan(kept = listOf(e("gone", now + 5_000))).entries.isEmpty())
    }

    @Test fun theServerGetsAMomentToRingFirst() {
        val a = listOf(e("a", now))
        assertTrue(LocalAlarms.due(a, now + 1_000, zone).first.isEmpty())
        assertEquals(1, LocalAlarms.due(a, now + LocalAlarms.GRACE_MS, zone).first.size)
    }

    @Test fun aDeviceThatWasOffForHoursStaysQuiet() {
        val (ring, keep) = LocalAlarms.due(listOf(e("a", now)), now + 3 * 3_600_000L, zone)
        assertTrue(ring.isEmpty() && keep.isEmpty())
    }

    @Test fun aReminderIsStillHeardLaterTheSameDay() {
        val r = LocalAlarms.Entry("r", "reminder", "call Mum", "", now)
        assertEquals("Reminder: call Mum.", LocalAlarms.due(listOf(r), now + 3 * 3_600_000L, zone).first.single().text())
        assertTrue(LocalAlarms.due(listOf(r), now + 13 * 3_600_000L, zone).first.isEmpty())
    }

    @Test fun rungHereMeansTheServerIsToldNotRungAgain() {
        val handled = mapOf("a" to now - 60_000)
        assertEquals(listOf("a"), plan(t("a", 0), handled = handled).finished)
        assertEquals(listOf("a"), plan(t("a", 0, "ringing"), handled = handled).finished)
        assertTrue(plan(t("a", 0, "ringing"), handled = handled, ringing = "a").finished.isEmpty())
        assertTrue(plan(t("a", 0), handled = mapOf("a" to now - 14 * 3_600_000L)).finished.isEmpty())
    }

    @Test fun addingTimeLetsItRingAgain() {
        val p = plan(t("a", 60), handled = mapOf("a" to now - 1_000))
        assertEquals(listOf("a"), p.forget); assertEquals(1, p.entries.size); assertTrue(p.finished.isEmpty())
    }

    @Test fun oneMoreMinuteWhileOfflineSurvivesTheServerComingBack() {
        val p = plan(t("a", 0), kept = listOf(e("a~later", now + 30_000)), handled = mapOf("a" to now))
        assertEquals("a", p.entries.single().id); assertEquals(listOf("a"), p.finished)
    }

    @Test fun repeatingAlarmsMoveToTheirNextDay() {
        val fri = at(2026, 12, 25, 6, 30)
        assertEquals(at(2026, 12, 28, 6, 30), LocalAlarms.nextTime(e("a", fri, "mon,tue,wed,thu,fri"), fri + 1, zone))
        assertNull(LocalAlarms.nextTime(e("a", fri), fri + 1, zone))
        val (ring, keep) = LocalAlarms.due(listOf(e("a", fri, "mon,fri")), fri + LocalAlarms.GRACE_MS, zone)
        assertEquals(1, ring.size); assertEquals(at(2026, 12, 28, 6, 30), keep.single().endsAt)
    }

    @Test fun sixThirtyStaysSixThirtyWhenDaylightSavingEnds() {
        val sat = at(2027, 4, 3, 6, 30)                    // clocks go back on Sunday 4 April 2027
        assertEquals(at(2027, 4, 4, 6, 30), LocalAlarms.nextTime(e("a", sat, "sat,sun"), sat + 1, zone))
    }
}
