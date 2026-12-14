package com.litus_animae.refitted.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.litus_animae.refitted.data.reminder.TodayReminder
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZonedDateTime
import javax.inject.Inject

/**
 * Keeps one pending alarm for the next [TodayReminder] trigger. Inexact on purpose: a reminder a
 * few minutes late is fine, and exact alarms need a permission the user has to grant in settings.
 */
class TodayReminderAlarm @Inject constructor(
  @ApplicationContext private val context: Context
) {
  fun schedule(reminder: TodayReminder, after: ZonedDateTime = ZonedDateTime.now()) {
    val alarms = context.getSystemService(AlarmManager::class.java)
    val operation = PendingIntent.getBroadcast(
      context,
      0,
      Intent(context, TodayReminderReceiver::class.java).setAction(TodayReminderReceiver.ACTION_REMIND),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
    val trigger = reminder.nextTrigger(after)
    if (trigger == null) {
      alarms.cancel(operation)
    } else {
      alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger.toInstant().toEpochMilli(), operation)
    }
  }
}
