package com.litus_animae.refitted.ui.compose.calendar

import androidx.paging.LoadState
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class WorkoutPlanListPaneErrorTest {
  @Nested
  @DisplayName("workoutPlanDisplayError")
  inner class WorkoutPlanDisplayError {
    @Test
    fun `a failed refresh shows its error message`() {
      assertThat(
        workoutPlanDisplayError(null, LoadState.Error(IllegalStateException("network unreachable")))
      ).isEqualTo("network unreachable")
    }

    @Test
    fun `a failed refresh without a message shows the fallback message`() {
      assertThat(
        workoutPlanDisplayError(null, LoadState.Error(IllegalStateException()))
      ).isEqualTo("There was an error loading workouts")
    }

    @Test
    fun `a blank refresh message shows the fallback message`() {
      assertThat(
        workoutPlanDisplayError(null, LoadState.Error(IllegalStateException("")))
      ).isEqualTo("There was an error loading workouts")
    }

    @Test
    fun `starting a retry clears the error`() {
      val failed = LoadState.Error(IllegalStateException("boom"))
      assertThat(workoutPlanDisplayError(null, failed)).isNotNull()
      assertThat(workoutPlanDisplayError(null, LoadState.Loading)).isNull()
    }

    @Test
    fun `a settled pager shows no error`() {
      assertThat(workoutPlanDisplayError(null, LoadState.NotLoading(false))).isNull()
    }

    @Test
    fun `a manual error takes precedence over the pager state`() {
      assertThat(workoutPlanDisplayError("manual", LoadState.Error(IllegalStateException("boom"))))
        .isEqualTo("manual")
      assertThat(workoutPlanDisplayError("manual", LoadState.Loading)).isEqualTo("manual")
    }

    @Test
    fun `a manual error wins while the pager is healthy`() {
      assertThat(workoutPlanDisplayError("manual", LoadState.NotLoading(true))).isEqualTo("manual")
    }
  }
}
