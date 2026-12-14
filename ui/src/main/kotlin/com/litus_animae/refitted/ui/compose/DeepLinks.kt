package com.litus_animae.refitted.ui.compose

import android.net.Uri

object DeepLinks {
  internal const val EXERCISE_DAY_PATTERN = "refitted://exercise/{workout}/{day}/{editing}"

  /** Opens [day] of [workout] on top of the calendar, so Back returns to the calendar. */
  fun workoutDay(workout: String, day: Int): Uri =
    Uri.parse("refitted://exercise/${Uri.encode(workout)}/$day/false")
}
