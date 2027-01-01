package com.thelastecho.reminder.presentation.editor

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DatePickerTimezoneTest {

    @Test
    fun datePickerUtcMillis_usesLocalCalendarDate() {
        val zone = ZoneId.of("Europe/Paris")
        val reminderInstant = LocalDate.of(2026, 3, 29)
            .atTime(0, 30)
            .atZone(zone)
            .toInstant()

        val pickerDate = Instant.ofEpochMilli(datePickerUtcMillis(reminderInstant.toEpochMilli(), zone))
            .atZone(ZoneId.of("UTC"))
            .toLocalDate()

        assertEquals(LocalDate.of(2026, 3, 29), pickerDate)
    }
}
