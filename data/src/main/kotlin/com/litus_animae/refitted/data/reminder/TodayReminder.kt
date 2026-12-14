package com.litus_animae.refitted.data.reminder

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * A daily nudge, at [time] on each of [days], to do the selected plan's next workout.
 */
data class TodayReminder(
  val enabled: Boolean = false,
  val time: LocalTime = LocalTime.of(17, 0),
  val days: Set<DayOfWeek> = DayOfWeek.entries.toSet()
) {
  /** The first reminder strictly after [now], in [now]'s zone, or null if none is scheduled. */
  fun nextTrigger(now: ZonedDateTime): ZonedDateTime? {
    if (!enabled || days.isEmpty()) return null
    return (0L..7L).asSequence()
      .map { now.toLocalDate().plusDays(it).atTime(time).atZone(now.zone) }
      .firstOrNull { it.isAfter(now) && it.dayOfWeek in days }
  }

  fun encode(): String =
    listOf(enabled.toString(), time.toString(), days.sorted().joinToString(",") { it.value.toString() })
      .joinToString(";")

  companion object {
    fun decode(stored: String?): TodayReminder {
      val parts = stored?.split(";") ?: return TodayReminder()
      if (parts.size != 3) return TodayReminder()
      return try {
        TodayReminder(
          enabled = parts[0].toBooleanStrict(),
          time = LocalTime.parse(parts[1]),
          days = parts[2].split(",").filter { it.isNotBlank() }
            .map { DayOfWeek.of(it.toInt()) }.toSet()
        )
      } catch (_: IllegalArgumentException) {
        TodayReminder()
      } catch (_: DateTimeException) {
        TodayReminder()
      }
    }
  }
}
