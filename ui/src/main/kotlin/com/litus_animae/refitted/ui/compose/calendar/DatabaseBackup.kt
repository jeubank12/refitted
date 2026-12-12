package com.litus_animae.refitted.ui.compose.calendar

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.litus_animae.refitted.ui.models.DatabaseBackupViewModel
import com.litus_animae.refitted.ui.models.DatabaseBackupViewModel.Status
import java.time.LocalDate

class DatabaseBackupLaunchers(val backUp: (() -> Unit)?, val restore: () -> Unit)

@Composable
fun rememberDatabaseBackupLaunchers(model: DatabaseBackupViewModel): DatabaseBackupLaunchers {
  val create = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/octet-stream")
  ) { uri -> uri?.let(model::export) }
  val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    uri?.let(model::requestRestore)
  }
  return remember(create, open) {
    DatabaseBackupLaunchers(
      backUp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        { create.launch("refitted-backup-${LocalDate.now()}.db") }
      } else null,
      restore = { open.launch(arrayOf("*/*")) },
    )
  }
}

@Composable
fun DatabaseBackupDialogs(model: DatabaseBackupViewModel) {
  val status by model.status.collectAsStateWithLifecycle()
  val context = LocalContext.current
  when (val current = status) {
    Status.Idle -> {}
    is Status.ConfirmRestore -> AlertDialog(
      onDismissRequest = model::dismiss,
      title = { Text("Restore data") },
      text = { Text("This replaces all workouts and records on this device with the backup. This can't be undone.") },
      confirmButton = { Button(model::confirmRestore) { Text("Replace") } },
      dismissButton = { Button(model::dismiss) { Text("Cancel") } },
    )
    Status.InProgress -> AlertDialog(
      onDismissRequest = {},
      text = { CircularProgressIndicator() },
      confirmButton = {},
    )
    is Status.Notice -> AlertDialog(
      onDismissRequest = model::dismiss,
      text = { Text(current.message) },
      confirmButton = { Button(model::dismiss) { Text("OK") } },
    )
    is Status.RestartRequired -> AlertDialog(
      onDismissRequest = {},
      text = { Text(current.message) },
      confirmButton = { Button({ context.restartApp() }) { Text("Restart") } },
    )
  }
}

private fun Context.restartApp() {
  val launch = checkNotNull(packageManager.getLaunchIntentForPackage(packageName))
  startActivity(Intent.makeRestartActivityTask(launch.component))
  Runtime.getRuntime().exit(0)
}
