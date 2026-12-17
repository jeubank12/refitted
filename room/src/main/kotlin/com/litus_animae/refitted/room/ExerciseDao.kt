package com.litus_animae.refitted.room

import androidx.paging.PagingSource
import androidx.room.*
import com.litus_animae.refitted.data.models.DayAndWorkout
import com.litus_animae.refitted.room.entities.RoomDayCompletion
import com.litus_animae.refitted.room.entities.RoomExercise
import com.litus_animae.refitted.room.entities.RoomExerciseSet
import com.litus_animae.refitted.room.entities.RoomSetRecord
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface ExerciseDao {
  @Query("select distinct step from exerciseset where day = :day and workout = :workout")
  fun getSteps(day: String, workout: String): Flow<List<String>>

  @Query("select distinct step from exerciseset where day = :day and workout = :workout order by primaryStep, superSetStep, alternateStep")
  fun getStepsPages(day: String, workout: String): PagingSource<Int, String>

  @Query("select distinct step from exerciseset where day = :day and workout = :workout")
  suspend fun loadSteps(day: String, workout: String): List<String>

  @Query("select * from exerciseset where day = :day and workout = :workout and step = :step")
  fun getExerciseSet(day: String, workout: String, step: String): Flow<RoomExerciseSet?>

  @Query("select * from exerciseset where day = :day and workout = :workout and step in (:steps) order by step")
  fun getExerciseSets(
    day: String,
    workout: String,
    vararg steps: String
  ): Flow<List<RoomExerciseSet>>

  @Query("select * from exerciseset where day = :day and workout = :workout and step in (:steps) order by step")
  suspend fun loadExerciseSets(
    day: String,
    workout: String,
    vararg steps: String
  ): List<RoomExerciseSet>

  @Query("select * from exerciseset where day = :day and workout = :workout and step = :step")
  suspend fun loadExerciseSet(day: String, workout: String, step: String): RoomExerciseSet?

  @Query("select * from exerciseset where day = :day and workout = :workout order by primaryStep")
  suspend fun loadDayExerciseSets(day: String, workout: String): List<RoomExerciseSet>

  @Query("select * from exerciseset where workout = :workout")
  suspend fun loadWorkoutExerciseSets(workout: String): List<RoomExerciseSet>

  /**
   * Highest [RoomExerciseSet.primaryStep] used on [day], or 0 if the day has no exercises yet -
   * used to pick the next step when a custom exercise is added.
   */
  @Query("select coalesce(max(primaryStep), 0) from exerciseset where day = :day and workout = :workout")
  suspend fun getMaxPrimaryStep(day: String, workout: String): Int

  @Query("delete from exerciseset where day = :day and workout = :workout")
  suspend fun clearDay(day: String, workout: String)

  @Query("update exerciseset set day = :newDay where day = :oldDay and workout = :workout")
  suspend fun moveDay(workout: String, oldDay: String, newDay: String)

  /**
   * Deletes a single exercise set. Leaves gaps in [RoomExerciseSet.primaryStep] rather than
   * renumbering every other step on the day.
   */
  @Query("delete from exerciseset where day = :day and workout = :workout and step = :step")
  suspend fun deleteExerciseSet(day: String, workout: String, step: String)

  @Query("select * from exercise where exercise_name = :name and exercise_workout = :workout")
  fun getExercise(name: String, workout: String): Flow<RoomExercise?>

  @Query("select * from exercise where exercise_workout = :workout")
  suspend fun loadWorkoutExercises(workout: String): List<RoomExercise>

  /**
   * Locally-synced exercises whose id starts with [prefix] (pass "$muscleGroup_") - the muscle
   * group is encoded as the id's prefix, see [com.litus_animae.refitted.data.models.Exercise].
   */
  @Query("select * from exercise where exercise_name like :prefix || '%' order by exercise_workout, exercise_name")
  fun getExercisesByMusclePrefix(prefix: String): Flow<List<RoomExercise>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun storeExercise(exercise: RoomExercise)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun storeExerciseSet(exerciseSet: RoomExerciseSet)

  @Transaction
  suspend fun storeExerciseAndSet(exercise: RoomExercise, exerciseSet: RoomExerciseSet) {
    storeExercise(exercise)
    storeExerciseSet(exerciseSet)
  }

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun storeExercises(exercise: List<RoomExercise>)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun storeExerciseSets(exerciseSet: List<RoomExerciseSet>)

  @Delete
  suspend fun clearExerciseSets(vararg exerciseSets: RoomExerciseSet)

  /**
   * Moves [from] to [to] ((day, step, workout) is the primary key, so this is a delete +
   * reinsert rather than an update) - used to promote an alternate into a deleted base's step.
   */
  @Transaction
  suspend fun moveExerciseSet(from: RoomExerciseSet, to: RoomExerciseSet) {
    clearExerciseSets(from)
    storeExerciseSet(to)
  }

  @Transaction
  suspend fun storeExercisesAndSets(dayAndWorkout: DayAndWorkout, exercise: List<RoomExercise>, exerciseSet: List<RoomExerciseSet>) {
    val steps = loadSteps(dayAndWorkout.day, dayAndWorkout.workoutId)
    val existingSets = loadExerciseSets(dayAndWorkout.day, dayAndWorkout.workoutId, *steps.toTypedArray())
    clearExerciseSets(*existingSets.toTypedArray())
    storeExercises(exercise)
    storeExerciseSets(exerciseSet)
  }

  /**
   * Gets the records for [targetExercise] and [targetSet] newer than [minDate] in ascending order
   */
  @Query("select * from setrecord where completed > :minDate and exercise = :targetExercise and target_set = :targetSet order by completed")
  fun getSetRecords(
    minDate: Instant,
    targetExercise: String,
    targetSet: String
  ): Flow<List<RoomSetRecord>>

  /**
   * Gets the newest record for the [targetExercise]
   */
  @Query("select * from setrecord where exercise = :targetExercise order by completed desc limit 1")
  fun getLatestSetRecord(targetExercise: String): Flow<RoomSetRecord?>

  /**
   * Gets all recocrds for [targetExercise] in descending chronological order
   */
  @Query("select * from setrecord where exercise = :targetExercise order by completed desc")
  fun getAllSetRecord(targetExercise: String): PagingSource<Int, RoomSetRecord>

  /**
   * Newest [limit] records for [targetExercise], descending - callers reverse for chronology.
   * Unlike [getAllSetRecord], this is a plain list flow so a trend fit can see a stable window
   * of history without depending on how many Paging pages happen to be loaded.
   */
  @Query("select * from setrecord where exercise = :targetExercise order by completed desc limit :limit")
  fun getRecentSetRecords(targetExercise: String, limit: Int): Flow<List<RoomSetRecord>>

  /** Newest [limit] completion times across [exercises], descending. */
  @Query("select completed from setrecord where exercise in (:exercises) order by completed desc limit :limit")
  fun getRecentCompletions(exercises: List<String>, limit: Int): Flow<List<Instant>>

  // IGNORE, not the default ABORT: a watch-buffer replay resends an already-persisted completion
  // verbatim (same primary key, [exercise, completed]) and must be a silent no-op, not a crash.
  @Insert(onConflict = OnConflictStrategy.IGNORE)
  suspend fun storeExerciseRecord(exerciseRecord: RoomSetRecord)

  @Query("UPDATE Exercise SET exercise_workout = :newName WHERE exercise_workout = :oldName")
  suspend fun renameExerciseWorkout(oldName: String, newName: String)

  @Query("UPDATE exerciseset SET workout = :newName WHERE workout = :oldName")
  suspend fun renameExerciseSetWorkout(oldName: String, newName: String)

  @Query("select completed from setrecord where completed > :since")
  suspend fun getSetTimesSince(since: Instant): List<Instant?>

  @Query("select * from DayCompletion where workout = :workout")
  fun getDayCompletions(workout: String): Flow<List<RoomDayCompletion>>

  @Insert(onConflict = OnConflictStrategy.IGNORE)
  suspend fun insertDayCompletion(completion: RoomDayCompletion)

  @Query("UPDATE DayCompletion SET completed = max(completed, :completed) WHERE workout = :workout AND day = :day")
  suspend fun raiseDayCompletion(workout: String, day: Int, completed: Instant)

  /**
   * Stores [record] and marks its day (the part of `target_set` before the `.`) completed as of
   * the record, never moving an existing completion earlier - a replayed old record is harmless.
   */
  @Transaction
  suspend fun storeRecordAndMarkDay(record: RoomSetRecord) {
    storeExerciseRecord(record)
    val day = record.targetSet.substringBefore('.').toIntOrNull() ?: return
    insertDayCompletion(RoomDayCompletion(record.workout, day, record.completed))
    raiseDayCompletion(record.workout, day, record.completed)
  }

  @Query("DELETE FROM DayCompletion WHERE workout = :workout AND day = :day")
  suspend fun deleteDayCompletion(workout: String, day: Int)

  @Query("UPDATE DayCompletion SET day = :newDay WHERE workout = :workout AND day = :oldDay")
  suspend fun moveDayCompletion(workout: String, oldDay: Int, newDay: Int)

  @Query("UPDATE DayCompletion SET workout = :newName WHERE workout = :oldName")
  suspend fun renameDayCompletionWorkout(oldName: String, newName: String)

  @Query("DELETE FROM DayCompletion WHERE workout = :name")
  suspend fun deleteDayCompletionsForWorkout(name: String)

  @Query("UPDATE SetRecord SET workout = :newName WHERE workout = :oldName")
  suspend fun renameSetRecordWorkout(oldName: String, newName: String)

  /**
   * Updates a single set record's weight/reps in place, keyed by its primary key
   * (exercise, completed). The timestamp itself is never in the SET clause - see
   * ExerciseRepository.updateSetRecord.
   */
  @Query("UPDATE SetRecord SET weight = :weight, reps = :reps WHERE exercise = :exercise AND completed = :completed")
  suspend fun updateSetRecord(exercise: String, completed: Instant, weight: Double, reps: Int)

  @Query("DELETE FROM Exercise WHERE exercise_workout = :name")
  suspend fun deleteExercisesForWorkout(name: String)

  @Query("DELETE FROM exerciseset WHERE workout = :name")
  suspend fun deleteExerciseSetsForWorkout(name: String)

  @Query("DELETE FROM SetRecord WHERE workout = :name")
  suspend fun deleteSetRecordsForWorkout(name: String)

  /**
   * Deletes a single set record by its primary key (exercise, completed).
   */
  @Query("DELETE FROM SetRecord WHERE exercise = :exercise AND completed = :completed")
  suspend fun deleteSetRecord(exercise: String, completed: Instant)
}
