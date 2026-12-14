package com.litus_animae.refitted.data.reminder

import com.litus_animae.refitted.data.models.WorkoutPlan
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * The plan's next day to do: the first non-rest day after the furthest day completed since the
 * plan's start date, regardless of today's date - so someone coming back after a gap picks up
 * where they left off. Null once every remaining day is done (or the plan has no days).
 *
 * Completions only count while the plan is aligned and after its start date, matching how the
 * calendar marks days complete - "Reset workout" unaligns the plan to start it over.
 */
fun WorkoutPlan.nextWorkoutDay(completedDays: Map<Int, Instant>): Int? {
  val lastCompleted = completedDays
    .filterValues { isAligned && it.isAfter(workoutStartDate) }
    .keys.maxOrNull() ?: 0
  return ((lastCompleted + 1)..totalDays).firstOrNull { it !in restDays }
}

/** The plan day that falls on [date], or null if the plan is unaligned or [date] is outside it. */
fun WorkoutPlan.calendarDay(date: LocalDate, zone: ZoneId): Int? {
  if (!isAligned) return null
  val day = ChronoUnit.DAYS.between(workoutStartDate.atZone(zone).toLocalDate(), date).toInt() + 1
  return day.takeIf { it in 1..totalDays }
}

/**
 * The day a reminder at [now] should open, or null when there's nothing to do today: already
 * worked out, a rest day on a calendar plan, an unselected weekday on a sequence plan, or the
 * plan is finished.
 */
fun WorkoutPlan.todaysWorkoutDay(
  completedDays: Map<Int, Instant>,
  reminder: TodayReminder,
  now: ZonedDateTime
): Int? {
  val startOfToday = now.toLocalDate().atStartOfDay(now.zone).toInstant()
  if (workedOutSince(completedDays, startOfToday)) return null
  return if (followsCalendar) {
    calendarDay(now.toLocalDate(), now.zone)?.takeIf { it !in restDays }
  } else if (reminder.remindsOn(now.dayOfWeek)) {
    nextWorkoutDay(completedDays)
  } else {
    null
  }
}

/** Whether any day of the plan was completed at or after [since]. */
fun WorkoutPlan.workedOutSince(completedDays: Map<Int, Instant>, since: Instant): Boolean =
  isAligned && completedDays.values.any { !it.isBefore(since) && it.isAfter(workoutStartDate) }

private val WorkoutPlan.isAligned: Boolean
  get() = workoutStartDate.toEpochMilli() != 0L
