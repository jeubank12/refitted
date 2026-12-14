package com.litus_animae.refitted.data.reminder

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class TodayReminderTest {
  private val zone = ZoneId.of("America/Chicago")

  // 2026-12-14 is a Monday
  private fun at(day: Int, hour: Int, minute: Int = 0) =
    LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone)

  @Nested
  @DisplayName("nextTrigger")
  inner class NextTrigger {
    private val everyDayAtFive = TodayReminder(enabled = true, time = LocalTime.of(17, 0))

    @Test
    fun `is later today when the time has not passed`() {
      assertThat(everyDayAtFive.nextTrigger(at(14, 9))).isEqualTo(at(14, 17))
    }

    @Test
    fun `is tomorrow once today's time has passed`() {
      assertThat(everyDayAtFive.nextTrigger(at(14, 17, 1))).isEqualTo(at(15, 17))
    }

    @Test
    fun `is tomorrow when firing exactly at today's time`() {
      assertThat(everyDayAtFive.nextTrigger(at(14, 17))).isEqualTo(at(15, 17))
    }

    @Test
    fun `skips days that are not selected`() {
      val weekdays = everyDayAtFive.copy(days = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY))
      assertThat(weekdays.nextTrigger(at(14, 18))).isEqualTo(at(16, 17))
    }

    @Test
    fun `wraps around to the same weekday next week`() {
      val mondays = everyDayAtFive.copy(days = setOf(DayOfWeek.MONDAY))
      assertThat(mondays.nextTrigger(at(14, 18))).isEqualTo(at(21, 17))
    }

    @Test
    fun `is null when disabled`() {
      assertThat(everyDayAtFive.copy(enabled = false).nextTrigger(at(14, 9))).isNull()
    }

    @Test
    fun `is null when no days are selected`() {
      assertThat(everyDayAtFive.copy(days = emptySet()).nextTrigger(at(14, 9))).isNull()
    }
  }

  @Nested
  @DisplayName("encode and decode")
  inner class Storage {
    @Test
    fun `round trips`() {
      val reminder = TodayReminder(
        enabled = true,
        time = LocalTime.of(6, 30),
        days = setOf(DayOfWeek.TUESDAY, DayOfWeek.SATURDAY)
      )
      assertThat(TodayReminder.decode(reminder.encode())).isEqualTo(reminder)
    }

    @Test
    fun `round trips with no days selected`() {
      val reminder = TodayReminder(enabled = true, days = emptySet())
      assertThat(TodayReminder.decode(reminder.encode())).isEqualTo(reminder)
    }

    @Test
    fun `falls back to the default when nothing is stored`() {
      assertThat(TodayReminder.decode(null)).isEqualTo(TodayReminder())
    }

    @Test
    fun `falls back to the default when the stored value is malformed`() {
      assertThat(TodayReminder.decode("true;25:00;1")).isEqualTo(TodayReminder())
      assertThat(TodayReminder.decode("yes;17:00;1")).isEqualTo(TodayReminder())
      assertThat(TodayReminder.decode("true;17:00;9")).isEqualTo(TodayReminder())
      assertThat(TodayReminder.decode("garbage")).isEqualTo(TodayReminder())
    }
  }
}
