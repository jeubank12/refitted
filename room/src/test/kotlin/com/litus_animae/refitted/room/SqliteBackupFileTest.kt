package com.litus_animae.refitted.room

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.ByteBuffer

class SqliteBackupFileTest {
  @TempDir
  lateinit var dir: File

  private fun sqliteFile(userVersion: Int, magic: String = "SQLite format 3\u0000"): File {
    val header = ByteBuffer.allocate(4096)
    header.put(magic.toByteArray(Charsets.US_ASCII))
    header.putInt(60, userVersion)
    return File(dir, "backup.db").apply { writeBytes(header.array()) }
  }

  @Nested
  @DisplayName("userVersion")
  inner class UserVersion {
    @Test
    fun `reads the schema version from a SQLite header`() {
      assertThat(SqliteBackupFile.userVersion(sqliteFile(15))).isEqualTo(15)
    }

    @Test
    fun `rejects a file without the SQLite magic`() {
      assertThat(SqliteBackupFile.userVersion(sqliteFile(15, magic = "not a database!\u0000"))).isNull()
    }

    @Test
    fun `rejects a file shorter than the header`() {
      val file = File(dir, "short.db").apply { writeBytes("SQLite format 3\u0000".toByteArray()) }
      assertThat(SqliteBackupFile.userVersion(file)).isNull()
    }
  }

  @Nested
  @DisplayName("replace")
  inner class Replace {
    @Test
    fun `overwrites the database and removes its sidecar files`() {
      val db = File(dir, "app.db").apply { writeText("old") }
      val sidecars = listOf("-wal", "-shm", "-journal").map { File(db.path + it).apply { writeText("stale") } }
      val backup = File(dir, "incoming.db").apply { writeText("new") }

      SqliteBackupFile.replace(db, backup)

      assertThat(db.readText()).isEqualTo("new")
      sidecars.forEach { assertThat(it.exists()).isFalse() }
    }

    @Test
    fun `works when no sidecar files exist`() {
      val db = File(dir, "app.db")
      val backup = File(dir, "incoming.db").apply { writeText("new") }

      SqliteBackupFile.replace(db, backup)

      assertThat(db.readText()).isEqualTo("new")
    }
  }
}
