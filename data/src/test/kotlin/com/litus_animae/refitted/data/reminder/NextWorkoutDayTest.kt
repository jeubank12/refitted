package com.litus_animae.refitted.data.reminder

import com.google.common.truth.Truth.assertThat
import com.litus_animae.refitted.data.models.WorkoutPlan
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class NextWorkoutDayTest {
  private val start = Instant.parse("2026-12-01T06:00:00Z")
  private val plan = WorkoutPlan("Upper/Lower", totalDays = 6, workoutStartDate = start, restDays = listOf(3))

  private fun daysAfterStart(days: Long) = start.plus(days, ChronoUnit.DAYS)

  @Nested
  @DisplayName("nextWorkoutDay")
  inner class Next {
    @Test
    fun `is day 1 when nothing is completed`() {
      assertThat(plan.nextWorkoutDay(emptyMap())).isEqualTo(1)
    }

    @Test
    fun `is the day after the furthest completed day`() {
      val completed = mapOf(1 to daysAfterStart(0), 4 to daysAfterStart(10))
      assertThat(plan.nextWorkoutDay(completed)).isEqualTo(5)
    }

    @Test
    fun `ignores when days were done, so a gap does not skip ahead`() {
      val completed = mapOf(1 to daysAfterStart(0), 2 to daysAfterStart(30))
      assertThat(plan.nextWorkoutDay(completed)).isEqualTo(4)
    }

    @Test
    fun `skips rest days`() {
      assertThat(plan.nextWorkoutDay(mapOf(2 to daysAfterStart(1)))).isEqualTo(4)
    }

    @Test
    fun `ignores completions from before the start date`() {
      val completed = mapOf(5 to start.minus(2, ChronoUnit.DAYS))
      assertThat(plan.nextWorkoutDay(completed)).isEqualTo(1)
    }

    @Test
    fun `ignores completions while the plan is unaligned`() {
      val unaligned = plan.copy(workoutStartDate = Instant.ofEpochMilli(0))
      assertThat(unaligned.nextWorkoutDay(mapOf(4 to daysAfterStart(1)))).isEqualTo(1)
    }

    @Test
    fun `is null when the last day is completed`() {
      assertThat(plan.nextWorkoutDay(mapOf(6 to daysAfterStart(6)))).isNull()
    }

    @Test
    fun `is null when only rest days remain`() {
      val restEnding = plan.copy(restDays = listOf(6))
      assertThat(restEnding.nextWorkoutDay(mapOf(5 to daysAfterStart(5)))).isNull()
    }

    @Test
    fun `is null for a plan with no days`() {
      assertThat(plan.copy(totalDays = 0).nextWorkoutDay(emptyMap())).isNull()
    }
  }

  @Nested
  @DisplayName("workedOutSince")
  inner class WorkedOutSince {
    private val today = daysAfterStart(10)

    @Test
    fun `is true when a day was completed since the cutoff`() {
      assertThat(plan.workedOutSince(mapOf(2 to today.plusSeconds(60)), today)).isTrue()
    }

    @Test
    fun `is false when the latest completion is before the cutoff`() {
      assertThat(plan.workedOutSince(mapOf(2 to today.minusSeconds(60)), today)).isFalse()
    }

    @Test
    fun `is false while the plan is unaligned`() {
      val unaligned = plan.copy(workoutStartDate = Instant.ofEpochMilli(0))
      assertThat(unaligned.workedOutSince(mapOf(2 to today.plusSeconds(60)), today)).isFalse()
    }
  }

  @Nested
  @DisplayName("todaysWorkoutDay")
  inner class TodaysWorkoutDay {
    private val zone = ZoneId.of("UTC")
    private val reminder = TodayReminder(enabled = true)

    // start is 2026-12-01T06:00Z, so day N falls on 2026-12-N in UTC
    private fun on(dayOfMonth: Int) = LocalDateTime.of(2026, 12, dayOfMonth, 17, 0).atZone(zone)

    @Test
    fun `is the day today's date falls on for a calendar plan`() {
      assertThat(plan.todaysWorkoutDay(emptyMap(), reminder, on(5))).isEqualTo(5)
    }

    @Test
    fun `is null on a calendar plan's rest day`() {
      assertThat(plan.todaysWorkoutDay(emptyMap(), reminder, on(3))).isNull()
    }

    @Test
    fun `is null past the end of a calendar plan`() {
      assertThat(plan.todaysWorkoutDay(emptyMap(), reminder, on(20))).isNull()
    }

    @Test
    fun `is the next unfinished day for a sequence plan`() {
      val sequence = plan.copy(followsCalendar = false)
      val completed = mapOf(1 to daysAfterStart(1))
      assertThat(sequence.todaysWorkoutDay(completed, reminder, on(20))).isEqualTo(2)
    }

    @Test
    fun `is null for a sequence plan on an unselected weekday`() {
      val sequence = plan.copy(followsCalendar = false)
      // 2026-12-20 is a Sunday
      val weekdays = reminder.copy(days = setOf(DayOfWeek.MONDAY))
      assertThat(sequence.todaysWorkoutDay(emptyMap(), weekdays, on(20))).isNull()
    }

    @Test
    fun `is null once a set was logged today`() {
      val completed = mapOf(4 to on(5).minusHours(2).toInstant())
      assertThat(plan.todaysWorkoutDay(completed, reminder, on(5))).isNull()
    }
  }
}
