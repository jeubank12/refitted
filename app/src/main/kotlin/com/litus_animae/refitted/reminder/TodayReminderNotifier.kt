package com.litus_animae.refitted.reminder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.litus_animae.refitted.R
import com.litus_animae.refitted.RefittedComposeActivity
import com.litus_animae.refitted.data.reminder.nextWorkoutDay
import com.litus_animae.refitted.data.reminder.workedOutSince
import com.litus_animae.refitted.room.RefittedRoomProvider
import com.litus_animae.refitted.room.RoomSavedStateRepository
import com.litus_animae.refitted.ui.compose.DeepLinks
import com.litus_animae.refitted.util.SavedStateKeys
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.ZonedDateTime
import javax.inject.Inject

class TodayReminderNotifier @Inject constructor(
  @ApplicationContext private val context: Context,
  private val roomProvider: RefittedRoomProvider,
  private val savedState: RoomSavedStateRepository
) {
  /**
   * Posts the selected plan's next day, unless the user already worked out today or there is
   * nothing left to do.
   */
  suspend fun notifyNextWorkout(now: ZonedDateTime = ZonedDateTime.now()) {
    if (!canNotify()) return
    val planName = savedState.getState(SavedStateKeys.SelectedPlan).first()?.value ?: return
    val database = roomProvider.refittedRoom
    val plan = database.getWorkoutPlanDao().getByName(planName)?.toDomain() ?: return
    val completed = database.getExerciseDao().getDayCompletions(planName).first()
      .associate { it.day to it.completed }

    val startOfToday = now.toLocalDate().atStartOfDay(now.zone).toInstant()
    if (plan.workedOutSince(completed, startOfToday)) return
    val day = plan.nextWorkoutDay(completed) ?: return

    val exercises = database.getExerciseDao().loadDayExerciseSets(day.toString(), planName)
      .distinctBy { it.primaryStep }
      .map { it.name.substringAfter('_') }
    val text = when {
      exercises.isEmpty() -> context.getString(R.string.today_reminder_text_empty)
      exercises.size <= MAX_LISTED_EXERCISES -> exercises.joinToString(", ")
      else -> context.getString(
        R.string.today_reminder_text_more,
        exercises.take(MAX_LISTED_EXERCISES).joinToString(", "),
        exercises.size - MAX_LISTED_EXERCISES
      )
    }

    val open = Intent(Intent.ACTION_VIEW, DeepLinks.workoutDay(plan.workout, day), context, RefittedComposeActivity::class.java)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    val notification = Notification.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification_workout)
      .setContentTitle(context.getString(R.string.today_reminder_title, day, plan.workout))
      .setContentText(text)
      .setStyle(Notification.BigTextStyle().bigText(text))
      .setCategory(Notification.CATEGORY_REMINDER)
      .setAutoCancel(true)
      .setContentIntent(
        PendingIntent.getActivity(
          context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
      )
      .build()

    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
      NotificationChannel(
        CHANNEL_ID,
        context.getString(R.string.today_reminder_channel),
        NotificationManager.IMPORTANCE_DEFAULT
      )
    )
    manager.notify(NOTIFICATION_ID, notification)
  }

  private fun canNotify(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
      context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

  companion object {
    private const val CHANNEL_ID = "today_reminder"
    private const val NOTIFICATION_ID = 1
    private const val MAX_LISTED_EXERCISES = 3
  }
}
