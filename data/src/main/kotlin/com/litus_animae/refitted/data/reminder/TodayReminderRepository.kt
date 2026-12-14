package com.litus_animae.refitted.data.reminder

import kotlinx.coroutines.flow.Flow

/**
 * Stores the user's [TodayReminder] settings and keeps the device's schedule in step with them.
 */
interface TodayReminderRepository {
  /** Until the user saves one, a disabled reminder prefilled with a time suggested from their set history. */
  val reminder: Flow<TodayReminder>
  suspend fun setReminder(reminder: TodayReminder)
}
