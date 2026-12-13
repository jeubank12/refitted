package com.litus_animae.refitted.room

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.sqlite.db.SupportSQLiteDatabase
import com.litus_animae.refitted.data.DatabaseBackup
import com.litus_animae.refitted.data.RestoreResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject

internal data class BackupInspection(
  val isIntact: Boolean,
  val hasSetRecordTable: Boolean,
  val identityHash: String?,
)

class RoomDatabaseBackup internal constructor(
  private val context: Context,
  private val roomProvider: RefittedRoomProvider,
  private val inspect: (File) -> BackupInspection?,
) : DatabaseBackup {
  @Inject
  constructor(
    @ApplicationContext context: Context,
    roomProvider: RefittedRoomProvider,
  ) : this(context, roomProvider, ::inspectSqliteFile)

  private val room get() = roomProvider.refittedRoom
  private val dbFile get() = context.getDatabasePath(room.openHelper.databaseName)

  /** `VACUUM INTO` needs SQLite 3.27, which Android only ships from API 30. */
  override suspend fun export(destination: OutputStream) {
    withContext(Dispatchers.IO) {
      val snapshot = File(context.cacheDir, "export.db")
      snapshot.delete()
      try {
        room.openHelper.writableDatabase.execSQL("VACUUM INTO ?", arrayOf(snapshot.path))
        snapshot.inputStream().use { it.copyTo(destination) }
      } finally {
        snapshot.delete()
      }
    }
  }

  override suspend fun restore(source: InputStream): RestoreResult = withContext(Dispatchers.IO) {
    val staged = File.createTempFile("restore", ".db", context.cacheDir)
    try {
      staged.outputStream().use { source.copyTo(it) }
      val backupVersion = SqliteBackupFile.userVersion(staged)
      val inspection = backupVersion?.let { inspect(staged) }
      val appDb = room.openHelper.readableDatabase
      val appVersion = appDb.version
      when {
        backupVersion == null || backupVersion < 1 || inspection == null ||
          !inspection.isIntact || !inspection.hasSetRecordTable ->
          RestoreResult.NotARefittedBackup
        backupVersion > appVersion -> RestoreResult.NewerThanApp(backupVersion, appVersion)
        backupVersion == appVersion && inspection.identityHash != appDb.identityHash() ->
          RestoreResult.NotARefittedBackup
        else -> {
          SqliteBackupFile.replace(closeCheckpointed(), staged)
          RestoreResult.Restored
        }
      }
    } finally {
      listOf("", "-wal", "-shm", "-journal").forEach { File(staged.path + it).delete() }
    }
  }

  private fun closeCheckpointed(): File {
    val file = dbFile
    room.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
    room.close()
    check(File(file.path + "-wal").length() == 0L) { "WAL not fully checkpointed" }
    return file
  }

  private fun SupportSQLiteDatabase.identityHash(): String? =
    query(IDENTITY_HASH_QUERY).use { if (it.moveToFirst()) it.getString(0) else null }
}

private const val IDENTITY_HASH_QUERY = "SELECT identity_hash FROM room_master_table LIMIT 1"

internal fun inspectSqliteFile(file: File): BackupInspection? = try {
  SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
    BackupInspection(
      isIntact = db.rawQuery("PRAGMA quick_check", null)
        .use { it.moveToFirst() && it.getString(0) == "ok" },
      hasSetRecordTable = db.rawQuery(
        "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'SetRecord'", null
      ).use { it.moveToFirst() },
      identityHash = db.rawQuery(IDENTITY_HASH_QUERY, null)
        .use { if (it.moveToFirst()) it.getString(0) else null },
    )
  }
} catch (_: SQLiteException) {
  null
}
