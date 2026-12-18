package com.litus_animae.refitted.data.json

import com.google.common.truth.Truth.assertThat
import com.litus_animae.refitted.data.models.DayTemplate
import com.litus_animae.refitted.data.models.Exercise
import com.litus_animae.refitted.data.models.ExerciseTemplate
import com.litus_animae.refitted.data.models.PlanTemplate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class PlanJsonTest {

  private fun exercise(step: String, id: String = "Chest_Bench Press") = ExerciseTemplate(
    step = step,
    exerciseId = id,
    description = "Lower the bar to your chest.",
    note = "Pause at the bottom",
    sets = 4,
    reps = 8,
    repsRange = 2,
    rest = 120,
    isToFailure = true,
    repsUnit = "reps",
    timeLimit = 30,
    timeLimitUnit = "seconds",
    repsSequence = listOf(10, 8, 6, 6)
  )

  private val plan = PlanTemplate(
    name = "Push Pull",
    description = "Four days a week",
    days = listOf(
      DayTemplate(isRest = false, exercises = listOf(exercise("1"), exercise("1.a", "Chest_Dips"))),
      DayTemplate(isRest = true, exercises = emptyList()),
      DayTemplate(isRest = false, exercises = emptyList()),
    )
  )

  @Nested
  @DisplayName("Exercise template")
  inner class Template {
    private val exercises = listOf(
      Exercise("Plan A", "Chest_Bench Press", "Lower the bar to your chest."),
      Exercise("Plan B", "Chest_Bench Press", "Another plan's wording"),
      Exercise("Plan B", "Legs_Squat", null),
    )

    @Test
    fun `lists each exercise once, with no days yet`() {
      val text = PlanJson.encodeTemplate(exercises)
      assertThat(text).contains("\"instructions\"")
      assertThat(text).contains("\"Chest_Bench Press\"")
      assertThat(text).contains("\"Legs_Squat\"")
      assertThat(text).doesNotContain("Another plan's wording")
      assertThat(text).doesNotContain("\"days\"")
    }

    @Test
    fun `the guide explains every exercise key`() {
      listOf(true, false).forEach { hasCatalog ->
        val guide = PlanJson.templateInstructions(hasCatalog).substringBefore("EXAMPLE")
        PlanJson.exerciseKeys.forEach { key -> assertThat(guide).contains("\"$key\"") }
        assertThat(guide).doesNotContain("<")
      }
    }

    @Test
    fun `with no exercises, writes the guide alone`() {
      val text = PlanJson.encodeTemplate(emptyList())
      assertThat(text).contains("has no exercise catalog")
      assertThat(Json.parseToJsonElement(text).jsonObject.keys).containsExactly("type", "version", "name", "instructions")
      assertThat(text).doesNotContain("the catalog's")
    }

    @Test
    fun `an untouched guide-only template asks for days`() {
      assertThat(PlanJson.decode(PlanJson.encodeTemplate(emptyList())))
        .isEqualTo(PlanJsonResult.Invalid("That template has no days yet. Add days, then import it."))
    }

    @Test
    fun `the guide's example imports once its ids are real`() {
      val days = PlanJson.templateExampleDays.replace("<id>", "Legs_Squat")
      val result = PlanJson.decode("""{"type": "plan", "version": 1, "name": "A", $days}""")
      assertThat(result).isInstanceOf(PlanJsonResult.Plan::class.java)
      val day = (result as PlanJsonResult.Plan).plan.days.first()
      assertThat(day.exercises.map { it.step })
        .containsExactly("1", "1.a", "2.1", "2.2", "3", "4", "5", "6").inOrder()
    }

    @Test
    fun `an untouched template asks for days`() {
      assertThat(PlanJson.decode(PlanJson.encodeTemplate(exercises)))
        .isEqualTo(PlanJsonResult.Invalid("That template has no days yet. Add days, then import it."))
    }

    @Test
    fun `keeps the catalog's ids for matching`() {
      val result = PlanJson.decode(
        """
        {"type": "plan", "version": 1, "name": "A",
         "exercises": [{"exercise": "Legs_Squat"}, {"exercise": "Chest_Dips"}],
         "days": [{"exercises": [{"exercise": "Legs_Squat"}]}]}
        """.trimIndent()
      )
      assertThat((result as PlanJsonResult.Plan).plan.exerciseCatalog).containsExactly("Legs_Squat", "Chest_Dips")
    }

    @Test
    fun `days take a missing description from the catalog`() {
      val result = PlanJson.decode(
        """
        {"type": "plan", "version": 1, "name": "A",
          "exercises": [{"exercise": "Legs_Squat", "description": "Sit back."}, {"exercise": "Chest_Dips"}],
          "days": [{"exercises": [
            {"exercise": "Legs_Squat", "sets": 3},
            {"exercise": "Chest_Dips", "description": "Lean forward."},
            {"exercise": "Core_Plank"}
          ]}]}
        """
      ) as PlanJsonResult.Plan
      assertThat(result.plan.days.single().exercises.map { it.description })
        .containsExactly("Sit back.", "Lean forward.", null).inOrder()
    }
  }

  @Nested
  @DisplayName("Round trip")
  inner class RoundTrip {
    @Test
    fun `a plan decodes to what was encoded`() {
      assertThat(PlanJson.decode(PlanJson.encode(plan))).isEqualTo(PlanJsonResult.Plan(plan))
    }

    @Test
    fun `a day decodes to what was encoded`() {
      val day = plan.days.first()
      assertThat(PlanJson.decode(PlanJson.encode(day))).isEqualTo(PlanJsonResult.Day(day))
    }

    @Test
    fun `encoded files carry their type and version`() {
      val text = PlanJson.encode(plan.days.first())
      assertThat(text).contains("\"type\": \"day\"")
      assertThat(text).contains("\"version\": 1")
    }
  }

  @Nested
  @DisplayName("Hand-written files")
  inner class HandWritten {
    @Test
    fun `omitted fields take a new custom exercise's defaults`() {
      val result = PlanJson.decode(
        """{"type": "day", "version": 1, "exercises": [{"exercise": "Legs_Squat"}]}"""
      )

      assertThat(result).isEqualTo(
        PlanJsonResult.Day(
          DayTemplate(
            isRest = false,
            exercises = listOf(
              ExerciseTemplate(
                step = "1",
                exerciseId = "Legs_Squat",
                description = null,
                note = "",
                sets = -1,
                reps = -1,
                repsRange = 0,
                rest = 90,
                isToFailure = false,
                repsUnit = "",
                timeLimit = null,
                timeLimitUnit = null,
                repsSequence = emptyList()
              )
            )
          )
        )
      )
    }

    @Test
    fun `exercises without a step follow the numbered ones in file order`() {
      val result = PlanJson.decode(
        """
        {"type": "day", "version": 1, "exercises": [
          {"exercise": "Legs_Lunge"},
          {"exercise": "Legs_Squat", "step": "3"},
          {"exercise": "Legs_Squat Alt", "step": "3.a"},
          {"exercise": "Legs_Calf Raise"}
        ]}
        """
      ) as PlanJsonResult.Day

      assertThat(result.day.exercises.map { it.step }).containsExactly("4", "3", "3.a", "5").inOrder()
    }

    @Test
    fun `unknown keys are ignored`() {
      val result = PlanJson.decode(
        """{"type": "plan", "version": 1, "name": "A", "author": "me", "days": [{"rest": true, "color": 1}]}"""
      )

      assertThat(result).isEqualTo(
        PlanJsonResult.Plan(PlanTemplate("A", "", listOf(DayTemplate(true, emptyList()))))
      )
    }
  }

  @Nested
  @DisplayName("Rejected files")
  inner class Rejected {
    @Test
    fun `text that isn't JSON`() {
      assertThat(PlanJson.decode("not json")).isInstanceOf(PlanJsonResult.Invalid::class.java)
    }

    @Test
    fun `JSON that isn't a plan or day`() {
      assertThat(PlanJson.decode("""{"version": 1, "type": "workout"}"""))
        .isEqualTo(PlanJsonResult.Invalid("That file isn't a Refitted plan or day."))
      assertThat(PlanJson.decode("""{"type": "plan", "name": "A"}"""))
        .isEqualTo(PlanJsonResult.Invalid("That file isn't a Refitted plan or day."))
    }

    @Test
    fun `a newer format version`() {
      assertThat(PlanJson.decode("""{"type": "plan", "version": 2, "whatever": []}"""))
        .isEqualTo(PlanJsonResult.NewerThanApp(fileVersion = 2, appVersion = 1))
    }

    @Test
    fun `an exercise without an id`() {
      assertThat(PlanJson.decode("""{"type": "day", "version": 1, "exercises": [{"step": "1"}]}"""))
        .isInstanceOf(PlanJsonResult.Invalid::class.java)
    }

    @Test
    fun `an exercise id without a muscle group`() {
      assertThat(PlanJson.decode("""{"type": "day", "version": 1, "exercises": [{"exercise": "Squat"}]}"""))
        .isEqualTo(
          PlanJsonResult.Invalid(
            "The day, exercise 1: \"Squat\" isn't an exercise id (expected \"MuscleGroup_Name\")."
          )
        )
    }

    @Test
    fun `a malformed step`() {
      assertThat(
        PlanJson.decode("""{"type": "day", "version": 1, "exercises": [{"exercise": "Legs_Squat", "step": "one"}]}""")
      ).isEqualTo(PlanJsonResult.Invalid("The day, exercise 1: \"one\" isn't a step."))
    }

    @Test
    fun `a step used twice in a day`() {
      val result = PlanJson.decode(
        """
        {"type": "plan", "version": 1, "name": "A", "days": [
          {"exercises": []},
          {"exercises": [{"exercise": "Legs_Squat", "step": "1"}, {"exercise": "Legs_Lunge", "step": "1"}]}
        ]}
        """
      )
      assertThat(result).isEqualTo(PlanJsonResult.Invalid("Day 2 has step \"1\" more than once."))
    }

    @Test
    fun `a rest day with exercises`() {
      val result = PlanJson.decode(
        """{"type": "plan", "version": 1, "name": "A", "days": [{"rest": true, "exercises": [{"exercise": "Legs_Squat"}]}]}"""
      )
      assertThat(result).isEqualTo(PlanJsonResult.Invalid("Day 1 is a rest day but lists exercises."))
    }
  }
}
