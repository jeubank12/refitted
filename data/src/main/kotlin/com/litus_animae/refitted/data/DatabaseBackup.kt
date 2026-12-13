package com.litus_animae.refitted.data

import java.io.InputStream
import java.io.OutputStream

/**
 * Whole-database export and restore, for moving data between installs that can't update in
 * place (e.g. a Play internal-sharing build signed with a different key).
 *
 * [export] snapshots the live database without closing it. [restore] has to close the live
 * database to swap the file in, so after [RestoreResult.Restored] the app must restart the
 * process before touching any repository again. A rejected restore leaves the database open and
 * untouched.
 */
interface DatabaseBackup {
  suspend fun export(destination: OutputStream)
  suspend fun restore(source: InputStream): RestoreResult
}

sealed interface RestoreResult {
  data object Restored : RestoreResult
  data object NotARefittedBackup : RestoreResult
  data class NewerThanApp(val backupVersion: Int, val appVersion: Int) : RestoreResult
}
