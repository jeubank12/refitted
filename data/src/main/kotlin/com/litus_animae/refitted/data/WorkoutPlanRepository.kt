package com.litus_animae.refitted.data

import androidx.paging.PagingData
import com.litus_animae.refitted.data.models.DayTemplate
import com.litus_animae.refitted.data.models.PlanTemplate
import com.litus_animae.refitted.data.models.WorkoutPlan
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * Repository interface for workout plan operations.
 * Abstracts data access for workout plans and user preferences.
 */
interface WorkoutPlanRepository {
  val workouts: Flow<PagingData<WorkoutPlan>>
  fun workoutByName(name: String): Flow<WorkoutPlan?>

  /**
   * Admin-authored plans the user has access to, programs and equipment libraries alike - used by
   * the add-exercise picker to list which workouts' exercises can be browsed by muscle group, and
   * to order/section that list by [WorkoutPlan.kind].
   */
  val accessibleWorkouts: Flow<List<WorkoutPlan>>

  /**
   * When each day of [workout] was last completed, by day number - days never completed are
   * absent. Whether a completion still counts for the plan is up to the plan's start date.
   */
  fun completedDays(workout: String): Flow<Map<Int, Instant>>

  suspend fun setWorkoutLastViewedDay(workoutPlan: WorkoutPlan, day: Int)
  suspend fun setWorkoutStartDate(workoutPlan: WorkoutPlan, startDate: Instant)
  suspend fun setWorkoutGlobalAlternate(workoutPlan: WorkoutPlan, index: Int)
  suspend fun setWorkoutFollowsCalendar(workoutPlan: WorkoutPlan, followsCalendar: Boolean)

  /**
   * Creates a new empty, user-authored workout plan, already aligned to today.
   */
  suspend fun createCustomPlan(name: String): WorkoutPlan

  /**
   * Appends a new empty day to a custom plan and returns its day number.
   */
  suspend fun addDayToCustomPlan(workoutPlan: WorkoutPlan): Int

  /**
   * Appends a new rest day to a custom plan and returns its day number.
   */
  suspend fun addRestDayToCustomPlan(workoutPlan: WorkoutPlan): Int

  /**
   * Copies [fromDay]'s exercises - with targets derived from completed sets - into a newly
   * appended day. Returns the day number written to.
   */
  suspend fun copyCustomDay(workoutPlan: WorkoutPlan, fromDay: Int): Int

  /**
   * Deletes all exercises on [day] of a custom plan, leaving the day slot (and its number) in
   * place, empty.
   */
  suspend fun clearCustomDay(workoutPlan: WorkoutPlan, day: Int)

  /**
   * Removes [days] from a custom plan and renumbers the days after them to close the gaps. The
   * days' exercise sets and completions move with them; set records are history and stay as logged.
   */
  suspend fun deleteCustomDays(workoutPlan: WorkoutPlan, days: Set<Int>)

  /**
   * Marks or unmarks [day] of a custom plan as a rest day. Marking a day as rest also clears its
   * exercises.
   */
  suspend fun setCustomDayRest(workoutPlan: WorkoutPlan, day: Int, isRest: Boolean)

  /**
   * Renames a user-authored plan across all of its days, exercises, and history. Fails without
   * making any changes if [newName] is already taken by another plan.
   */
  suspend fun renameCustomPlan(oldName: String, newName: String): Result<Unit>

  /**
   * Deletes a user-authored plan and all of its days, exercises, and completion history.
   */
  suspend fun deleteCustomPlan(name: String)

  /**
   * Snapshots a custom plan's days, exercises, and exercise instructions. Start date, completions,
   * and set records are not part of a template.
   */
  suspend fun exportCustomPlan(workoutPlan: WorkoutPlan): PlanTemplate

  /**
   * Snapshots [day] of a custom plan, as [exportCustomPlan] would.
   */
  suspend fun exportCustomDay(workoutPlan: WorkoutPlan, day: Int): DayTemplate

  /**
   * Creates a new custom plan named [name] from [template], aligned to today. Fails without making
   * any changes if [name] is already taken by another plan.
   */
  suspend fun importCustomPlan(template: PlanTemplate, name: String): Result<WorkoutPlan>

  /**
   * Appends [days] to a custom plan, in order, and returns their day numbers. An instruction in the
   * templates replaces the plan's existing one for that exercise; a missing one leaves it as is.
   */
  suspend fun importCustomDays(workoutPlan: WorkoutPlan, days: List<DayTemplate>): IntRange
}
