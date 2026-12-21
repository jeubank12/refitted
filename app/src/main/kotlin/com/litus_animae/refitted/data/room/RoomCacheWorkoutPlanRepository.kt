package com.litus_animae.refitted.data.room

import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.room.withTransaction
import com.litus_animae.refitted.data.WorkoutPlanRepository
import com.litus_animae.refitted.data.network.WorkoutPlanNetworkService
import com.litus_animae.refitted.data.models.DayTemplate
import com.litus_animae.refitted.data.models.ExerciseTemplate
import com.litus_animae.refitted.data.models.PlanTemplate
import com.litus_animae.refitted.data.models.WorkoutPlan
import com.litus_animae.refitted.room.RefittedRoomProvider
import com.litus_animae.refitted.room.entities.RoomExercise
import com.litus_animae.refitted.room.entities.RoomExerciseSet
import com.litus_animae.refitted.room.entities.RoomWorkoutPlan
import com.litus_animae.refitted.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

class RoomCacheWorkoutPlanRepository @Inject constructor(
    private val roomProvider: RefittedRoomProvider,
    private val networkService: WorkoutPlanNetworkService,
    private val log: LogUtil
) : WorkoutPlanRepository {

    private val database by lazy {roomProvider.refittedRoom}
    private val workoutPlanDao by lazy{ database.getWorkoutPlanDao()}

    @OptIn(ExperimentalPagingApi::class)
    override val workouts: Flow<PagingData<WorkoutPlan>> =
        Pager<Int, RoomWorkoutPlan>(
            config = PagingConfig(pageSize = 10),
            remoteMediator = WorkoutPlanRemoteMediator(roomProvider, networkService, log)
        ) {
            workoutPlanDao.pagingSource()
        }.flow.map { pagingData ->
            pagingData.map { roomPlan -> roomPlan.toDomain() }
        }.flowOn(Dispatchers.IO)

    override fun workoutByName(name: String): Flow<WorkoutPlan?> {
        return workoutPlanDao.planByName(name).map { it?.toDomain() }
    }

    override val accessibleWorkouts: Flow<List<WorkoutPlan>> =
        workoutPlanDao.getServerPlans().map { plans -> plans.map { it.toDomain() } }

    override fun completedDays(workout: String): Flow<Map<Int, Instant>> =
        database.getExerciseDao().getDayCompletions(workout).map { completions ->
            completions.associate { it.day to it.completed }
        }

    override suspend fun setWorkoutLastViewedDay(workoutPlan: WorkoutPlan, day: Int) {
        return workoutPlanDao.update(RoomWorkoutPlan.fromDomain(workoutPlan.copy(lastViewedDay = day)))
    }

    override suspend fun setWorkoutStartDate(workoutPlan: WorkoutPlan, startDate: Instant) {
        return workoutPlanDao.update(RoomWorkoutPlan.fromDomain(workoutPlan.copy(workoutStartDate = startDate)))
    }

    override suspend fun setWorkoutGlobalAlternate(workoutPlan: WorkoutPlan, index: Int) {
        return workoutPlanDao.update(RoomWorkoutPlan.fromDomain(workoutPlan.copy(globalAlternate = index)))
    }

    // Self-authored plans start "today" - there's no admin-defined day one to align to.
    private fun startOfToday(): Instant =
        LocalDate.now(ZoneId.systemDefault()).atStartOfDay(ZoneId.systemDefault()).toInstant()

    override suspend fun setWorkoutFollowsCalendar(workoutPlan: WorkoutPlan, followsCalendar: Boolean) {
        val currentPlan = workoutPlanDao.getByName(workoutPlan.workout)
            ?: RoomWorkoutPlan.fromDomain(workoutPlan)
        workoutPlanDao.update(currentPlan.copy(followsCalendar = followsCalendar))
    }

    override suspend fun createCustomPlan(name: String): WorkoutPlan {
        val plan = RoomWorkoutPlan(
            workout = name,
            totalDays = 0,
            workoutStartDate = startOfToday(),
            isCustom = true
        )
        workoutPlanDao.insertAll(listOf(plan))
        return plan.toDomain()
    }

    override suspend fun addDayToCustomPlan(workoutPlan: WorkoutPlan): Int {
        val currentPlan = workoutPlanDao.getByName(workoutPlan.workout)
            ?: RoomWorkoutPlan.fromDomain(workoutPlan)
        val newDay = currentPlan.totalDays + 1
        workoutPlanDao.update(currentPlan.copy(totalDays = newDay))
        return newDay
    }

    override suspend fun addRestDayToCustomPlan(workoutPlan: WorkoutPlan): Int {
        val currentPlan = workoutPlanDao.getByName(workoutPlan.workout)
            ?: RoomWorkoutPlan.fromDomain(workoutPlan)
        val newDay = currentPlan.totalDays + 1
        workoutPlanDao.update(
            currentPlan.copy(totalDays = newDay, restDays = currentPlan.restDays + newDay)
        )
        return newDay
    }

    override suspend fun copyCustomDay(workoutPlan: WorkoutPlan, fromDay: Int): Int {
        val exerciseDao = database.getExerciseDao()
        val currentPlan = workoutPlanDao.getByName(workoutPlan.workout)
            ?: RoomWorkoutPlan.fromDomain(workoutPlan)
        val newDay = currentPlan.totalDays + 1

        val sourceSets = exerciseDao.loadDayExerciseSets(fromDay.toString(), workoutPlan.workout)
        val copiedSets = sourceSets.map { source -> source.copy(day = newDay.toString()) }
        exerciseDao.storeExerciseSets(copiedSets)

        workoutPlanDao.update(currentPlan.copy(totalDays = newDay))
        return newDay
    }

    override suspend fun clearCustomDay(workoutPlan: WorkoutPlan, day: Int) {
        database.getExerciseDao().clearDay(day.toString(), workoutPlan.workout)
    }

    override suspend fun deleteCustomDays(workoutPlan: WorkoutPlan, days: Set<Int>) {
        if (days.isEmpty()) return
        val exerciseDao = database.getExerciseDao()
        val workout = workoutPlan.workout
        database.withTransaction {
            val currentPlan = workoutPlanDao.getByName(workout)
                ?: RoomWorkoutPlan.fromDomain(workoutPlan)
            val survivors = (1..currentPlan.totalDays).filterNot { it in days }

            days.forEach {
                exerciseDao.clearDay(it.toString(), workout)
                exerciseDao.deleteDayCompletion(workout, it)
            }
            // Ascending, so each move lands on a day number that is already free - day is part
            // of the primary key.
            survivors.forEachIndexed { index, oldDay ->
                val newDay = index + 1
                if (newDay != oldDay) {
                    exerciseDao.moveDay(workout, oldDay.toString(), newDay.toString())
                    exerciseDao.moveDayCompletion(workout, oldDay, newDay)
                }
            }

            val lastViewed = currentPlan.lastViewedDay - days.count { it < currentPlan.lastViewedDay }
            workoutPlanDao.update(
                currentPlan.copy(
                    totalDays = survivors.size,
                    restDays = survivors.withIndex()
                        .filter { it.value in currentPlan.restDays }
                        .map { it.index + 1 },
                    lastViewedDay = lastViewed.coerceIn(1, maxOf(1, survivors.size))
                )
            )
        }
    }

    override suspend fun setCustomDayRest(workoutPlan: WorkoutPlan, day: Int, isRest: Boolean) {
        val currentPlan = workoutPlanDao.getByName(workoutPlan.workout)
            ?: RoomWorkoutPlan.fromDomain(workoutPlan)
        val newRestDays = if (isRest) currentPlan.restDays + day else currentPlan.restDays - day
        workoutPlanDao.update(currentPlan.copy(restDays = newRestDays))
        if (isRest) {
            database.getExerciseDao().clearDay(day.toString(), workoutPlan.workout)
        }
    }

    override suspend fun renameCustomPlan(oldName: String, newName: String): Result<Unit> {
        val exerciseDao = database.getExerciseDao()
        return database.withTransaction {
            // Checked inside the transaction, not before it, so a concurrent write can't insert
            // or rename a plan to newName between the check and the rename below.
            if (workoutPlanDao.getByName(newName) != null) {
                return@withTransaction Result.failure(IllegalStateException("A plan named \"$newName\" already exists."))
            }
            // exerciseset has a FK to Exercise on (name, workout) with no onUpdate action, and
            // Room runs with PRAGMA foreign_keys=ON, so renaming either side alone trips an
            // immediate FK violation - defer all FK checks in this transaction until commit,
            // when both sides are consistent again.
            database.openHelper.writableDatabase.execSQL("PRAGMA defer_foreign_keys = ON")
            workoutPlanDao.renamePlan(oldName, newName)
            exerciseDao.renameExerciseWorkout(oldName, newName)
            exerciseDao.renameExerciseSetWorkout(oldName, newName)
            exerciseDao.renameSetRecordWorkout(oldName, newName)
            exerciseDao.renameDayCompletionWorkout(oldName, newName)
            Result.success(Unit)
        }
    }

    override suspend fun deleteCustomPlan(name: String) {
        val exerciseDao = database.getExerciseDao()
        database.withTransaction {
            exerciseDao.deleteExerciseSetsForWorkout(name)
            exerciseDao.deleteSetRecordsForWorkout(name)
            exerciseDao.deleteDayCompletionsForWorkout(name)
            exerciseDao.deleteExercisesForWorkout(name)
            workoutPlanDao.deletePlan(name)
        }
    }

    override suspend fun exportCustomPlan(workoutPlan: WorkoutPlan): PlanTemplate {
        val exerciseDao = database.getExerciseDao()
        val plan = workoutPlanDao.getByName(workoutPlan.workout)
            ?: RoomWorkoutPlan.fromDomain(workoutPlan)
        val descriptions = exerciseDao.loadWorkoutExercises(plan.workout).associate { it.id to it.description }
        val setsByDay = exerciseDao.loadWorkoutExerciseSets(plan.workout).groupBy { it.day }
        return PlanTemplate(
            name = plan.workout,
            description = plan.description,
            days = (1..plan.totalDays).map { day ->
                dayTemplate(day in plan.restDays, setsByDay[day.toString()].orEmpty(), descriptions)
            }
        )
    }

    override suspend fun exportCustomDay(workoutPlan: WorkoutPlan, day: Int): DayTemplate {
        val exerciseDao = database.getExerciseDao()
        val plan = workoutPlanDao.getByName(workoutPlan.workout)
            ?: RoomWorkoutPlan.fromDomain(workoutPlan)
        val descriptions = exerciseDao.loadWorkoutExercises(plan.workout).associate { it.id to it.description }
        return dayTemplate(
            day in plan.restDays,
            exerciseDao.loadDayExerciseSets(day.toString(), plan.workout),
            descriptions
        )
    }

    override suspend fun importCustomPlan(template: PlanTemplate, name: String): Result<WorkoutPlan> {
        val exerciseDao = database.getExerciseDao()
        return database.withTransaction {
            if (workoutPlanDao.getByName(name) != null) {
                return@withTransaction Result.failure(IllegalStateException("A plan named \"$name\" already exists."))
            }
            val plan = RoomWorkoutPlan(
                workout = name,
                totalDays = template.days.size,
                workoutStartDate = startOfToday(),
                restDays = template.days.withIndex().filter { it.value.isRest }.map { it.index + 1 },
                description = template.description,
                isCustom = true
            )
            workoutPlanDao.insertAll(listOf(plan))
            exerciseDao.storeExercises(exerciseRows(name, template.days.flatMap { it.exercises }, existing = emptyMap()))
            exerciseDao.storeExerciseSets(template.days.flatMapIndexed { index, day -> exerciseSetRows(name, index + 1, day) })
            Result.success(plan.toDomain())
        }
    }

    override suspend fun importCustomDays(workoutPlan: WorkoutPlan, days: List<DayTemplate>): IntRange {
        val exerciseDao = database.getExerciseDao()
        return database.withTransaction {
            val currentPlan = workoutPlanDao.getByName(workoutPlan.workout)
                ?: RoomWorkoutPlan.fromDomain(workoutPlan)
            val firstDay = currentPlan.totalDays + 1
            val existing = exerciseDao.loadWorkoutExercises(currentPlan.workout).associateBy { it.id }
            exerciseDao.storeExercises(exerciseRows(currentPlan.workout, days.flatMap { it.exercises }, existing))
            exerciseDao.storeExerciseSets(
                days.flatMapIndexed { index, day -> exerciseSetRows(currentPlan.workout, firstDay + index, day) }
            )
            workoutPlanDao.update(
                currentPlan.copy(
                    totalDays = currentPlan.totalDays + days.size,
                    restDays = currentPlan.restDays + days.indices.filter { days[it].isRest }.map { firstDay + it }
                )
            )
            firstDay until firstDay + days.size
        }
    }

    private fun dayTemplate(
        isRest: Boolean,
        sets: List<RoomExerciseSet>,
        descriptions: Map<String, String?>
    ) = DayTemplate(
        isRest = isRest,
        exercises = if (isRest) emptyList() else sets
            .sortedWith(compareBy({ it.primaryStep }, { it.superSetStep ?: -1 }, { it.alternateStep.orEmpty() }))
            .map { set ->
                ExerciseTemplate(
                    step = set.step,
                    exerciseId = set.name,
                    description = descriptions[set.name],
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
            }
    )

    /**
     * The exercise rows [exercises] need - written before their sets, which reference them. A row is
     * only returned when it's new or its instructions change: storeExercises REPLACEs, so a blank
     * incoming description would otherwise wipe an [existing] one.
     */
    private fun exerciseRows(
        workout: String,
        exercises: List<ExerciseTemplate>,
        existing: Map<String, RoomExercise>
    ): List<RoomExercise> = exercises.groupBy { it.exerciseId }.mapNotNull { (id, uses) ->
        val incoming = uses.firstNotNullOfOrNull { it.description?.takeIf(String::isNotBlank) }
        val current = existing[id]
        when {
            current == null -> RoomExercise(workout = workout, id = id, description = incoming)
            incoming != null && incoming != current.description -> current.copy(description = incoming)
            else -> null
        }
    }

    private fun exerciseSetRows(workout: String, dayNumber: Int, day: DayTemplate): List<RoomExerciseSet> {
        val dayId = dayNumber.toString()
        return day.exercises.map { exercise ->
            RoomExerciseSet(
                workout = workout,
                day = dayId,
                step = exercise.step,
                // Sort columns are derived from the day-prefixed id, not the step - see RoomExerciseSet.
                primaryStep = RoomExerciseSet.parsePrimaryStep("$dayId.${exercise.step}"),
                superSetStep = RoomExerciseSet.parseSuperSetStep("$dayId.${exercise.step}"),
                alternateStep = RoomExerciseSet.parseAlternateStep("$dayId.${exercise.step}"),
                name = exercise.exerciseId,
                note = exercise.note,
                reps = exercise.reps,
                sets = exercise.sets,
                isToFailure = exercise.isToFailure,
                rest = exercise.rest,
                repsUnit = exercise.repsUnit,
                repsRange = exercise.repsRange,
                timeLimit = exercise.timeLimit,
                timeLimitUnit = exercise.timeLimitUnit,
                repsSequence = exercise.repsSequence
            )
        }
    }
}
