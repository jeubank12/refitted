package com.litus_animae.refitted.ui.models

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.google.common.truth.Truth.assertThat
import com.litus_animae.refitted.data.DatabaseBackup
import com.litus_animae.refitted.data.RestoreResult
import com.litus_animae.refitted.ui.models.DatabaseBackupViewModel.Status
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DatabaseBackupViewModelTest {
  private val dispatcher = StandardTestDispatcher()
  private val contentResolver = mockk<ContentResolver>()
  private val backup = mockk<DatabaseBackup>()
  private val uri = mockk<Uri>()
  private val subject by lazy { DatabaseBackupViewModel(contentResolver, backup, mockk(relaxed = true)) }

  @BeforeEach
  fun setUp() {
    Dispatchers.setMain(dispatcher)
    mockkStatic(DocumentsContract::class)
    every { DocumentsContract.deleteDocument(any(), any()) } returns true
  }

  @AfterEach
  fun tearDown() {
    Dispatchers.resetMain()
    unmockkStatic(DocumentsContract::class)
  }

  private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) { block() }

  @Nested
  @DisplayName("export")
  inner class Export {
    @Test
    fun `reports success without a restart once the backup is written`() = test {
      every { contentResolver.openOutputStream(uri) } returns ByteArrayOutputStream()
      coEvery { backup.export(any()) } returns Unit

      subject.export(uri)
      assertThat(subject.status.value).isEqualTo(Status.InProgress)
      advanceUntilIdle()

      assertThat(subject.status.value).isInstanceOf(Status.Notice::class.java)
    }

    @Test
    fun `doesn't touch the database or ask for a restart when the file can't be opened`() = test {
      every { contentResolver.openOutputStream(uri) } returns null

      subject.export(uri)
      advanceUntilIdle()

      assertThat(subject.status.value).isInstanceOf(Status.Notice::class.java)
      coVerify(exactly = 0) { backup.export(any()) }
    }

    @Test
    fun `deletes the partial file and reports the failure without a restart when writing fails`() = test {
      every { contentResolver.openOutputStream(uri) } returns ByteArrayOutputStream()
      coEvery { backup.export(any()) } throws IOException("disk full")

      subject.export(uri)
      advanceUntilIdle()

      assertThat(subject.status.value).isInstanceOf(Status.Notice::class.java)
      verify { DocumentsContract.deleteDocument(contentResolver, uri) }
    }

    @Test
    fun `lets cancellation through instead of reporting a failure`() = test {
      every { contentResolver.openOutputStream(uri) } returns ByteArrayOutputStream()
      coEvery { backup.export(any()) } throws CancellationException("cancelled")

      subject.export(uri)
      advanceUntilIdle()

      assertThat(subject.status.value).isEqualTo(Status.InProgress)
      verify(exactly = 0) { DocumentsContract.deleteDocument(any(), any()) }
    }
  }

  @Nested
  @DisplayName("restore")
  inner class Restore {
    private fun restore(result: RestoreResult) {
      every { contentResolver.openInputStream(uri) } returns ByteArrayInputStream(ByteArray(0))
      coEvery { backup.restore(any()) } returns result
      subject.requestRestore(uri)
      subject.confirmRestore()
    }

    @Test
    fun `waits for confirmation before restoring`() = test {
      subject.requestRestore(uri)
      advanceUntilIdle()

      assertThat(subject.status.value).isEqualTo(Status.ConfirmRestore(uri))
      coVerify(exactly = 0) { backup.restore(any()) }
    }

    @Test
    fun `does nothing when confirmed without a pending file`() = test {
      subject.confirmRestore()
      advanceUntilIdle()

      assertThat(subject.status.value).isEqualTo(Status.Idle)
    }

    @Test
    fun `asks for a restart after a successful restore`() = test {
      restore(RestoreResult.Restored)
      advanceUntilIdle()

      assertThat(subject.status.value).isInstanceOf(Status.RestartRequired::class.java)
    }

    @Test
    fun `rejects without a restart when the file isn't a backup`() = test {
      restore(RestoreResult.NotARefittedBackup)
      advanceUntilIdle()

      assertThat(subject.status.value).isInstanceOf(Status.Notice::class.java)
    }

    @Test
    fun `rejects without a restart when the backup is newer than the app`() = test {
      restore(RestoreResult.NewerThanApp(backupVersion = 16, appVersion = 15))
      advanceUntilIdle()

      val status = subject.status.value
      assertThat(status).isInstanceOf(Status.Notice::class.java)
      assertThat((status as Status.Notice).message).contains("16")
    }

    @Test
    fun `rejects without touching the database when the file can't be opened`() = test {
      every { contentResolver.openInputStream(uri) } throws FileNotFoundException()
      subject.requestRestore(uri)
      subject.confirmRestore()
      advanceUntilIdle()

      assertThat(subject.status.value).isInstanceOf(Status.Notice::class.java)
      coVerify(exactly = 0) { backup.restore(any()) }
    }

    @Test
    fun `asks for a restart when the restore itself fails`() = test {
      every { contentResolver.openInputStream(uri) } returns ByteArrayInputStream(ByteArray(0))
      coEvery { backup.restore(any()) } throws IOException("read failed")
      subject.requestRestore(uri)
      subject.confirmRestore()
      advanceUntilIdle()

      assertThat(subject.status.value).isInstanceOf(Status.RestartRequired::class.java)
    }
  }
}
