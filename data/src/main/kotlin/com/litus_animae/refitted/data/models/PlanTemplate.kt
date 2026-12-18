package com.litus_animae.refitted.data.models

/**
 * A custom plan's structure, detached from any one install's state (start date, completions,
 * set records) - what plan export/import carries. Day numbers are positions in [days], 1-based.
 * [exerciseCatalog] is the exercise ids an imported file's catalog offered its writer, if any.
 */
data class PlanTemplate(
  val name: String,
  val description: String,
  val days: List<DayTemplate>,
  val exerciseCatalog: Set<String> = emptySet()
)

data class DayTemplate(
  val isRest: Boolean,
  val exercises: List<ExerciseTemplate>
)

/**
 * One exercise set's prescription. [step] follows [ExerciseSet.step]'s notation; [exerciseId] is an
 * [Exercise.id] ("{muscleGroup}_{name}"), and [description] is that exercise's instructions.
 */
data class ExerciseTemplate(
  val step: String,
  val exerciseId: String,
  val description: String?,
  val note: String,
  val sets: Int,
  val reps: Int,
  val repsRange: Int,
  val rest: Int,
  val isToFailure: Boolean,
  val repsUnit: String,
  val timeLimit: Int?,
  val timeLimitUnit: String?,
  val repsSequence: List<Int>
)

/** Replaces each exercise id that's a key of [matches] with the matched exercise, taking its description when it has one. */
fun DayTemplate.withMatchedExercises(matches: Map<String, Exercise>) = copy(
  exercises = exercises.map { exercise ->
    matches[exercise.exerciseId]?.let { match ->
      exercise.copy(
        exerciseId = match.id,
        description = match.description?.takeIf(String::isNotBlank) ?: exercise.description
      )
    } ?: exercise
  }
)

fun PlanTemplate.withMatchedExercises(matches: Map<String, Exercise>) =
  copy(days = days.map { it.withMatchedExercises(matches) })

val PlanTemplate.exerciseIds: Set<String>
  get() = days.flatMapTo(LinkedHashSet()) { it.exerciseIds }

val DayTemplate.exerciseIds: Set<String>
  get() = exercises.mapTo(LinkedHashSet()) { it.exerciseId }
