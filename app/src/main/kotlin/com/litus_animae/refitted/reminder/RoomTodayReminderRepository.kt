package com.litus_animae.refitted.reminder

import com.litus_animae.refitted.data.reminder.TodayReminder
import com.litus_animae.refitted.data.reminder.TodayReminderRepository
import com.litus_animae.refitted.room.RoomSavedStateRepository
import com.litus_animae.refitted.util.SavedStateKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomTodayReminderRepository @Inject constructor(
  private val savedState: RoomSavedStateRepository,
  private val alarm: TodayReminderAlarm
) : TodayReminderRepository {
  override val reminder: Flow<TodayReminder> =
    savedState.getState(SavedStateKeys.TodayReminder).map { TodayReminder.decode(it?.value) }

  override suspend fun setReminder(reminder: TodayReminder) {
    savedState.setState(SavedStateKeys.TodayReminder, reminder.encode())
    alarm.schedule(reminder)
  }

  /** Re-arms the alarm from the stored settings - alarms don't survive a reboot or force stop. */
  suspend fun reschedule() {
    alarm.schedule(reminder.first())
  }
}
