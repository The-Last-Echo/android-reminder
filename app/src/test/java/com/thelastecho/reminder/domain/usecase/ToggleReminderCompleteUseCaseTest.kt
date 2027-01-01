package com.thelastecho.reminder.domain.usecase

import com.thelastecho.reminder.core.alarm.AlarmScheduler
import com.thelastecho.reminder.domain.model.Reminder
import com.thelastecho.reminder.domain.model.RepeatInterval
import com.thelastecho.reminder.domain.model.RepeatDuration
import com.thelastecho.reminder.domain.repository.ReminderRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

class ToggleReminderCompleteUseCaseTest {

    private val repository = mockk<ReminderRepository>(relaxed = true)
    private val alarmScheduler = mockk<AlarmScheduler>(relaxed = true)
    private lateinit var useCase: ToggleReminderCompleteUseCase

    @Before
    fun setup() {
        useCase = ToggleReminderCompleteUseCase(repository, alarmScheduler)
    }

    @Test
    fun nonRepeatingReminder_whenCompleted_cancelsAlarmAndMarksComplete() = runTest {
        val reminder = Reminder(
            id = 5,
            title = "Single task",
            repeatInterval = RepeatInterval.ONCE,
            isCompleted = false
        )
        coEvery { repository.getReminderByIdOnce(5) } returns reminder

        useCase(5, isCompleted = true)

        verify { alarmScheduler.cancel(5) }
        coVerify { repository.toggleReminderComplete(5, true) }
    }

    @Test
    fun repeatingDailyReminder_whenCompleted_schedulesNextOccurrence() = runTest {
        val now = System.currentTimeMillis()
        val reminder = Reminder(
            id = 6,
            title = "Daily meditation",
            dueDateTimeEpochMillis = now + 1000,
            repeatInterval = RepeatInterval.DAILY,
            isCompleted = false
        )
        coEvery { repository.getReminderByIdOnce(6) } returns reminder

        useCase(6, isCompleted = true)

        verify { alarmScheduler.cancel(6) }
        coVerify { repository.saveReminder(match { it.id == 6L && !it.isCompleted }) }
        verify { alarmScheduler.schedule(match { it.id == 6L }) }
    }

    @Test
    fun weekdaysCalculation_skipsWeekends() {
        val zone = ZoneId.systemDefault()
        val friday = LocalDate.now(zone)
            .with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))
            .atTime(10, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
        val nextOccurrence = useCase.calculateNextOccurrence(friday, RepeatInterval.WEEKDAYS)

        val nextDate = Instant.ofEpochMilli(nextOccurrence).atZone(zone).toLocalDate()
        assertEquals(DayOfWeek.MONDAY, nextDate.dayOfWeek)
    }

    @Test
    fun minutelyCalculation_usesConfiguredInterval() {
        val start = System.currentTimeMillis()
        val next = useCase.calculateNextOccurrence(start, RepeatInterval.MINUTELY, repeatEvery = 7)

        assertEquals(start + 7 * 60_000L, next)
    }

    @Test
    fun dailyCalculation_keepsLocalTimeAcrossSpringForward() {
        val zone = ZoneId.of("Europe/Paris")
        val start = LocalDate.of(2026, 3, 28).atTime(9, 15).atZone(zone)

        val next = useCase.calculateNextOccurrence(
            currentEpochMillis = start.toInstant().toEpochMilli(),
            interval = RepeatInterval.DAILY,
            repeatEvery = 1,
            zone = zone,
            now = start
        )
        val nextLocal = Instant.ofEpochMilli(next).atZone(zone)

        assertEquals(LocalDate.of(2026, 3, 29), nextLocal.toLocalDate())
        assertEquals(start.toLocalTime(), nextLocal.toLocalTime())
        assertEquals(23, Duration.between(start, nextLocal).toHours())
    }

    @Test
    fun dailyCalculation_keepsLocalTimeAcrossFallBack() {
        val zone = ZoneId.of("Europe/Paris")
        val start = LocalDate.of(2026, 10, 24).atTime(9, 15).atZone(zone)

        val next = useCase.calculateNextOccurrence(
            currentEpochMillis = start.toInstant().toEpochMilli(),
            interval = RepeatInterval.DAILY,
            repeatEvery = 1,
            zone = zone,
            now = start
        )
        val nextLocal = Instant.ofEpochMilli(next).atZone(zone)

        assertEquals(LocalDate.of(2026, 10, 25), nextLocal.toLocalDate())
        assertEquals(start.toLocalTime(), nextLocal.toLocalTime())
        assertEquals(25, Duration.between(start, nextLocal).toHours())
    }

    @Test
    fun repeatingReminder_whenOccurrenceLimitReached_marksReminderComplete() = runTest {
        val reminder = Reminder(
            id = 8,
            title = "Limited repetition",
            dueDateTimeEpochMillis = System.currentTimeMillis() + 60_000,
            repeatInterval = RepeatInterval.DAILY,
            repeatDuration = RepeatDuration.COUNT,
            repeatCount = 1,
            repeatCompletedCount = 0
        )
        coEvery { repository.getReminderByIdOnce(8) } returns reminder

        useCase(8, isCompleted = true)

        coVerify {
            repository.saveReminder(
                match {
                    it.repeatCompletedCount == 1 &&
                        it.repeatCount == 1 &&
                        it.isCompleted &&
                        it.completedAt != null
                }
            )
        }
        verify { alarmScheduler.cancel(8) }
        verify(exactly = 0) { alarmScheduler.schedule(any()) }
    }

    @Test
    fun countLimitedReminder_afterNinthOfTenOccurrences_savesNineAndSchedulesTenth() = runTest {
        val reminder = Reminder(
            id = 9,
            title = "Ten repetitions",
            dueDateTimeEpochMillis = System.currentTimeMillis() + 60_000,
            repeatInterval = RepeatInterval.DAILY,
            repeatDuration = RepeatDuration.COUNT,
            repeatCount = 10,
            repeatCompletedCount = 8
        )
        coEvery { repository.getReminderByIdOnce(9) } returns reminder

        useCase(9, isCompleted = true)

        coVerify {
            repository.saveReminder(
                match { it.repeatCompletedCount == 9 && !it.isCompleted }
            )
        }
        verify { alarmScheduler.schedule(match { it.id == 9L && !it.isCompleted }) }
    }
}
