package com.litus_animae.refitted.data.json

import com.litus_animae.refitted.data.models.DayTemplate
import com.litus_animae.refitted.data.models.ExerciseTemplate
import com.litus_animae.refitted.data.models.PlanTemplate
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

sealed interface PlanJsonResult {
  data class Plan(val plan: PlanTemplate) : PlanJsonResult
  data class Day(val day: DayTemplate) : PlanJsonResult
  data class Invalid(val reason: String) : PlanJsonResult
  data class NewerThanApp(val fileVersion: Int, val appVersion: Int) : PlanJsonResult
}

/**
 * Plan and day files: a `"type"` of `"plan"` or `"day"`, a format `"version"`, and the content.
 * Every exercise field except `"exercise"` has a default, so a hand-written file can be terse.
 */
object PlanJson {
  const val VERSION = 1

  private val json = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    explicitNulls = false
    classDiscriminator = "type"
  }

  private val stepRegex = "^\\d+(\\.\\d+)?(\\.[a-z])?$".toRegex()
  private val exerciseIdRegex = "^[^_]+_.+$".toRegex()

  fun encode(plan: PlanTemplate): String =
    json.encodeToString<FileDto>(PlanFileDto(plan.name, plan.description, plan.days.map { it.toDto() }))

  fun encode(day: DayTemplate): String =
    json.encodeToString<FileDto>(DayFileDto(day.exercises.map { it.toDto() }))

  fun decode(text: String): PlanJsonResult {
    val root = try {
      json.parseToJsonElement(text) as? JsonObject
    } catch (_: SerializationException) {
      null
    } ?: return PlanJsonResult.Invalid("That file isn't valid JSON.")

    // Checked before decoding the rest, since a newer format may not fit these classes at all.
    val version = root["version"]?.jsonPrimitive?.intOrNull
      ?: return PlanJsonResult.Invalid("That file isn't a Refitted plan or day.")
    if (version > VERSION) return PlanJsonResult.NewerThanApp(version, VERSION)
    val type = root["type"]?.jsonPrimitive?.contentOrNull
    if (type != "plan" && type != "day") {
      return PlanJsonResult.Invalid("That file isn't a Refitted plan or day.")
    }

    val file = try {
      json.decodeFromJsonElement(FileDto.serializer(), root)
    } catch (e: SerializationException) {
      return PlanJsonResult.Invalid("That file couldn't be read: ${e.message?.lineSequence()?.first()}")
    } catch (e: IllegalArgumentException) {
      return PlanJsonResult.Invalid("That file couldn't be read: ${e.message?.lineSequence()?.first()}")
    }

    return try {
      when (file) {
        is PlanFileDto -> PlanJsonResult.Plan(
          PlanTemplate(
            name = file.name.trim(),
            description = file.description,
            days = file.days.mapIndexed { index, day -> day.toDomain("Day ${index + 1}") }
          )
        )
        is DayFileDto -> PlanJsonResult.Day(
          DayDto(exercises = file.exercises).toDomain("The day")
        )
      }
    } catch (e: InvalidPlanException) {
      PlanJsonResult.Invalid(e.message)
    }
  }

  private class InvalidPlanException(override val message: String) : Exception(message)

  private fun DayTemplate.toDto() = DayDto(rest = isRest, exercises = exercises.map { it.toDto() })

  private fun ExerciseTemplate.toDto() = ExerciseDto(
    exercise = exerciseId,
    step = step,
    description = description?.takeIf { it.isNotBlank() },
    note = note,
    sets = sets,
    reps = reps,
    repsRange = repsRange,
    rest = rest,
    toFailure = isToFailure,
    repsUnit = repsUnit,
    timeLimit = timeLimit,
    timeLimitUnit = timeLimitUnit,
    repsSequence = repsSequence
  )

  private fun DayDto.toDomain(label: String): DayTemplate {
    if (rest && exercises.isNotEmpty()) {
      throw InvalidPlanException("$label is a rest day but lists exercises.")
    }
    exercises.forEachIndexed { index, exercise ->
      if (!exerciseIdRegex.matches(exercise.exercise)) {
        throw InvalidPlanException(
          "$label, exercise ${index + 1}: \"${exercise.exercise}\" isn't an exercise id " +
            "(expected \"MuscleGroup_Name\")."
        )
      }
      if (exercise.step != null && !stepRegex.matches(exercise.step)) {
        throw InvalidPlanException("$label, exercise ${index + 1}: \"${exercise.step}\" isn't a step.")
      }
    }
    exercises.mapNotNull { it.step }.groupBy { it }.filterValues { it.size > 1 }.keys.firstOrNull()
      ?.let { throw InvalidPlanException("$label has step \"$it\" more than once.") }

    // Exercises without a step go after every numbered one, in file order.
    var nextStep = exercises.mapNotNull { it.step?.substringBefore('.')?.toInt() }.maxOrNull() ?: 0
    return DayTemplate(
      isRest = rest,
      exercises = exercises.map { exercise ->
        ExerciseTemplate(
          step = exercise.step ?: (++nextStep).toString(),
          exerciseId = exercise.exercise,
          description = exercise.description?.takeIf { it.isNotBlank() },
          note = exercise.note,
          sets = exercise.sets,
          reps = exercise.reps,
          repsRange = exercise.repsRange,
          rest = exercise.rest,
          isToFailure = exercise.toFailure,
          repsUnit = exercise.repsUnit,
          timeLimit = exercise.timeLimit,
          timeLimitUnit = exercise.timeLimitUnit,
          repsSequence = exercise.repsSequence
        )
      }
    )
  }
}

@Serializable
private sealed class FileDto {
  // Written even though it equals the default - a reader needs it to detect a newer format.
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault
  val version: Int = PlanJson.VERSION
}

@Serializable
@SerialName("plan")
private data class PlanFileDto(
  val name: String,
  val description: String = "",
  val days: List<DayDto> = emptyList()
) : FileDto()

@Serializable
@SerialName("day")
private data class DayFileDto(
  val exercises: List<ExerciseDto> = emptyList()
) : FileDto()

@Serializable
private data class DayDto(
  val rest: Boolean = false,
  val exercises: List<ExerciseDto> = emptyList()
)

// Defaults match a freshly added custom exercise (see ExerciseRepository.addCustomExercise).
@Serializable
private data class ExerciseDto(
  val exercise: String,
  val step: String? = null,
  val description: String? = null,
  val note: String = "",
  val sets: Int = -1,
  val reps: Int = -1,
  val repsRange: Int = 0,
  val rest: Int = 90,
  val toFailure: Boolean = false,
  val repsUnit: String = "",
  val timeLimit: Int? = null,
  val timeLimitUnit: String? = null,
  val repsSequence: List<Int> = emptyList()
)
