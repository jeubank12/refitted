package com.litus_animae.refitted.data.reminder

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * A daily nudge at [time] to do the selected plan's workout. [days] only applies to plans that
 * don't follow the calendar - a calendar plan's own rest days decide which dates are skipped.
 */
data class TodayReminder(
  val enabled: Boolean = false,
  val time: LocalTime = DEFAULT_TIME,
  val days: Set<DayOfWeek> = DayOfWeek.entries.toSet()
) {
  /**
   * The first reminder strictly after [now], in [now]'s zone, or null when disabled. Fires every
   * day: whether a given day gets a notification depends on the plan selected at that moment.
   */
  fun nextTrigger(now: ZonedDateTime): ZonedDateTime? {
    if (!enabled) return null
    val today = now.toLocalDate().atTime(time).atZone(now.zone)
    return if (today.isAfter(now)) today
    else now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
  }

  fun remindsOn(day: DayOfWeek): Boolean = day in days

  fun encode(): String =
    listOf(enabled.toString(), time.toString(), days.sorted().joinToString(",") { it.value.toString() })
      .joinToString(";")

  companion object {
    val DEFAULT_TIME: LocalTime = LocalTime.of(17, 0)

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
