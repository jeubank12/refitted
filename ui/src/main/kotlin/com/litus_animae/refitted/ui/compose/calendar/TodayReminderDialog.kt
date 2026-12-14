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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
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

@Composable
fun TodayReminderDialog(
  onDismiss: () -> Unit,
  model: TodayReminderViewModel = hiltViewModel()
) {
  val stored by model.reminder.collectAsStateWithLifecycle()
  stored?.let {
    TodayReminderDialogContent(
      initial = it,
      onDismiss = onDismiss,
      onSave = { reminder ->
        model.save(reminder)
        onDismiss()
      }
    )
  }
}

private val reminderSaver = Saver<TodayReminder, String>(
  save = { it.encode() },
  restore = { TodayReminder.decode(it) }
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodayReminderDialogContent(
  initial: TodayReminder,
  onDismiss: () -> Unit,
  onSave: (TodayReminder) -> Unit
) {
  val context = LocalContext.current
  var draft by rememberSaveable(stateSaver = reminderSaver) { mutableStateOf(initial) }
  var pickingTime by rememberSaveable { mutableStateOf(false) }
  var notificationsBlocked by rememberSaveable { mutableStateOf(false) }

  val requestPermission = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (granted) onSave(draft) else notificationsBlocked = true
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.daily_reminder_title)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.daily_reminder_description))
        Row(
          Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Text(stringResource(R.string.daily_reminder_enabled))
          Switch(checked = draft.enabled, onCheckedChange = { draft = draft.copy(enabled = it) })
        }
        if (draft.enabled) {
          Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Text(stringResource(R.string.daily_reminder_time))
            TextButton(onClick = { pickingTime = true }) {
              Text(draft.time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)))
            }
          }
          FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            weekInLocaleOrder().forEach { day ->
              FilterChip(
                selected = day in draft.days,
                onClick = {
                  draft = draft.copy(days = if (day in draft.days) draft.days - day else draft.days + day)
                },
                label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault())) }
              )
            }
          }
        }
        if (notificationsBlocked) {
          Text(
            stringResource(R.string.daily_reminder_blocked),
            color = MaterialTheme.colorScheme.error
          )
          TextButton(onClick = { context.startActivity(notificationSettings(context)) }) {
            Text(stringResource(R.string.daily_reminder_open_settings))
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = {
        if (draft.enabled && needsNotificationPermission(context)) {
          requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
          onSave(draft)
        }
      }) {
        Text(stringResource(R.string.daily_reminder_save))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text(stringResource(R.string.daily_reminder_cancel))
      }
    }
  )

  if (pickingTime) {
    ReminderTimePicker(
      initial = draft.time,
      onDismiss = { pickingTime = false },
      onConfirm = {
        draft = draft.copy(time = it)
        pickingTime = false
      }
    )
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
private fun TodayReminderDialogPreview() {
  RefittedTheme {
    TodayReminderDialogContent(
      initial = TodayReminder(enabled = true, days = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)),
      onDismiss = {},
      onSave = {}
    )
  }
}
