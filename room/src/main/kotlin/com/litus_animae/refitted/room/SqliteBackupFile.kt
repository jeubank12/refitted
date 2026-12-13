package com.litus_animae.refitted.room

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal object SqliteBackupFile {
  private val MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
  private const val HEADER_SIZE = 100
  private const val USER_VERSION_OFFSET = 60

  /** Room records its schema version as SQLite's `user_version`, stored in the file header. */
  fun userVersion(file: File): Int? {
    if (file.length() < HEADER_SIZE) return null
    val header = ByteArray(HEADER_SIZE).also { RandomAccessFile(file, "r").use { raf -> raf.readFully(it) } }
    if (!header.copyOf(MAGIC.size).contentEquals(MAGIC)) return null
    return ByteBuffer.wrap(header, USER_VERSION_OFFSET, Int.SIZE_BYTES).int
  }

  /** Must only run while the database is closed - stale -wal/-shm files would be replayed over the backup. */
  fun replace(dbFile: File, backup: File) {
    val incoming = backup.copyTo(File(dbFile.path + ".restoring"), overwrite = true)
    listOf("-wal", "-shm", "-journal").forEach { File(dbFile.path + it).delete() }
    Files.move(incoming.toPath(), dbFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
  }
}
