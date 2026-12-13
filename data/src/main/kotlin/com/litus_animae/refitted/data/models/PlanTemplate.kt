package com.litus_animae.refitted.data.models

/**
 * A custom plan's structure, detached from any one install's state (start date, completions,
 * set records) - what plan export/import carries. Day numbers are positions in [days], 1-based.
 */
data class PlanTemplate(
  val name: String,
  val description: String,
  val days: List<DayTemplate>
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
