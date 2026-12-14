package com.litus_animae.refitted.data.reminder

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

private const val MIN_WORKOUT_DAYS = 3
private const val LEAD_MINUTES = 30
private const val ROUND_TO_MINUTES = 15

/**
 * A reminder time that lands shortly before the user usually starts: the median time of each
 * day's first logged set, less [LEAD_MINUTES], rounded down to a quarter hour. Null until there
 * are enough workout days to call it a habit.
 */
fun suggestReminderTime(setTimes: List<Instant>, zone: ZoneId): LocalTime? {
  val firstSetMinutes = setTimes
    .map { it.atZone(zone) }
    .groupBy { it.toLocalDate() }
    .values
    .map { day -> day.minOf { it.toLocalTime() }.toSecondOfDay() / 60 }
    .sorted()
  if (firstSetMinutes.size < MIN_WORKOUT_DAYS) return null
  val median = firstSetMinutes[firstSetMinutes.size / 2]
  val lead = (median - LEAD_MINUTES).coerceAtLeast(0)
  return LocalTime.MIDNIGHT.plusMinutes((lead - lead % ROUND_TO_MINUTES).toLong())
}
