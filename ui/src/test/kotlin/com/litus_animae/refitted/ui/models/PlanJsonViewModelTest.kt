package com.litus_animae.refitted.ui.models

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.google.common.truth.Truth.assertThat
import com.litus_animae.refitted.data.ExerciseRepository
import com.litus_animae.refitted.data.WorkoutPlanRepository
import com.litus_animae.refitted.data.json.PlanJson
import com.litus_animae.refitted.data.models.DayTemplate
import com.litus_animae.refitted.data.models.Exercise
import com.litus_animae.refitted.data.models.ExerciseTemplate
import com.litus_animae.refitted.data.models.PlanKind
import com.litus_animae.refitted.data.models.PlanTemplate
import com.litus_animae.refitted.data.models.WorkoutPlan
import com.litus_animae.refitted.ui.models.PlanJsonViewModel.Status
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
import java.io.IOException
import java.io.OutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class PlanJsonViewModelTest {
  private val dispatcher = StandardTestDispatcher()
  private val contentResolver = mockk<ContentResolver>()
  private val repo = mockk<WorkoutPlanRepository>()
  private val uri = mockk<Uri>()
  private val exerciseRepo = mockk<ExerciseRepository>()
  private val subject by lazy { PlanJsonViewModel(contentResolver, repo, exerciseRepo, mockk(relaxed = true)) }

  private val plan = WorkoutPlan("Mine", totalDays = 2, isCustom = true)
  private val day = DayTemplate(
    isRest = false,
    exercises = listOf(
      ExerciseTemplate("1", "Legs_Squat", "Sit back", "", 3, 8, 2, 90, false, "", null, null, emptyList())
    )
  )
  private val template = PlanTemplate("Shared Plan", "", listOf(day))
  private val squat = Exercise("Gym", "Legs_Squat", "Sit back")
  private val pushUps = Exercise("Gym", "Chest_Push Ups", "Hands under shoulders")

  @BeforeEach
  fun setUp() {
    Dispatchers.setMain(dispatcher)
    mockkStatic(DocumentsContract::class)
    every { DocumentsContract.deleteDocument(any(), any()) } returns true
    coEvery { exerciseRepo.availableExercises() } returns listOf(squat, pushUps)
  }

  @AfterEach
  fun tearDown() {
    Dispatchers.resetMain()
    unmockkStatic(DocumentsContract::class)
  }

  private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) { block() }

  // The work runs on Dispatchers.IO, outside the test dispatcher - wait for it to report back.
  private suspend fun settled() = subject.status.first { it != Status.InProgress && it != Status.Idle }

  private fun opening(text: String) {
    every { contentResolver.openInputStream(uri) } returns ByteArrayInputStream(text.toByteArray())
  }

  @Nested
  @DisplayName("export")
  inner class Export {
    @Test
    fun `writes the plan's JSON to the chosen file`() = test {
      val written = ByteArrayOutputStream()
      every { contentResolver.openOutputStream(uri) } returns written
      coEvery { repo.exportCustomPlan(plan) } returns template

      subject.exportPlan(plan, uri)

      assertThat(settled()).isEqualTo(Status.Exported("Plan exported."))
      assertThat(written.toString()).isEqualTo(PlanJson.encode(template))
    }

    @Test
    fun `writes a day's JSON to the chosen file`() = test {
      val written = ByteArrayOutputStream()
      every { contentResolver.openOutputStream(uri) } returns written
      coEvery { repo.exportCustomDay(plan, 2) } returns day

      subject.exportDay(plan, 2, uri)

      assertThat(settled()).isEqualTo(Status.Exported("Day 2 exported."))
      assertThat(written.toString()).isEqualTo(PlanJson.encode(day))
    }

    private val gym = WorkoutPlan("Gym", kind = PlanKind.EQUIPMENT)
    private val program = WorkoutPlan("A Program")

    @Test
    fun `offers each server plan's exercises for the template, libraries first`() = test {
      every { repo.accessibleWorkouts } returns flowOf(listOf(program, gym, WorkoutPlan("Empty")))
      coEvery { exerciseRepo.exercisesInPlans(listOf("Gym")) } returns listOf(squat)
      coEvery { exerciseRepo.exercisesInPlans(listOf("A Program")) } returns listOf(pushUps)
      coEvery { exerciseRepo.exercisesInPlans(listOf("Empty")) } returns emptyList()

      subject.chooseTemplateExercises()

      assertThat(settled()).isEqualTo(
        Status.TemplateExercisesNeeded(
          listOf(PlanJsonViewModel.PlanExercises(gym, listOf(squat)), PlanJsonViewModel.PlanExercises(program, listOf(pushUps)))
        )
      )
    }

    @Test
    fun `writes the chosen exercises as a template`() = test {
      val written = ByteArrayOutputStream()
      every { contentResolver.openOutputStream(uri) } returns written

      subject.exportTemplate(setOf("Legs_Squat"), uri)

      assertThat(settled()).isEqualTo(Status.Exported("Exercise template exported."))
      assertThat(written.toString()).isEqualTo(PlanJson.encodeTemplate(listOf(squat)))
    }

    @Test
    fun `writes the guide alone when no plan is chosen`() = test {
      val written = ByteArrayOutputStream()
      every { contentResolver.openOutputStream(uri) } returns written
      subject.exportTemplate(emptySet(), uri)

      assertThat(settled()).isEqualTo(Status.Exported("Plan format guide exported."))
      assertThat(written.toString()).isEqualTo(PlanJson.encodeTemplate(emptyList()))
      coVerify(exactly = 0) { exerciseRepo.availableExercises() }
    }

    @Test
    fun `refuses an empty template and removes the file`() = test {
      every { contentResolver.openOutputStream(uri) } returns ByteArrayOutputStream()
      subject.exportTemplate(setOf("Core_Plank"), uri)

      assertThat(settled()).isEqualTo(
        Status.Notice("Export failed: Those exercises aren't available. Go online and try again.")
      )
      verify { DocumentsContract.deleteDocument(contentResolver, uri) }
    }

    @Test
    fun `deletes the partial file when writing fails`() = test {
      every { contentResolver.openOutputStream(uri) } returns object : OutputStream() {
        override fun write(b: Int) = throw IOException("disk full")
      }
      coEvery { repo.exportCustomPlan(plan) } returns template

      subject.exportPlan(plan, uri)

      assertThat(settled()).isEqualTo(Status.Notice("Export failed: disk full"))
      verify { DocumentsContract.deleteDocument(contentResolver, uri) }
    }

    @Test
    fun `reports a file that can't be opened`() = test {
      every { contentResolver.openOutputStream(uri) } returns null
      coEvery { repo.exportCustomPlan(plan) } returns template

      subject.exportPlan(plan, uri)

      assertThat(settled()).isEqualTo(Status.Notice("Couldn't open the chosen file."))
    }
  }

  @Nested
  @DisplayName("importPlan")
  inner class ImportPlan {
    @Test
    fun `imports under the file's own name when it's free`() = test {
      opening(PlanJson.encode(template))
      val imported = WorkoutPlan("Shared Plan", totalDays = 1, isCustom = true)
      coEvery { repo.importCustomPlan(template, "Shared Plan") } returns Result.success(imported)

      subject.importPlan(uri)

      assertThat(settled()).isEqualTo(Status.PlanImported(imported))
    }

    @Test
    fun `asks for another name when the file's name is taken, then imports under it`() = test {
      opening(PlanJson.encode(template))
      coEvery { repo.importCustomPlan(template, "Shared Plan") } returns
        Result.failure(IllegalStateException("A plan named \"Shared Plan\" already exists."))
      val imported = WorkoutPlan("Shared Plan 2", totalDays = 1, isCustom = true)
      coEvery { repo.importCustomPlan(template, "Shared Plan 2") } returns Result.success(imported)

      subject.importPlan(uri)
      assertThat(settled()).isEqualTo(
        Status.NameNeeded(template, "Shared Plan", "A plan named \"Shared Plan\" already exists.")
      )

      subject.importPlanAs(" Shared Plan 2 ")
      assertThat(subject.status.first { it !is Status.NameNeeded && it != Status.InProgress })
        .isEqualTo(Status.PlanImported(imported))
    }

    @Test
    fun `asks for a name without trying when the file has none`() = test {
      opening(PlanJson.encode(template.copy(name = "")))

      subject.importPlan(uri)

      assertThat(settled()).isEqualTo(Status.NameNeeded(template.copy(name = ""), "", null))
      coVerify(exactly = 0) { repo.importCustomPlan(any(), any()) }
    }

    @Test
    fun `points a day file at Import day instead`() = test {
      opening(PlanJson.encode(day))

      subject.importPlan(uri)

      assertThat(settled()).isInstanceOf(Status.Notice::class.java)
      coVerify(exactly = 0) { repo.importCustomPlan(any(), any()) }
      coVerify(exactly = 0) { repo.importCustomDays(any(), any()) }
    }

    @Test
    fun `reports why a file was rejected`() = test {
      opening("""{"type": "plan", "version": 9}""")

      subject.importPlan(uri)

      assertThat(settled()).isEqualTo(
        Status.Notice(
          "That file is from a newer version of Refitted (format 9, this app reads 1). Update the app first."
        )
      )
    }

    @Test
    fun `refuses a file too large to be a plan without decoding it`() = test {
      opening("x".repeat(2_000_001))

      subject.importPlan(uri)

      assertThat(settled()).isEqualTo(Status.Notice("That file is too large to be a Refitted plan."))
    }
  }

  @Nested
  @DisplayName("importDays")
  inner class ImportDay {
    @Test
    fun `appends the day and reports the refreshed plan`() = test {
      opening(PlanJson.encode(day))
      coEvery { repo.importCustomDays(plan, listOf(day)) } returns 3..3
      val refreshed = plan.copy(totalDays = 3)
      every { repo.workoutByName("Mine") } returns flowOf(refreshed)

      subject.importDays(plan, uri)

      assertThat(settled()).isEqualTo(Status.DaysImported(refreshed, 3..3))
    }

    @Test
    fun `appends every day of a plan file`() = test {
      val rest = DayTemplate(isRest = true, exercises = emptyList())
      opening(PlanJson.encode(template.copy(days = listOf(day, rest, day))))
      coEvery { repo.importCustomDays(plan, listOf(day, rest, day)) } returns 3..5
      every { repo.workoutByName("Mine") } returns flowOf(plan)

      subject.importDays(plan, uri)

      assertThat(settled()).isEqualTo(Status.DaysImported(plan, 3..5))
    }

    @Test
    fun `refuses a plan file with no days`() = test {
      opening("""{"type": "plan", "version": 1, "name": "Empty"}""")

      subject.importDays(plan, uri)

      assertThat(settled()).isInstanceOf(Status.Notice::class.java)
      coVerify(exactly = 0) { repo.importCustomDays(any(), any()) }
    }
  }

  @Nested
  @DisplayName("exercise matching")
  inner class Matching {
    private val unknownDay = day.copy(
      exercises = day.exercises + day.exercises.first().copy(step = "2", exerciseId = "Chest_Push-up", description = null) +
        day.exercises.first().copy(step = "3", exerciseId = "Legs_Lunge")
    )
    private val unknownPlan = template.copy(days = listOf(unknownDay))

    @Test
    fun `asks for a match for each unknown exercise, in file order`() = test {
      opening(PlanJson.encode(unknownPlan))

      subject.importPlan(uri)

      val asked = settled() as Status.MatchNeeded
      assertThat(asked.unknown).containsExactly("Chest_Push-up", "Legs_Lunge").inOrder()
      assertThat(asked.current).isEqualTo("Chest_Push-up")
      coVerify(exactly = 0) { repo.importCustomPlan(any(), any()) }
    }

    @Test
    fun `offers the file's own catalog first`() = test {
      opening(
        """
        {"type": "plan", "version": 1, "name": "A",
         "exercises": [{"exercise": "Chest_Push Ups"}],
         "days": [{"exercises": [{"exercise": "Chest_Push-up"}]}]}
        """.trimIndent()
      )

      subject.importPlan(uri)

      assertThat((settled() as Status.MatchNeeded).preferred).containsExactly("Chest_Push Ups")
    }

    @Test
    fun `imports with the chosen exercises once every one is matched`() = test {
      opening(PlanJson.encode(unknownPlan))
      val imported = WorkoutPlan("Shared Plan", totalDays = 1, isCustom = true)
      val written = slot<PlanTemplate>()
      coEvery { repo.importCustomPlan(capture(written), "Shared Plan") } returns Result.success(imported)

      subject.importPlan(uri)
      settled()
      subject.chooseMatch(squat)
      subject.previousMatch()
      assertThat((subject.status.value as Status.MatchNeeded).current).isEqualTo("Chest_Push-up")
      subject.chooseMatch(pushUps)
      subject.chooseMatch(squat)

      assertThat(subject.status.first { it is Status.PlanImported }).isEqualTo(Status.PlanImported(imported))
      assertThat(written.captured.days.single().exercises.map { it.exerciseId to it.description })
        .containsExactly(
          "Legs_Squat" to "Sit back",
          "Chest_Push Ups" to "Hands under shoulders",
          "Legs_Squat" to "Sit back",
        ).inOrder()
    }

    @Test
    fun `matches a day file's exercises too`() = test {
      opening(PlanJson.encode(unknownDay))

      subject.importDays(plan, uri)

      assertThat((settled() as Status.MatchNeeded).pending).isEqualTo(PlanJsonViewModel.PendingImport.Days(plan, listOf(unknownDay)))
    }

    @Test
    fun `offers a one-day template's catalog first`() = test {
      opening(
        """{"type": "plan", "version": 1, "name": "",
          "exercises": [{"exercise": "Chest_Push Ups"}],
          "days": [{"exercises": [{"exercise": "Chest_Push-up", "step": "1"}]}]}"""
      )

      subject.importDays(plan, uri)

      val match = settled() as Status.MatchNeeded
      assertThat(match.pending).isInstanceOf(PlanJsonViewModel.PendingImport.Days::class.java)
      assertThat(match.preferred).containsExactly("Chest_Push Ups")
    }

    @Test
    fun `refuses to import when no exercises are available to check against`() = test {
      opening(PlanJson.encode(template))
      coEvery { exerciseRepo.availableExercises() } returns emptyList()

      subject.importPlan(uri)

      assertThat(settled()).isInstanceOf(Status.Notice::class.java)
      coVerify(exactly = 0) { repo.importCustomPlan(any(), any()) }
    }
  }
}
