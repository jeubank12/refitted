package com.litus_animae.refitted.data.reminder

import com.litus_animae.refitted.data.models.WorkoutPlan
import java.time.Instant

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

/** Whether any day of the plan was completed at or after [since]. */
fun WorkoutPlan.workedOutSince(completedDays: Map<Int, Instant>, since: Instant): Boolean =
  isAligned && completedDays.values.any { !it.isBefore(since) && it.isAfter(workoutStartDate) }

private val WorkoutPlan.isAligned: Boolean
  get() = workoutStartDate.toEpochMilli() != 0L
