package com.litus_animae.refitted.room

import android.content.Context
import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.google.common.truth.Truth.assertThat
import com.litus_animae.refitted.data.RestoreResult
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

class RoomDatabaseBackupTest {
  @TempDir
  lateinit var dir: File

  private val appVersion = 15
  private val appHash = "app-hash"
  private val db = mockk<SupportSQLiteDatabase>()
  private val room = mockk<RefittedRoom>(relaxUnitFun = true)
  private lateinit var dbFile: File
  private var inspection: BackupInspection? = BackupInspection(isIntact = true, hasSetRecordTable = true, identityHash = appHash)

  private val subject by lazy {
    val context = mockk<Context>()
    every { context.cacheDir } returns dir
    every { context.getDatabasePath("app.db") } returns dbFile
    RoomDatabaseBackup(context, mockk { every { refittedRoom } returns room }) { inspection }
  }

  private fun cursor(value: String? = null) = mockk<Cursor>(relaxed = true) {
    every { moveToFirst() } returns true
    every { getString(0) } returns value
  }

  private fun sqliteBytes(userVersion: Int): ByteArray = ByteBuffer.allocate(4096).apply {
    put("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII))
    putInt(60, userVersion)
  }.array()

  @BeforeEach
  fun setUp() {
    dbFile = File(dir, "app.db").apply { writeText("live") }
    val helper = mockk<SupportSQLiteOpenHelper> {
      every { databaseName } returns "app.db"
      every { readableDatabase } returns db
      every { writableDatabase } returns db
    }
    every { room.openHelper } returns helper
    every { db.version } returns appVersion
    every { db.query("PRAGMA wal_checkpoint(TRUNCATE)") } returns cursor()
    every { db.query(match<String> { it.contains("room_master_table") }) } returns cursor(appHash)
  }

  @Nested
  @DisplayName("restore")
  inner class Restore {
    private fun restore(bytes: ByteArray) = runTest {
      result = subject.restore(bytes.inputStream())
    }

    private var result: RestoreResult? = null

    private fun assertRejectedUntouched(expected: RestoreResult) {
      assertThat(result).isEqualTo(expected)
      assertThat(dbFile.readText()).isEqualTo("live")
      verify(exactly = 0) { room.close() }
    }

    @Test
    fun `rejects a file that isn't SQLite`() {
      restore("not a database".toByteArray())
      assertRejectedUntouched(RestoreResult.NotARefittedBackup)
    }

    @Test
    fun `rejects a file that fails the integrity check`() {
      inspection = inspection!!.copy(isIntact = false)
      restore(sqliteBytes(appVersion))
      assertRejectedUntouched(RestoreResult.NotARefittedBackup)
    }

    @Test
    fun `rejects a SQLite file without Refitted's tables`() {
      inspection = inspection!!.copy(hasSetRecordTable = false)
      restore(sqliteBytes(appVersion))
      assertRejectedUntouched(RestoreResult.NotARefittedBackup)
    }

    @Test
    fun `rejects a file the inspector can't open`() {
      inspection = null
      restore(sqliteBytes(appVersion))
      assertRejectedUntouched(RestoreResult.NotARefittedBackup)
    }

    @Test
    fun `rejects a backup from a newer schema`() {
      restore(sqliteBytes(appVersion + 1))
      assertRejectedUntouched(RestoreResult.NewerThanApp(appVersion + 1, appVersion))
    }

    @Test
    fun `rejects a same-version backup whose schema doesn't match`() {
      inspection = inspection!!.copy(identityHash = "other-hash")
      restore(sqliteBytes(appVersion))
      assertRejectedUntouched(RestoreResult.NotARefittedBackup)
    }

    @Test
    fun `accepts an older backup even though its schema hash differs`() {
      inspection = inspection!!.copy(identityHash = "old-hash")
      val bytes = sqliteBytes(appVersion - 1)
      restore(bytes)
      assertThat(result).isEqualTo(RestoreResult.Restored)
      assertThat(dbFile.readBytes()).isEqualTo(bytes)
    }

    @Test
    fun `checkpoints and closes the database before swapping in a matching backup`() {
      val bytes = sqliteBytes(appVersion)
      restore(bytes)
      assertThat(result).isEqualTo(RestoreResult.Restored)
      assertThat(dbFile.readBytes()).isEqualTo(bytes)
      verifyOrder {
        db.query("PRAGMA wal_checkpoint(TRUNCATE)")
        room.close()
      }
    }

    @Test
    fun `cleans up the staged copy`() {
      restore(sqliteBytes(appVersion))
      assertThat(dir.listFiles()!!.map { it.name }).containsExactly("app.db")
    }
  }

  @Nested
  @DisplayName("export")
  inner class Export {
    @Test
    fun `checkpoints and closes the database, then copies it`() = runTest {
      val out = ByteArrayOutputStream()
      subject.export(out)
      assertThat(out.toString()).isEqualTo("live")
      verifyOrder {
        db.query("PRAGMA wal_checkpoint(TRUNCATE)")
        room.close()
      }
    }

    @Test
    fun `fails rather than exporting a file with an unmerged WAL`() = runTest {
      File(dbFile.path + "-wal").writeText("pending")
      assertThrows<IllegalStateException> { subject.export(ByteArrayOutputStream()) }
    }
  }
}
