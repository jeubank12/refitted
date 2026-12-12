package com.litus_animae.refitted.ui.models

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.litus_animae.refitted.data.DatabaseBackup
import com.litus_animae.refitted.data.RestoreResult
import com.litus_animae.refitted.util.LogUtil
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.Closeable
import javax.inject.Inject

@HiltViewModel
class DatabaseBackupViewModel @Inject constructor(
  private val contentResolver: ContentResolver,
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
      val stream = openOrNull { contentResolver.openOutputStream(destination) }
      _status.value = if (stream == null) {
        Status.Rejected(COULD_NOT_OPEN)
      } else try {
        stream.use { backup.export(it) }
        Status.RestartRequired("Backup saved. Refitted will now restart.")
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        log.e(TAG, "Backup failed", e)
        deletePartial(destination)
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
      val stream = openOrNull { contentResolver.openInputStream(source) }
      _status.value = if (stream == null) {
        Status.Rejected(COULD_NOT_OPEN)
      } else try {
        when (val result = stream.use { backup.restore(it) }) {
          RestoreResult.Restored -> Status.RestartRequired("Data restored. Refitted will now restart.")
          RestoreResult.NotARefittedBackup -> Status.Rejected("That file isn't a Refitted backup.")
          is RestoreResult.NewerThanApp -> Status.Rejected(
            "That backup is from a newer version of Refitted (schema ${result.backupVersion}, " +
              "this app supports ${result.appVersion}). Update the app first."
          )
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        log.e(TAG, "Restore failed", e)
        Status.RestartRequired("Restore failed: ${e.message}. Refitted will now restart.")
      }
    }
  }

  fun dismiss() {
    _status.value = Status.Idle
  }

  private fun <T : Closeable> openOrNull(open: () -> T?): T? = try {
    open()
  } catch (e: Exception) {
    log.e(TAG, "Could not open the chosen file", e)
    null
  }

  private fun deletePartial(destination: Uri) {
    try {
      DocumentsContract.deleteDocument(contentResolver, destination)
    } catch (e: Exception) {
      log.w(TAG, "Could not delete partial backup", e)
    }
  }

  private companion object {
    const val TAG = "DatabaseBackupViewModel"
    const val COULD_NOT_OPEN = "Couldn't open the chosen file."
  }
}
