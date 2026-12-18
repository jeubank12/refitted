package com.litus_animae.refitted.data.models

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ExerciseMatcherTest {
  private val available = listOf(
    Exercise("Gym", "Chest_Bench Press"),
    Exercise("Gym", "Chest_Push Ups"),
    Exercise("Gym", "Tricep_Dips"),
    Exercise("Gym", "Quads_Leg Press"),
  )

  @Test
  fun `ranks a near spelling first`() {
    assertThat(ExerciseMatcher.suggestions("Chest_Push-up", available).first().id).isEqualTo("Chest_Push Ups")
  }

  @Test
  fun `prefers the same muscle group when words tie`() {
    assertThat(ExerciseMatcher.suggestions("Quadricep_Press", available).first().id).isEqualTo("Quads_Leg Press")
  }

  @Test
  fun `ranks the file's catalog exercises first, closest of them first`() {
    val ranked = ExerciseMatcher.suggestions(
      "Chest_Push-up", available, preferred = setOf("Tricep_Dips", "Chest_Bench Press")
    )
    assertThat(ranked.map { it.id })
      .containsExactly("Chest_Bench Press", "Tricep_Dips", "Chest_Push Ups", "Quads_Leg Press").inOrder()
  }

  @Test
  fun `keeps every exercise in the suggestions`() {
    assertThat(ExerciseMatcher.suggestions("Core_Plank", available)).hasSize(available.size)
  }
}
