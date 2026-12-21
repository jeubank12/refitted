package com.litus_animae.refitted.data.json

import com.litus_animae.refitted.data.models.DayTemplate
import com.litus_animae.refitted.data.models.Exercise
import com.litus_animae.refitted.data.models.ExerciseTemplate
import com.litus_animae.refitted.data.models.MuscleGroup
import com.litus_animae.refitted.data.models.PlanTemplate
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.elementNames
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
 *
 * A plan file may also carry an `"exercises"` catalog (see [encodeTemplate]): the exercise ids a
 * person or an AI writing the days should use, so an import reuses existing exercises and their
 * history. Days that leave out an exercise's description take it from the catalog.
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
    json.encodeToString<FileDto>(PlanFileDto(plan.name, plan.description, days = plan.days.map { it.toDto() }))

  fun encode(day: DayTemplate): String =
    json.encodeToString<FileDto>(DayFileDto(day.exercises.map { it.toDto() }))

  /**
   * A plan file to fill in outside the app: [exercises] as the catalog and no days yet. The name is
   * blank, so import asks for one. With no [exercises] it's the guide alone, for ids matched by hand
   * on import.
   */
  fun encodeTemplate(exercises: List<Exercise>): String = json.encodeToString<FileDto>(
    PlanFileDto(
      name = "",
      instructions = templateInstructions(hasCatalog = exercises.isNotEmpty()),
      exercises = exercises.distinctBy { it.id }
        .map { CatalogEntryDto(it.id, it.description?.takeIf(String::isNotBlank)) }
    )
  )

  internal val exerciseKeys: List<String> get() = ExerciseDto.serializer().descriptor.elementNames.toList()

  /** The "days" of the guide's example, kept valid so the guide never teaches a broken file. */
  internal val templateExampleDays = """
    "days": [
      {"exercises": [
        {"exercise": "<id>", "step": "1", "sets": 4, "reps": 8, "repsRange": 4, "rest": 120},
        {"exercise": "<id>", "step": "1.a", "sets": 4, "reps": 8, "repsRange": 4, "rest": 120},
        {"exercise": "<id>", "step": "2.1", "sets": 3, "reps": 12, "rest": 0},
        {"exercise": "<id>", "step": "2.2", "sets": 3, "reps": 12, "rest": 90},
        {"exercise": "<id>", "step": "3", "sets": 3, "repsSequence": [12, 10, 8], "rest": 90},
        {"exercise": "<id>", "step": "4", "sets": -1, "reps": 50, "rest": 60, "note": "50 total reps, as few sets as you can"},
        {"exercise": "<id>", "step": "5", "sets": 1, "reps": -1, "rest": 0, "timeLimit": 60, "timeLimitUnit": "seconds", "note": "As many reps as you can in one minute"},
        {"exercise": "<id>", "step": "6", "sets": 3, "reps": 45, "repsUnit": "seconds", "rest": 30}
      ]},
      {"rest": true}
    ]
  """.trimIndent()

  internal fun templateInstructions(hasCatalog: Boolean): String = """
    HOW TO WRITE A REFITTED PLAN
    Fill in this file, then open Refitted and use Import a plan.
    To add days to a custom plan you already have, write just those days in "days" and use Import days in that plan's menu; they go after its last day.

    THE FILE
    - Keep "type" and "version" as they are. Set "name" (shown in the plan list) and, if you like, "description".
    <catalog-rules>

    DAYS
    - A workout day is {"exercises": [...]}. A rest day is {"rest": true} with no exercises.
    - Whether the plan follows calendar dates is the user's choice in the app, not part of the file. Following the calendar, Day 1 falls on the start date and each entry is one date, rest days included. Not following it, the plan is a sequence: the next workout is the first day after the last one done, rest days are skipped, and dates don't matter. A repeating pattern (A/B, push/pull/legs) is written out day by day for as long as the plan runs.

    EXERCISE KEYS (only "exercise" is required)
    - "exercise": <exercise-key>
    - "step": the exercise's place in the day: "1", "2", "3"... Exercises without a step go after the numbered ones, in file order. Each step may appear once per day.
    - "sets": how many sets. -1 (the default) makes it a challenge: do "reps" total reps in as many sets as it takes, and the app counts down the reps left.
    - "reps": target reps per set. -1 (the default) means as many as possible (shown as MAX). If "sets" and "reps" are both -1 and neither "repsSequence" nor "toFailure" is set, the app shows "Target not set yet".
    - "repsRange": widens the target into a range: "reps" 8 with "repsRange" 4 shows 8-12. Default 0.
    - "repsSequence": a different target for each set, like [12, 10, 8]. It replaces "reps"; sets past the end of the list use its last value. Give "sets" the list's length.
    - "toFailure": true marks every set as to failure. Default false.
    - "repsUnit": renames what is counted, such as "seconds" for a hold or "meters" for a carry. The user logs that number in place of reps. Default blank, meaning reps.
    - "rest": seconds of rest. Completing a set starts a rest countdown of this length; 0 means no rest timer. Default 90.
    - "timeLimit" with "timeLimitUnit": adds an exercise timer, a button reading "Start 1:00 exercise timer" that counts down the work time. "timeLimitUnit" must be "seconds" or "minutes"; without it no timer shows. The user starts and stops the timer by hand, and it neither logs a set nor starts the rest timer. Pair it with "rest": 0 when the time limit is the whole exercise.
    - "note": shown with the exercise: form cues, tempo, which side, how heavy, or a scheme the keys can't express.
    - "description": <description-key>

    SUPERSETS AND ALTERNATES
    - Superset: give the exercises the same first number and a second number for their order, like "2.1", "2.2", "2.3". After each set the app moves to the next exercise in the group, then back to the first, until every set is done. Give all but the last a "rest" of 0 so the rest comes once per round.
    - Alternate: the same step with a letter added, so "3", "3.a" and "3.b" are three choices for step 3 ("2.1.a" inside a superset). The user does one of them, can switch in the app, and the app remembers their last pick. Each alternate has its own sets, reps and rest.

    TIMED WORK TODAY
    - A timed hold: "repsUnit": "seconds" and "reps" the hold's length; the user logs the seconds held.
    - Work for time: "timeLimit" and "timeLimitUnit" with "reps": -1 and "rest": 0; the user runs the timer, then logs the reps done.
    - There is no repeating interval timer yet (EMOM, Tabata, work/rest rounds). Write each round's work as sets with a "timeLimit" and the round's rest as "rest", and spell the scheme out in "note".

    EXAMPLE (<example-ids> in place of <id>)
    <example>

    BEFORE IMPORTING, CHECK
    - <check-ids>
    - No step appears twice in a day, and rest days list no exercises.
    - The file is valid JSON (no comments, no trailing commas).
  """.trimIndent()
    .replace("<catalog-rules>", if (hasCatalog) catalogRules else noCatalogRules)
    .replace("<exercise-key>", if (hasCatalog) "an id from the catalog." else "a \"MuscleGroup_Name\" id (see THE FILE).")
    .replace(
      "<description-key>",
      if (hasCatalog) "leave it out to use the catalog's."
      else "how to do the exercise. The matched exercise's own instructions replace it when it has some."
    )
    .replace("<example-ids>", if (hasCatalog) "use real ids from \"exercises\"" else "write \"MuscleGroup_Name\" ids")
    .replace(
      "<check-ids>",
      if (hasCatalog) {
        "Every \"exercise\" is a catalog id, copied exactly, so the import goes straight through. Any other id " +
          "still imports, but only after the user matches it by hand, and it must look like \"MuscleGroup_Name\" " +
          "or the file is refused."
      } else {
        "Every \"exercise\" looks like \"MuscleGroup_Name\", or the file is refused. The same exercise uses the " +
          "same id everywhere, so the user matches it only once."
      }
    )
    .replace("<example>", templateExampleDays)

  private val catalogRules = """
    - "exercises" is the catalog: the only exercises a plan may use. Every "exercise" in "days" must be one of its ids, copied exactly. Never invent an id; Refitted does not create exercises from a file. If nothing in the catalog fits, use the closest id and say what to change in "note". An id that isn't in the catalog stops the import until the user matches it to a catalog exercise by hand.
    - "days" is the plan in order: the first entry is Day 1. Leave "instructions" and "exercises" in place; they're ignored on import, except that a day's exercise with no "description" takes the catalog's.
  """.trimIndent()

  private val noCatalogRules = """
    - This file has no exercise catalog. Refitted does not create exercises from a file: on import, the user matches each "exercise" id that isn't already one of the app's exercises to one by hand. If the user gave you exercise ids, use those exactly. Otherwise write "MuscleGroup_Name" with a plain, common name, like "Quads_Barbell Back Squat". MuscleGroup is one of: ${MuscleGroup.entries.joinToString { it.prefixes.first() }}, or Compound for full-body moves.
    - "days" is the plan in order: the first entry is Day 1. Leave "instructions" in place; it's ignored on import.
  """.trimIndent()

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
        is PlanFileDto -> {
          if (file.days.isEmpty() && (file.exercises.isNotEmpty() || file.instructions != null)) {
            return PlanJsonResult.Invalid("That template has no days yet. Add days, then import it.")
          }
          val catalog = file.exercises.associate { it.exercise to it.description?.takeIf(String::isNotBlank) }
          PlanJsonResult.Plan(
            PlanTemplate(
              name = file.name.trim(),
              description = file.description,
              days = file.days.mapIndexed { index, day -> day.toDomain("Day ${index + 1}", catalog) },
              exerciseCatalog = catalog.keys
            )
          )
        }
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

  private fun DayDto.toDomain(label: String, catalog: Map<String, String?> = emptyMap()): DayTemplate {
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
          description = exercise.description?.takeIf { it.isNotBlank() } ?: catalog[exercise.exercise],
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
  val instructions: String? = null,
  val exercises: List<CatalogEntryDto> = emptyList(),
  val days: List<DayDto> = emptyList()
) : FileDto()

@Serializable
private data class CatalogEntryDto(
  val exercise: String,
  val description: String? = null
)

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
