package com.litus_animae.refitted.reminder

import com.litus_animae.refitted.data.reminder.TodayReminder
import com.litus_animae.refitted.data.reminder.TodayReminderRepository
import com.litus_animae.refitted.data.reminder.suggestReminderTime
import com.litus_animae.refitted.room.RefittedRoomProvider
import com.litus_animae.refitted.room.RoomSavedStateRepository
import com.litus_animae.refitted.util.SavedStateKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomTodayReminderRepository @Inject constructor(
  private val savedState: RoomSavedStateRepository,
  private val roomProvider: RefittedRoomProvider,
  private val alarm: TodayReminderAlarm
) : TodayReminderRepository {
  override val reminder: Flow<TodayReminder> =
    savedState.getState(SavedStateKeys.TodayReminder).map { stored ->
      if (stored != null) TodayReminder.decode(stored.value)
      else TodayReminder(time = suggestedTime() ?: TodayReminder.DEFAULT_TIME)
    }.flowOn(Dispatchers.IO)

  override suspend fun setReminder(reminder: TodayReminder) {
    savedState.setState(SavedStateKeys.TodayReminder, reminder.encode())
    alarm.schedule(reminder)
  }

  /** Re-arms the alarm from the stored settings - alarms don't survive a reboot or force stop. */
  suspend fun reschedule() {
    alarm.schedule(reminder.first())
  }

  private suspend fun suggestedTime() = suggestReminderTime(
    roomProvider.refittedRoom.getExerciseDao().getSetTimesSince(Instant.now().minus(HISTORY)).filterNotNull(),
    ZoneId.systemDefault()
  )

  companion object {
    private val HISTORY = Duration.ofDays(60)
  }
}
