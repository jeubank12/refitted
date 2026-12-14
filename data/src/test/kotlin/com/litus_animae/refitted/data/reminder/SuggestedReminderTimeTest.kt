package com.litus_animae.refitted.data.reminder

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class SuggestedReminderTimeTest {
  private val zone = ZoneId.of("America/Chicago")

  private fun at(day: Int, hour: Int, minute: Int) =
    LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant()

  @Test
  fun `is half an hour before the usual first set, rounded down to a quarter hour`() {
    val sets = listOf(
      at(1, 18, 10), at(1, 18, 40),
      at(3, 18, 20), at(3, 19, 0),
      at(5, 17, 55)
    )
    // first sets 17:55, 18:10, 18:20 -> median 18:10 -> 17:40 -> 17:30
    assertThat(suggestReminderTime(sets, zone)).isEqualTo(LocalTime.of(17, 30))
  }

  @Test
  fun `ignores one-off odd days`() {
    val sets = listOf(at(1, 6, 0), at(2, 6, 5), at(3, 21, 0), at(4, 6, 10))
    assertThat(suggestReminderTime(sets, zone)).isEqualTo(LocalTime.of(5, 30))
  }

  @Test
  fun `is null with fewer than three workout days`() {
    assertThat(suggestReminderTime(listOf(at(1, 18, 0), at(1, 18, 30), at(2, 18, 0)), zone)).isNull()
  }

  @Test
  fun `does not wrap past midnight`() {
    val sets = listOf(at(1, 0, 10), at(2, 0, 5), at(3, 0, 20))
    assertThat(suggestReminderTime(sets, zone)).isEqualTo(LocalTime.MIDNIGHT)
  }
}
