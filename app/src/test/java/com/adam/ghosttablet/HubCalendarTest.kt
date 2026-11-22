package com.adam.ghosttablet

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class HubCalendarTest {
    @Test fun weeksStartOnMonday() {
        assertEquals(LocalDate.of(2026, 11, 16), CalendarMath.monday(LocalDate.of(2026, 11, 22)))   // Sunday
        assertEquals(LocalDate.of(2026, 11, 23), CalendarMath.monday(LocalDate.of(2026, 11, 23)))   // Monday
    }
    @Test fun weekTitles() {
        assertEquals("23 – 29 Nov 2026", CalendarMath.weekTitle(LocalDate.of(2026, 11, 23)))
        assertEquals("30 Nov – 6 Dec 2026", CalendarMath.weekTitle(LocalDate.of(2026, 11, 30)))
    }
    @Test fun twelveHourTimes() {
        assertEquals("9:30 am", CalendarMath.time12("09:30")); assertEquals("12:00 pm", CalendarMath.time12("12:00"))
        assertEquals("12:15 am", CalendarMath.time12("00:15")); assertEquals("5:45 pm", CalendarMath.time12("17:45"))
        assertEquals("all day", CalendarMath.time12("all day"))
    }
}
