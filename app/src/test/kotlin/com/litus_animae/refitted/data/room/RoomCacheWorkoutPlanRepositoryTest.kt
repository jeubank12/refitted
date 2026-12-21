package com.litus_animae.refitted.data.room

import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.google.common.truth.Truth.assertThat
import com.litus_animae.refitted.data.models.DayTemplate
import com.litus_animae.refitted.data.models.ExerciseTemplate
import com.litus_animae.refitted.data.models.PlanTemplate
import com.litus_animae.refitted.data.models.WorkoutPlan
import com.litus_animae.refitted.data.network.WorkoutPlanNetworkService
import com.litus_animae.refitted.room.ExerciseDao
import com.litus_animae.refitted.room.RefittedRoom
import com.litus_animae.refitted.room.RefittedRoomProvider
import com.litus_animae.refitted.room.WorkoutPlanDao
import com.litus_animae.refitted.room.entities.RoomExercise
import com.litus_animae.refitted.room.entities.RoomExerciseSet
import com.litus_animae.refitted.room.entities.RoomWorkoutPlan
import com.litus_animae.refitted.util.LogUtil
import com.litus_animae.refitted.util.TestLogUtil
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Instant

@ExperimentalCoroutinesApi
class RoomCacheWorkoutPlanRepositoryTest {

  private lateinit var subject: RoomCacheWorkoutPlanRepository

  private val roomProvider: RefittedRoomProvider = mockk()
  private val networkService: WorkoutPlanNetworkService = mockk()
  private val roomDatabase: RefittedRoom = mockk()
  private val workoutPlanDao: WorkoutPlanDao = mockk()
  private val exerciseDao: ExerciseDao = mockk()
  private val sqliteOpenHelper: SupportSQLiteOpenHelper = mockk()
  private val writableDatabase: SupportSQLiteDatabase = mockk()
  private val log: LogUtil = TestLogUtil

  private val workoutName = "My Custom Plan"

  @BeforeEach
  fun setUp() {
    every { roomProvider.refittedRoom } returns roomDatabase
    every { roomDatabase.getWorkoutPlanDao() } returns workoutPlanDao
    every { roomDatabase.getExerciseDao() } returns exerciseDao
    every { workoutPlanDao.update(any()) } returns Unit
    every { workoutPlanDao.getServerPlans() } returns emptyFlow()
    every { roomDatabase.openHelper } returns sqliteOpenHelper
    every { sqliteOpenHelper.writableDatabase } returns writableDatabase
    every { writableDatabase.execSQL(any()) } returns Unit

    // withTransaction is a top-level Room extension, not a RefittedRoom member - static-mock it
    // to just run the block directly, since these tests care about which DAO calls happen and
    // in what order, not Room's real transaction machinery.
    mockkStatic("androidx.room.RoomDatabaseKt")
    coEvery { roomDatabase.withTransaction<Any?>(any()) } coAnswers {
      secondArg<suspend () -> Any?>().invoke()
    }

    subject = RoomCacheWorkoutPlanRepository(roomProvider, networkService, log)
  }

  @AfterEach
  fun tearDown() {
    unmockkStatic("androidx.room.RoomDatabaseKt")
  }

  @Nested
  @DisplayName("createCustomPlan")
  inner class CreateCustomPlan {
    @Test
    fun `inserts an already-aligned custom plan and returns it`() = runTest {
      // Given
      val inserted = slot<List<RoomWorkoutPlan>>()
      coEvery { workoutPlanDao.insertAll(capture(inserted)) } returns Unit

      // When
      val result = subject.createCustomPlan(workoutName)

      // Then
      assertThat(result.workout).isEqualTo(workoutName)
      assertThat(result.isCustom).isTrue()
      assertThat(result.totalDays).isEqualTo(0)
      // Aligned means non-epoch, unlike an admin plan awaiting a start-date pick
      assertThat(result.workoutStartDate).isNotEqualTo(Instant.ofEpochMilli(0))
      assertThat(inserted.captured).containsExactly(RoomWorkoutPlan.fromDomain(result))
    }
  }

  @Nested
  @DisplayName("setWorkoutFollowsCalendar")
  inner class SetWorkoutFollowsCalendar {
    @Test
    fun `updates only the flag on the stored row`() = runTest {
      // Given
      val storedPlan = RoomWorkoutPlan(workout = workoutName, totalDays = 6, restDays = listOf(3))
      coEvery { workoutPlanDao.getByName(workoutName) } returns storedPlan
      val partialPlan = WorkoutPlan(workoutName, totalDays = 6)

      // When
      subject.setWorkoutFollowsCalendar(partialPlan, false)

      // Then
      coVerify { workoutPlanDao.update(storedPlan.copy(followsCalendar = false)) }
    }

    @Test
    fun `falls back to the passed-in plan when it isn't in the DB yet`() = runTest {
      // Given
      coEvery { workoutPlanDao.getByName(workoutName) } returns null
      val plan = WorkoutPlan(workoutName, totalDays = 4)

      // When
      subject.setWorkoutFollowsCalendar(plan, false)

      // Then
      coVerify { workoutPlanDao.update(RoomWorkoutPlan.fromDomain(plan.copy(followsCalendar = false))) }
    }
  }

  @Nested
  @DisplayName("addDayToCustomPlan")
  inner class AddDayToCustomPlan {
    @Test
    fun `increments totalDays and persists it`() = runTest {
      // Given
      val existingPlan = RoomWorkoutPlan(workout = workoutName, totalDays = 2, isCustom = true)
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan

      // When
      val newDay = subject.addDayToCustomPlan(existingPlan.toDomain())

      // Then
      assertThat(newDay).isEqualTo(3)
      coVerify { workoutPlanDao.update(existingPlan.copy(totalDays = 3)) }
    }

    @Test
    fun `falls back to the passed-in plan when it isn't in the DB yet`() = runTest {
      // Given
      coEvery { workoutPlanDao.getByName(workoutName) } returns null
      val plan = WorkoutPlan(workoutName, totalDays = 1, isCustom = true)

      // When
      val newDay = subject.addDayToCustomPlan(plan)

      // Then
      assertThat(newDay).isEqualTo(2)
    }
  }

  @Nested
  @DisplayName("copyCustomDay")
  inner class CopyCustomDay {
    private val sourceExercise = RoomExerciseSet(
      workout = workoutName,
      day = "1",
      step = "1",
      primaryStep = 1,
      superSetStep = null,
      alternateStep = null,
      name = "custom_Push-Up",
      note = "",
      reps = -1,
      sets = -1,
      isToFailure = false,
      rest = 90,
      repsUnit = "",
      repsRange = 0,
      timeLimit = null,
      timeLimitUnit = null,
      repsSequence = emptyList()
    )

    @Test
    fun `appends a new day with the source day's own targets`() = runTest {
      // Given
      val existingPlan = RoomWorkoutPlan(workout = workoutName, totalDays = 2, isCustom = true)
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan
      coEvery { exerciseDao.loadDayExerciseSets("1", workoutName) } returns listOf(sourceExercise)
      val stored = slot<List<RoomExerciseSet>>()
      coEvery { exerciseDao.storeExerciseSets(capture(stored)) } returns Unit

      // When
      val newDay = subject.copyCustomDay(existingPlan.toDomain(), fromDay = 1)

      // Then - a new day 3, with the source day's sets/reps carried over unchanged
      assertThat(newDay).isEqualTo(3)
      assertThat(stored.captured).containsExactly(sourceExercise.copy(day = "3"))
      // Copy is append-only - it must never touch an existing day's rows.
      coVerify(exactly = 0) { exerciseDao.clearDay(any(), any()) }
      coVerify { workoutPlanDao.update(existingPlan.copy(totalDays = 3)) }
    }
  }

  @Nested
  @DisplayName("addRestDayToCustomPlan")
  inner class AddRestDayToCustomPlan {
    @Test
    fun `appends a new day and marks it as rest`() = runTest {
      // Given
      val existingPlan = RoomWorkoutPlan(workout = workoutName, totalDays = 2, isCustom = true)
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan

      // When
      val newDay = subject.addRestDayToCustomPlan(existingPlan.toDomain())

      // Then
      assertThat(newDay).isEqualTo(3)
      coVerify { workoutPlanDao.update(existingPlan.copy(totalDays = 3, restDays = listOf(3))) }
    }
  }

  @Nested
  @DisplayName("clearCustomDay")
  inner class ClearCustomDay {
    @Test
    fun `deletes the day's exercises without touching totalDays or restDays`() = runTest {
      // Given
      coEvery { exerciseDao.clearDay("2", workoutName) } returns Unit
      val plan = WorkoutPlan(workoutName, totalDays = 3, isCustom = true)

      // When
      subject.clearCustomDay(plan, day = 2)

      // Then
      coVerify { exerciseDao.clearDay("2", workoutName) }
      coVerify(exactly = 0) { workoutPlanDao.update(any()) }
    }
  }

  @Nested
  @DisplayName("deleteCustomDays")
  inner class DeleteCustomDays {
    private val aligned = Instant.ofEpochMilli(1_000_000)

    @BeforeEach
    fun stubDao() {
      coEvery { exerciseDao.clearDay(any(), any()) } returns Unit
      coEvery { exerciseDao.moveDay(any(), any(), any()) } returns Unit
      coEvery { exerciseDao.deleteDayCompletion(any(), any()) } returns Unit
      coEvery { exerciseDao.moveDayCompletion(any(), any(), any()) } returns Unit
    }

    @Test
    fun `clears the deleted days and renumbers the later ones in ascending order`() = runTest {
      // Given
      val existingPlan = RoomWorkoutPlan(
        workout = workoutName, totalDays = 6, isCustom = true, workoutStartDate = aligned
      )
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan

      // When
      subject.deleteCustomDays(existingPlan.toDomain(), setOf(2, 5))

      // Then - survivors 1,3,4,6 become 1,2,3,4
      coVerify { exerciseDao.clearDay("2", workoutName) }
      coVerify { exerciseDao.clearDay("5", workoutName) }
      coVerifyOrder {
        exerciseDao.moveDay(workoutName, "3", "2")
        exerciseDao.moveDay(workoutName, "4", "3")
        exerciseDao.moveDay(workoutName, "6", "4")
      }
      coVerify(exactly = 3) { exerciseDao.moveDay(any(), any(), any()) }
    }

    @Test
    fun `completions follow their days`() = runTest {
      // Given
      val existingPlan = RoomWorkoutPlan(
        workout = workoutName, totalDays = 6, isCustom = true, workoutStartDate = aligned
      )
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan

      // When
      subject.deleteCustomDays(existingPlan.toDomain(), setOf(2, 5))

      // Then
      coVerify { exerciseDao.deleteDayCompletion(workoutName, 2) }
      coVerify { exerciseDao.deleteDayCompletion(workoutName, 5) }
      coVerifyOrder {
        exerciseDao.moveDayCompletion(workoutName, 3, 2)
        exerciseDao.moveDayCompletion(workoutName, 4, 3)
        exerciseDao.moveDayCompletion(workoutName, 6, 4)
      }
    }

    @Test
    fun `shrinks totalDays and shifts restDays and lastViewedDay, keeping the start date`() = runTest {
      // Given
      val existingPlan = RoomWorkoutPlan(
        workout = workoutName,
        totalDays = 6,
        isCustom = true,
        restDays = listOf(2, 4, 6),
        lastViewedDay = 6,
        workoutStartDate = aligned
      )
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan

      // When
      subject.deleteCustomDays(existingPlan.toDomain(), setOf(2, 5))

      // Then - rest day 2 was deleted; 4 and 6 are now 3 and 4
      coVerify {
        workoutPlanDao.update(
          existingPlan.copy(
            totalDays = 4,
            restDays = listOf(3, 4),
            lastViewedDay = 4
          )
        )
      }
    }

    @Test
    fun `never touches set records`() = runTest {
      // Given
      val existingPlan = RoomWorkoutPlan(workout = workoutName, totalDays = 3, isCustom = true)
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan

      // When
      subject.deleteCustomDays(existingPlan.toDomain(), setOf(1))

      // Then
      coVerify(exactly = 0) { exerciseDao.deleteSetRecordsForWorkout(any()) }
      coVerify(exactly = 0) { exerciseDao.renameSetRecordWorkout(any(), any()) }
    }

    @Test
    fun `deleting every day leaves an empty plan with lastViewedDay at 1`() = runTest {
      // Given
      val existingPlan = RoomWorkoutPlan(
        workout = workoutName, totalDays = 2, isCustom = true, lastViewedDay = 2
      )
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan

      // When
      subject.deleteCustomDays(existingPlan.toDomain(), setOf(1, 2))

      // Then
      coVerify(exactly = 0) { exerciseDao.moveDay(any(), any(), any()) }
      coVerify {
        workoutPlanDao.update(
          existingPlan.copy(
            totalDays = 0,
            lastViewedDay = 1
          )
        )
      }
    }

    @Test
    fun `is a no-op for an empty selection`() = runTest {
      // When
      subject.deleteCustomDays(WorkoutPlan(workoutName, totalDays = 3, isCustom = true), emptySet())

      // Then
      coVerify(exactly = 0) { workoutPlanDao.update(any()) }
      coVerify(exactly = 0) { exerciseDao.clearDay(any(), any()) }
    }
  }

  @Nested
  @DisplayName("setCustomDayRest")
  inner class SetCustomDayRest {
    @Test
    fun `marking a day as rest adds it to restDays and clears its exercises`() = runTest {
      // Given
      val existingPlan =
        RoomWorkoutPlan(workout = workoutName, totalDays = 3, isCustom = true, restDays = emptyList())
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan
      coEvery { exerciseDao.clearDay("2", workoutName) } returns Unit

      // When
      subject.setCustomDayRest(existingPlan.toDomain(), day = 2, isRest = true)

      // Then
      coVerify { workoutPlanDao.update(existingPlan.copy(restDays = listOf(2))) }
      coVerify { exerciseDao.clearDay("2", workoutName) }
    }

    @Test
    fun `removing rest drops the day from restDays without touching exercises`() = runTest {
      // Given
      val existingPlan =
        RoomWorkoutPlan(workout = workoutName, totalDays = 3, isCustom = true, restDays = listOf(2))
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan

      // When
      subject.setCustomDayRest(existingPlan.toDomain(), day = 2, isRest = false)

      // Then
      coVerify { workoutPlanDao.update(existingPlan.copy(restDays = emptyList())) }
      coVerify(exactly = 0) { exerciseDao.clearDay(any(), any()) }
    }
  }

  @Nested
  @DisplayName("renameCustomPlan")
  inner class RenameCustomPlan {
    private val newName = "My Renamed Plan"

    @Test
    fun `renames the plan and cascades to exercises, sets, and records`() = runTest {
      // Given
      coEvery { workoutPlanDao.getByName(newName) } returns null
      coEvery { workoutPlanDao.renamePlan(workoutName, newName) } returns Unit
      coEvery { exerciseDao.renameExerciseWorkout(workoutName, newName) } returns Unit
      coEvery { exerciseDao.renameExerciseSetWorkout(workoutName, newName) } returns Unit
      coEvery { exerciseDao.renameSetRecordWorkout(workoutName, newName) } returns Unit
      coEvery { exerciseDao.renameDayCompletionWorkout(workoutName, newName) } returns Unit

      // When
      val result = subject.renameCustomPlan(workoutName, newName)

      // Then
      assertThat(result.isSuccess).isTrue()
      coVerify { workoutPlanDao.renamePlan(workoutName, newName) }
      coVerify { exerciseDao.renameExerciseWorkout(workoutName, newName) }
      coVerify { exerciseDao.renameExerciseSetWorkout(workoutName, newName) }
      coVerify { exerciseDao.renameSetRecordWorkout(workoutName, newName) }
      coVerify { exerciseDao.renameDayCompletionWorkout(workoutName, newName) }
    }

    @Test
    fun `fails without renaming when the new name is already taken`() = runTest {
      // Given
      coEvery { workoutPlanDao.getByName(newName) } returns RoomWorkoutPlan(workout = newName)

      // When
      val result = subject.renameCustomPlan(workoutName, newName)

      // Then
      assertThat(result.isFailure).isTrue()
      coVerify(exactly = 0) { workoutPlanDao.renamePlan(any(), any()) }
      coVerify(exactly = 0) { exerciseDao.renameExerciseWorkout(any(), any()) }
      coVerify(exactly = 0) { exerciseDao.renameExerciseSetWorkout(any(), any()) }
      coVerify(exactly = 0) { exerciseDao.renameSetRecordWorkout(any(), any()) }
    }
  }

  @Nested
  @DisplayName("deleteCustomPlan")
  inner class DeleteCustomPlan {
    @Test
    fun `deletes exercise sets, set records, day completions, exercises, and the plan row, in that order`() = runTest {
      // Given
      coEvery { exerciseDao.deleteExerciseSetsForWorkout(workoutName) } returns Unit
      coEvery { exerciseDao.deleteSetRecordsForWorkout(workoutName) } returns Unit
      coEvery { exerciseDao.deleteDayCompletionsForWorkout(workoutName) } returns Unit
      coEvery { exerciseDao.deleteExercisesForWorkout(workoutName) } returns Unit
      coEvery { workoutPlanDao.deletePlan(workoutName) } returns Unit

      // When
      subject.deleteCustomPlan(workoutName)

      // Then - children before the FK-referenced Exercise row, plan row last
      coVerifyOrder {
        exerciseDao.deleteExerciseSetsForWorkout(workoutName)
        exerciseDao.deleteSetRecordsForWorkout(workoutName)
        exerciseDao.deleteDayCompletionsForWorkout(workoutName)
        exerciseDao.deleteExercisesForWorkout(workoutName)
        workoutPlanDao.deletePlan(workoutName)
      }
    }
  }

  @Nested
  @DisplayName("JSON templates")
  inner class Templates {
    private fun set(day: String, step: String, name: String) = RoomExerciseSet(
      workout = workoutName,
      day = day,
      step = step,
      primaryStep = RoomExerciseSet.parsePrimaryStep("$day.$step"),
      superSetStep = RoomExerciseSet.parseSuperSetStep("$day.$step"),
      alternateStep = RoomExerciseSet.parseAlternateStep("$day.$step"),
      name = name,
      note = "slow",
      reps = 8,
      sets = 3,
      isToFailure = false,
      rest = 60,
      repsUnit = "",
      repsRange = 2,
      timeLimit = null,
      timeLimitUnit = null,
      repsSequence = emptyList()
    )

    private fun template(set: RoomExerciseSet, description: String?) = ExerciseTemplate(
      step = set.step,
      exerciseId = set.name,
      description = description,
      note = set.note,
      sets = set.sets,
      reps = set.reps,
      repsRange = set.repsRange,
      rest = set.rest,
      isToFailure = set.isToFailure,
      repsUnit = set.repsUnit,
      timeLimit = set.timeLimit,
      timeLimitUnit = set.timeLimitUnit,
      repsSequence = set.repsSequence
    )

    private val squat = set("1", "1", "Legs_Squat")
    private val lunge = set("1", "2", "Legs_Lunge")
    private val squatAlt = set("1", "1.a", "Legs_Goblet Squat")
    private val press = set("3", "1", "Shoulders_Press")
    private val existingPlan = RoomWorkoutPlan(
      workout = workoutName,
      totalDays = 3,
      restDays = listOf(2),
      description = "Three days",
      isCustom = true
    )

    @Test
    fun `exportCustomPlan lists every day in order, with steps sorted and instructions attached`() = runTest {
      // Given
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan
      coEvery { exerciseDao.loadWorkoutExercises(workoutName) } returns listOf(
        RoomExercise(workoutName, "Legs_Squat", "Sit back"),
        RoomExercise(workoutName, "Legs_Lunge", null)
      )
      coEvery { exerciseDao.loadWorkoutExerciseSets(workoutName) } returns
        listOf(lunge, press, squatAlt, squat)

      // When
      val result = subject.exportCustomPlan(existingPlan.toDomain())

      // Then
      assertThat(result).isEqualTo(
        PlanTemplate(
          name = workoutName,
          description = "Three days",
          days = listOf(
            DayTemplate(
              isRest = false,
              exercises = listOf(
                template(squat, "Sit back"),
                template(squatAlt, null),
                template(lunge, null)
              )
            ),
            DayTemplate(isRest = true, exercises = emptyList()),
            DayTemplate(isRest = false, exercises = listOf(template(press, null)))
          )
        )
      )
    }

    @Test
    fun `exportCustomDay snapshots just that day`() = runTest {
      // Given
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan
      coEvery { exerciseDao.loadWorkoutExercises(workoutName) } returns emptyList()
      coEvery { exerciseDao.loadDayExerciseSets("3", workoutName) } returns listOf(press)

      // When
      val result = subject.exportCustomDay(existingPlan.toDomain(), 3)

      // Then
      assertThat(result).isEqualTo(DayTemplate(isRest = false, exercises = listOf(template(press, null))))
    }

    @Test
    fun `importCustomPlan creates an aligned custom plan with its exercises and sets`() = runTest {
      // Given
      val newName = "Imported"
      coEvery { workoutPlanDao.getByName(newName) } returns null
      val inserted = slot<List<RoomWorkoutPlan>>()
      coEvery { workoutPlanDao.insertAll(capture(inserted)) } returns Unit
      val exercises = slot<List<RoomExercise>>()
      coEvery { exerciseDao.storeExercises(capture(exercises)) } returns Unit
      val sets = slot<List<RoomExerciseSet>>()
      coEvery { exerciseDao.storeExerciseSets(capture(sets)) } returns Unit
      val template = PlanTemplate(
        name = workoutName,
        description = "Three days",
        days = listOf(
          DayTemplate(false, listOf(template(squat, "Sit back"), template(squatAlt, null))),
          DayTemplate(true, emptyList()),
          // The same exercise without instructions must not blank out day 1's.
          DayTemplate(false, listOf(template(press, null), template(squat.copy(day = "3", step = "2"), null)))
        )
      )

      // When
      val result = subject.importCustomPlan(template, newName)

      // Then
      val plan = inserted.captured.single()
      assertThat(result.getOrNull()).isEqualTo(plan.toDomain())
      assertThat(plan.workout).isEqualTo(newName)
      assertThat(plan.isCustom).isTrue()
      assertThat(plan.totalDays).isEqualTo(3)
      assertThat(plan.restDays).containsExactly(2)
      assertThat(plan.description).isEqualTo("Three days")
      assertThat(plan.workoutStartDate).isNotEqualTo(Instant.ofEpochMilli(0))
      assertThat(exercises.captured).containsExactly(
        RoomExercise(newName, "Legs_Squat", "Sit back"),
        RoomExercise(newName, "Legs_Goblet Squat", null),
        RoomExercise(newName, "Shoulders_Press", null)
      )
      assertThat(sets.captured).containsExactly(
        squat.copy(workout = newName),
        squatAlt.copy(workout = newName),
        press.copy(workout = newName),
        set("3", "2", "Legs_Squat").copy(workout = newName)
      )
      coVerifyOrder {
        workoutPlanDao.insertAll(any())
        exerciseDao.storeExercises(any())
        exerciseDao.storeExerciseSets(any())
      }
    }

    @Test
    fun `importCustomPlan fails without writing when the name is taken`() = runTest {
      // Given
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan

      // When
      val result = subject.importCustomPlan(PlanTemplate(workoutName, "", emptyList()), workoutName)

      // Then
      assertThat(result.isFailure).isTrue()
      coVerify(exactly = 0) { workoutPlanDao.insertAll(any()) }
      coVerify(exactly = 0) { exerciseDao.storeExerciseSets(any()) }
    }

    @Test
    fun `importCustomDays appends a day, keeping instructions the file doesn't replace`() = runTest {
      // Given
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan
      coEvery { exerciseDao.loadWorkoutExercises(workoutName) } returns listOf(
        RoomExercise(workoutName, "Legs_Squat", "Sit back"),
        RoomExercise(workoutName, "Legs_Lunge", "Step long")
      )
      val exercises = slot<List<RoomExercise>>()
      coEvery { exerciseDao.storeExercises(capture(exercises)) } returns Unit
      val sets = slot<List<RoomExerciseSet>>()
      coEvery { exerciseDao.storeExerciseSets(capture(sets)) } returns Unit
      val day = DayTemplate(
        false,
        listOf(template(squat, null), template(lunge, "Knee over ankle"), template(press, "Brace"))
      )

      // When
      val newDays = subject.importCustomDays(existingPlan.toDomain(), listOf(day))

      // Then
      assertThat(newDays).isEqualTo(4..4)
      assertThat(exercises.captured).containsExactly(
        RoomExercise(workoutName, "Legs_Lunge", "Knee over ankle"),
        RoomExercise(workoutName, "Shoulders_Press", "Brace")
      )
      assertThat(sets.captured).containsExactly(
        squat.copy(day = "4"),
        lunge.copy(day = "4"),
        set("4", "1", "Shoulders_Press").copy(step = "1")
      ).inOrder()
      coVerify { workoutPlanDao.update(existingPlan.copy(totalDays = 4)) }
    }

    @Test
    fun `importCustomDays marks an imported rest day`() = runTest {
      // Given
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan
      coEvery { exerciseDao.loadWorkoutExercises(workoutName) } returns emptyList()
      coEvery { exerciseDao.storeExercises(any()) } returns Unit
      coEvery { exerciseDao.storeExerciseSets(any()) } returns Unit

      // When
      subject.importCustomDays(existingPlan.toDomain(), listOf(DayTemplate(true, emptyList())))

      // Then
      coVerify { workoutPlanDao.update(existingPlan.copy(totalDays = 4, restDays = listOf(2, 4))) }
    }

    @Test
    fun `importCustomDays appends several days in order`() = runTest {
      // Given
      coEvery { workoutPlanDao.getByName(workoutName) } returns existingPlan
      coEvery { exerciseDao.loadWorkoutExercises(workoutName) } returns emptyList()
      coEvery { exerciseDao.storeExercises(any()) } returns Unit
      val sets = slot<List<RoomExerciseSet>>()
      coEvery { exerciseDao.storeExerciseSets(capture(sets)) } returns Unit
      val days = listOf(
        DayTemplate(false, listOf(template(squat, null))),
        DayTemplate(true, emptyList()),
        DayTemplate(false, listOf(template(lunge, null)))
      )

      // When
      val newDays = subject.importCustomDays(existingPlan.toDomain(), days)

      // Then
      assertThat(newDays).isEqualTo(4..6)
      assertThat(sets.captured).containsExactly(squat.copy(day = "4"), lunge.copy(day = "6")).inOrder()
      coVerify { workoutPlanDao.update(existingPlan.copy(totalDays = 6, restDays = listOf(2, 5))) }
    }
  }
}
