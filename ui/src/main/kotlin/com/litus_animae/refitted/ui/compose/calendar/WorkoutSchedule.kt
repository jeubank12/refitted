package com.litus_animae.refitted.ui.compose.calendar

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.litus_animae.refitted.data.models.WorkoutPlan
import com.litus_animae.refitted.data.reminder.TodayReminder
import com.litus_animae.refitted.ui.R
import com.litus_animae.refitted.ui.compose.util.RefittedTheme
import com.litus_animae.refitted.ui.models.TodayReminderViewModel
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/** The plan's calendar choice and the daily reminder, inline on the calendar page. */
@Composable
fun WorkoutScheduleSection(
  plan: WorkoutPlan,
  onSetFollowsCalendar: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
  model: TodayReminderViewModel = hiltViewModel()
) {
  val reminder by model.reminder.collectAsStateWithLifecycle()
  Card(modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
      Text(stringResource(R.string.schedule_title), style = MaterialTheme.typography.titleMedium)
      reminder?.let {
        WorkoutScheduleControls(plan.followsCalendar, onSetFollowsCalendar, it, model::save)
      }
    }
  }
}

/** The same controls as [WorkoutScheduleSection], for layouts with no room to show it inline. */
@Composable
fun WorkoutScheduleDialog(
  plan: WorkoutPlan,
  onSetFollowsCalendar: (Boolean) -> Unit,
  onDismiss: () -> Unit,
  model: TodayReminderViewModel = hiltViewModel()
) {
  val reminder by model.reminder.collectAsStateWithLifecycle()
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.schedule_title)) },
    text = {
      reminder?.let {
        WorkoutScheduleControls(plan.followsCalendar, onSetFollowsCalendar, it, model::save)
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(R.string.schedule_done)) }
    }
  )
}

/**
 * Applies each change as it's made. Turning the reminder on asks for notification permission
 * first, and only saves once it's granted.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkoutScheduleControls(
  followsCalendar: Boolean,
  onSetFollowsCalendar: (Boolean) -> Unit,
  reminder: TodayReminder,
  onSave: (TodayReminder) -> Unit
) {
  val context = LocalContext.current
  var pickingTime by rememberSaveable { mutableStateOf(false) }
  var notificationsBlocked by rememberSaveable { mutableStateOf(false) }
  val requestPermission = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (granted) onSave(reminder.copy(enabled = true)) else notificationsBlocked = true
  }

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    SwitchRow(
      label = stringResource(R.string.schedule_follow_calendar),
      supporting = stringResource(
        if (followsCalendar) R.string.schedule_follow_calendar_on else R.string.schedule_follow_calendar_off
      ),
      checked = followsCalendar,
      onCheckedChange = onSetFollowsCalendar
    )
    HorizontalDivider()
    SwitchRow(
      label = stringResource(R.string.daily_reminder_title),
      supporting = stringResource(
        if (followsCalendar) R.string.daily_reminder_description_calendar
        else R.string.daily_reminder_description_sequence
      ),
      checked = reminder.enabled,
      onCheckedChange = { enable ->
        when {
          !enable -> onSave(reminder.copy(enabled = false))
          needsNotificationPermission(context) ->
            requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
          else -> onSave(reminder.copy(enabled = true))
        }
      }
    )
    if (reminder.enabled) {
      Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Text(stringResource(R.string.daily_reminder_time))
        TextButton(onClick = { pickingTime = true }) {
          Text(reminder.time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)))
        }
      }
      if (!followsCalendar) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
          weekInLocaleOrder().forEach { day ->
            FilterChip(
              selected = reminder.remindsOn(day),
              onClick = {
                val days = if (reminder.remindsOn(day)) reminder.days - day else reminder.days + day
                onSave(reminder.copy(days = days))
              },
              label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault())) }
            )
          }
        }
      }
    }
    if (notificationsBlocked && !reminder.enabled) {
      Text(stringResource(R.string.daily_reminder_blocked), color = MaterialTheme.colorScheme.error)
      TextButton(onClick = { context.startActivity(notificationSettings(context)) }) {
        Text(stringResource(R.string.daily_reminder_open_settings))
      }
    }
  }

  if (pickingTime) {
    ReminderTimePicker(
      initial = reminder.time,
      onDismiss = { pickingTime = false },
      onConfirm = {
        onSave(reminder.copy(time = it))
        pickingTime = false
      }
    )
  }
}

@Composable
private fun SwitchRow(
  label: String,
  supporting: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit
) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
      Text(label, style = MaterialTheme.typography.bodyLarge)
      Text(
        supporting,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderTimePicker(
  initial: LocalTime,
  onDismiss: () -> Unit,
  onConfirm: (LocalTime) -> Unit
) {
  val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute)
  AlertDialog(
    onDismissRequest = onDismiss,
    text = { TimePicker(state, Modifier.padding(top = 8.dp)) },
    confirmButton = {
      TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) {
        Text(stringResource(R.string.daily_reminder_save))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text(stringResource(R.string.daily_reminder_cancel))
      }
    }
  )
}

private fun weekInLocaleOrder(): List<DayOfWeek> {
  val first = WeekFields.of(Locale.getDefault()).firstDayOfWeek
  return (0L until 7L).map { first.plus(it) }
}

private fun needsNotificationPermission(context: Context): Boolean =
  Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

private fun notificationSettings(context: Context): Intent =
  Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

@Preview
@Composable
private fun WorkoutScheduleControlsPreview() {
  RefittedTheme {
    Card {
      Column(Modifier.padding(16.dp)) {
        var followsCalendar by remember { mutableStateOf(false) }
        var reminder by remember {
          mutableStateOf(TodayReminder(enabled = true, days = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)))
        }
        WorkoutScheduleControls(followsCalendar, { followsCalendar = it }, reminder, { reminder = it })
      }
    }
  }
}
