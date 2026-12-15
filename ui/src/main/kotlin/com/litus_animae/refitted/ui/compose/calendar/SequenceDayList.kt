package com.litus_animae.refitted.ui.compose.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.litus_animae.refitted.data.models.WorkoutPlan
import com.litus_animae.refitted.data.reminder.nextWorkoutDay
import com.litus_animae.refitted.ui.R
import com.litus_animae.refitted.ui.compose.util.RefittedTheme
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * A plan that doesn't follow the calendar, shown as its days in order with the next one to do
 * called out - what a [WorkoutCalendar] shows for a dated plan.
 */
@Composable
fun SequenceDayList(
  plan: WorkoutPlan,
  completedDays: Map<Int, Instant>,
  contentPadding: PaddingValues,
  footer: (@Composable () -> Unit)? = null,
  navigateToDay: (Int) -> Unit
) {
  val nextDay = plan.nextWorkoutDay(completedDays)
  val aligned = plan.workoutStartDate.toEpochMilli() != 0L
  val listState = rememberLazyListState(initialFirstVisibleItemIndex = ((nextDay ?: 1) - 2).coerceAtLeast(0))
  LazyColumn(
    Modifier
      .fillMaxSize()
      .padding(contentPadding),
    state = listState,
    contentPadding = PaddingValues(10.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp)
  ) {
    items((1..plan.totalDays).toList(), key = { it }) { day ->
      val isRest = day in plan.restDays
      val isDone = aligned && completedDays[day]?.isAfter(plan.workoutStartDate) == true
      SequenceDayRow(
        day = day,
        isRest = isRest,
        isDone = isDone,
        isNext = day == nextDay,
        onClick = if (isRest) null else ({ navigateToDay(day) })
      )
    }
    if (footer != null) item { footer() }
  }
}

@Composable
private fun SequenceDayRow(
  day: Int,
  isRest: Boolean,
  isDone: Boolean,
  isNext: Boolean,
  onClick: (() -> Unit)?
) {
  val colors = if (isNext) {
    CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.primary,
      contentColor = MaterialTheme.colorScheme.onPrimary
    )
  } else {
    CardDefaults.cardColors()
  }
  val content: @Composable () -> Unit = {
    Row(
      Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween
    ) {
      Text(stringResource(R.string.sequence_day, day), style = MaterialTheme.typography.titleMedium)
      when {
        isNext -> Text(stringResource(R.string.sequence_up_next), style = MaterialTheme.typography.labelLarge)
        isRest -> Text(stringResource(R.string.sequence_rest), style = MaterialTheme.typography.labelLarge)
        isDone -> Icon(Icons.Default.Check, stringResource(R.string.sequence_done))
      }
    }
  }
  val modifier = Modifier
    .fillMaxWidth()
    .alpha(if (isRest) 0.6f else 1f)
  if (onClick != null) {
    Card(onClick = onClick, modifier = modifier, colors = colors) { content() }
  } else {
    Card(modifier = modifier, colors = colors) { content() }
  }
}

@Preview
@Composable
private fun SequenceDayListPreview() {
  val start = Instant.parse("2026-12-01T06:00:00Z")
  RefittedTheme {
    SequenceDayList(
      WorkoutPlan("A/B", totalDays = 6, workoutStartDate = start, restDays = listOf(3), followsCalendar = false),
      mapOf(1 to start.plus(1, ChronoUnit.DAYS), 2 to start.plus(3, ChronoUnit.DAYS)),
      PaddingValues(0.dp)
    ) {}
  }
}
