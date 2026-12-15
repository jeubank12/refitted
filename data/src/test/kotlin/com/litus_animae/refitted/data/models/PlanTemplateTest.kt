package com.litus_animae.refitted.data.models

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PlanTemplateTest {
  private fun exercise(step: String, id: String, description: String?) =
    ExerciseTemplate(step, id, description, "", 3, 10, 0, 90, false, "", null, null, emptyList())

  private val plan = PlanTemplate(
    name = "A",
    description = "",
    days = listOf(
      DayTemplate(false, listOf(exercise("1", "Chest_Push-up", "File's words"), exercise("2", "Legs_Squat", null))),
      DayTemplate(false, listOf(exercise("1", "Chest_Push-up", null))),
    )
  )

  @Test
  fun `lists each exercise id once, in order`() {
    assertThat(plan.exerciseIds).containsExactly("Chest_Push-up", "Legs_Squat").inOrder()
  }

  @Test
  fun `swaps matched ids everywhere, taking the match's description when it has one`() {
    val matched = plan.withMatchedExercises(
      mapOf(
        "Chest_Push-up" to Exercise("Gym", "Chest_Push Ups", "Hands under shoulders"),
        "Legs_Squat" to Exercise("Gym", "Quads_Squat", null),
      )
    )
    assertThat(matched.days.flatMap { day -> day.exercises.map { it.exerciseId to it.description } })
      .containsExactly(
        "Chest_Push Ups" to "Hands under shoulders",
        "Quads_Squat" to null,
        "Chest_Push Ups" to "Hands under shoulders",
      ).inOrder()
    assertThat(matched.days.first().exercises.first().sets).isEqualTo(3)
  }
}
