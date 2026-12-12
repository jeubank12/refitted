package com.litus_animae.refitted.room

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.litus_animae.refitted.data.DatabaseBackup
import com.litus_animae.refitted.data.RestoreResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject

class RoomDatabaseBackup @Inject constructor(
  @ApplicationContext private val context: Context,
  private val roomProvider: RefittedRoomProvider,
) : DatabaseBackup {
  private val room get() = roomProvider.refittedRoom
  private val dbFile get() = context.getDatabasePath(room.openHelper.databaseName)

  override suspend fun export(destination: OutputStream) {
    withContext(Dispatchers.IO) {
      closeCheckpointed().inputStream().use { it.copyTo(destination) }
    }
  }

  override suspend fun restore(source: InputStream): RestoreResult = withContext(Dispatchers.IO) {
    val staged = File.createTempFile("restore", ".db", context.cacheDir)
    try {
      staged.outputStream().use { source.copyTo(it) }
      val backupVersion = SqliteBackupFile.userVersion(staged)
      val appVersion = room.openHelper.readableDatabase.version
      when {
        backupVersion == null || backupVersion < 1 || !hasSetRecordTable(staged) ->
          RestoreResult.NotARefittedBackup
        backupVersion > appVersion -> RestoreResult.NewerThanApp(backupVersion, appVersion)
        else -> {
          SqliteBackupFile.replace(closeCheckpointed(), staged)
          RestoreResult.Restored
        }
      }
    } finally {
      staged.delete()
    }
  }

  private fun closeCheckpointed(): File {
    val file = dbFile
    room.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
    room.close()
    check(File(file.path + "-wal").length() == 0L) { "WAL not fully checkpointed" }
    return file
  }

  private fun hasSetRecordTable(file: File): Boolean = try {
    SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
      db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'SetRecord'", null)
        .use { it.moveToFirst() }
    }
  } catch (_: SQLiteException) {
    false
  }
}
