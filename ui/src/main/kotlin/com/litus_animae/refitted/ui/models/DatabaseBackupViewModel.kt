package com.litus_animae.refitted.ui.models

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.litus_animae.refitted.data.DatabaseBackup
import com.litus_animae.refitted.data.RestoreResult
import com.litus_animae.refitted.util.LogUtil
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DatabaseBackupViewModel @Inject constructor(
  @param:ApplicationContext private val context: Context,
  private val backup: DatabaseBackup,
  private val log: LogUtil,
) : ViewModel() {
  sealed interface Status {
    data object Idle : Status
    data class ConfirmRestore(val source: Uri) : Status
    data object InProgress : Status
    data class Rejected(val message: String) : Status
    data class RestartRequired(val message: String) : Status
  }

  private val _status = MutableStateFlow<Status>(Status.Idle)
  val status: StateFlow<Status> = _status.asStateFlow()

  fun export(destination: Uri) {
    _status.value = Status.InProgress
    viewModelScope.launch {
      _status.value = try {
        val stream = checkNotNull(context.contentResolver.openOutputStream(destination))
        stream.use { backup.export(it) }
        Status.RestartRequired("Backup saved. Refitted will now restart.")
      } catch (e: Exception) {
        log.e(TAG, "Backup failed", e)
        Status.RestartRequired("Backup failed: ${e.message}. Refitted will now restart.")
      }
    }
  }

  fun requestRestore(source: Uri) {
    _status.value = Status.ConfirmRestore(source)
  }

  fun confirmRestore() {
    val source = (_status.value as? Status.ConfirmRestore)?.source ?: return
    _status.value = Status.InProgress
    viewModelScope.launch {
      _status.value = try {
        val stream = checkNotNull(context.contentResolver.openInputStream(source))
        when (val result = stream.use { backup.restore(it) }) {
          RestoreResult.Restored -> Status.RestartRequired("Data restored. Refitted will now restart.")
          RestoreResult.NotARefittedBackup -> Status.Rejected("That file isn't a Refitted backup.")
          is RestoreResult.NewerThanApp -> Status.Rejected(
            "That backup is from a newer version of Refitted (schema ${result.backupVersion}, " +
              "this app supports ${result.appVersion}). Update the app first."
          )
        }
      } catch (e: Exception) {
        log.e(TAG, "Restore failed", e)
        Status.RestartRequired("Restore failed: ${e.message}. Refitted will now restart.")
      }
    }
  }

  fun dismiss() {
    _status.value = Status.Idle
  }

  private companion object {
    const val TAG = "DatabaseBackupViewModel"
  }
}
