package com.litus_animae.refitted.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * Fires the daily reminder, and re-arms it after anything that drops or shifts alarms (reboot,
 * app update, clock or time zone change).
 */
class TodayReminderReceiver : BroadcastReceiver() {

  @EntryPoint
  @InstallIn(SingletonComponent::class)
  interface ReminderEntryPoint {
    fun repository(): RoomTodayReminderRepository
    fun alarm(): TodayReminderAlarm
    fun notifier(): TodayReminderNotifier
  }

  override fun onReceive(context: Context, intent: Intent) {
    val entryPoint = EntryPointAccessors.fromApplication(context, ReminderEntryPoint::class.java)
    val pending = goAsync()
    CoroutineScope(Dispatchers.IO).launch {
      try {
        if (intent.action == ACTION_REMIND) {
          // Re-arm from a minute on, so an alarm delivered right at its trigger time can't
          // schedule itself again for the same moment.
          val now = ZonedDateTime.now()
          val reminder = entryPoint.repository().reminder.first()
          entryPoint.alarm().schedule(reminder, now.plusMinutes(1))
          if (reminder.enabled) entryPoint.notifier().notifyTodaysWorkout(reminder, now)
        } else {
          entryPoint.repository().reschedule()
        }
      } finally {
        pending.finish()
      }
    }
  }

  companion object {
    const val ACTION_REMIND = "com.litus_animae.refitted.action.TODAY_REMINDER"
  }
}
