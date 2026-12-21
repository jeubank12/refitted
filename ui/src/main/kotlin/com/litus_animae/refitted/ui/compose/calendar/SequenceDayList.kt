package com.litus_animae.refitted.ui.compose.calendar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.runtime.LaunchedEffect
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

private const val MAX_DAYS_AS_LIST = 7
private const val DAYS_PER_ROW = 7

/**
 * A plan that doesn't follow the calendar, shown as its days in order with the next one to do
 * called out - what a [WorkoutCalendar] shows for a dated plan. A short rotation reads best as a
 * list; anything longer is a grid of day numbers. Like the calendar, it is also the day picker for
 * edit, copy and delete modes.
 */
@Composable
fun SequenceDayList(
  plan: WorkoutPlan,
  completedDays: Map<Int, Instant>,
  contentPadding: PaddingValues,
  editMode: Boolean = false,
  onExitEdit: () -> Unit = {},
  onClearDay: (day: Int) -> Unit = {},
  onSetDayRest: (day: Int, isRest: Boolean) -> Unit = { _, _ -> },
  onEditDay: (day: Int) -> Unit = {},
  onExportDay: (day: Int) -> Unit = {},
  copyMode: Boolean = false,
  onCancelCopy: () -> Unit = {},
  onCopyFromDay: (day: Int) -> Unit = {},
  deleteMode: Boolean = false,
  onCancelDelete: () -> Unit = {},
  onDeleteDays: (days: Set<Int>) -> Unit = {},
  footer: (@Composable () -> Unit)? = null,
  navigateToDay: (Int) -> Unit
) {
  val nextDay = plan.nextWorkoutDay(completedDays)
  val aligned = plan.workoutStartDate.toEpochMilli() != 0L
  val selection = rememberPlanEditSelection(deleteMode)
  val header: (@Composable () -> Unit)? = if (!editMode) null else {
    {
      PlanEditBanner(
        selection,
        isEmpty = plan.totalDays == 0,
        copyMode = copyMode,
        deleteMode = deleteMode,
        onExitEdit = onExitEdit,
        onCancelCopy = onCancelCopy,
        onCancelDelete = onCancelDelete,
        modifier = Modifier.padding(bottom = 6.dp)
      )
    }
  }
  val onDayClick: (day: Int) -> (() -> Unit)? = { day ->
    when {
      deleteMode -> ({ selection.toggleDelete(day) })
      copyMode -> ({ onCopyFromDay(day) })
      editMode -> ({ selection.editingDay = day })
      day in plan.restDays -> null
      else -> ({ navigateToDay(day) })
    }
  }
  val markedForDelete: (day: Int) -> Boolean = { deleteMode && it in selection.daysToDelete }

  if (plan.totalDays > MAX_DAYS_AS_LIST) {
    SequenceDayGrid(
      plan, completedDays, nextDay, aligned, contentPadding, header, footer, onDayClick, markedForDelete
    )
  } else {
    SequenceDayColumn(
      plan, completedDays, nextDay, aligned, contentPadding, header, footer, onDayClick, markedForDelete
    )
  }

  PlanEditDialogs(
    selection,
    plan,
    onClearDay = onClearDay,
    onSetDayRest = onSetDayRest,
    onEditDay = onEditDay,
    onExportDay = onExportDay,
    onCancelDelete = onCancelDelete,
    onDeleteDays = onDeleteDays
  )
}

@Composable
private fun SequenceDayColumn(
  plan: WorkoutPlan,
  completedDays: Map<Int, Instant>,
  nextDay: Int?,
  aligned: Boolean,
  contentPadding: PaddingValues,
  header: (@Composable () -> Unit)?,
  footer: (@Composable () -> Unit)?,
  onDayClick: (day: Int) -> (() -> Unit)?,
  markedForDelete: (day: Int) -> Boolean
) {
  val listState = rememberLazyListState(initialFirstVisibleItemIndex = ((nextDay ?: 1) - 2).coerceAtLeast(0))
  ScrollToBannerOnEdit(listState, header != null)
  LazyColumn(
    Modifier
      .fillMaxSize()
      .padding(contentPadding),
    state = listState,
    contentPadding = PaddingValues(10.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp)
  ) {
    if (header != null) item { header() }
    items((1..plan.totalDays).toList(), key = { it }) { day ->
      val isRest = day in plan.restDays
      val isDone = aligned && completedDays[day]?.isAfter(plan.workoutStartDate) == true
      SequenceDayRow(
        day = day,
        isRest = isRest,
        isDone = isDone,
        isNext = day == nextDay,
        markedForDelete = markedForDelete(day),
        onClick = onDayClick(day)
      )
    }
    if (footer != null) item { footer() }
  }
}

@Composable
private fun SequenceDayGrid(
  plan: WorkoutPlan,
  completedDays: Map<Int, Instant>,
  nextDay: Int?,
  aligned: Boolean,
  contentPadding: PaddingValues,
  header: (@Composable () -> Unit)?,
  footer: (@Composable () -> Unit)?,
  onDayClick: (day: Int) -> (() -> Unit)?,
  markedForDelete: (day: Int) -> Boolean
) {
  val rows = (1..plan.totalDays).chunked(DAYS_PER_ROW)
  val listState = rememberLazyListState(
    initialFirstVisibleItemIndex = (((nextDay ?: 1) - 1) / DAYS_PER_ROW - 1).coerceAtLeast(0)
  )
  ScrollToBannerOnEdit(listState, header != null)
  val upNext = stringResource(R.string.sequence_up_next)
  val rest = stringResource(R.string.sequence_rest)
  LazyColumn(
    Modifier
      .fillMaxSize()
      .padding(contentPadding),
    state = listState,
    contentPadding = PaddingValues(10.dp)
  ) {
    if (header != null) item { header() }
    items(rows, key = { it.first() }) { row ->
      Row(Modifier.fillMaxWidth()) {
        row.forEach { day ->
          val isRest = day in plan.restDays
          val label = stringResource(R.string.sequence_day, day)
          val onClick = onDayClick(day)
          Box(
            Modifier
              .weight(1f)
              .height(52.dp)
              .padding(3.dp)
              .let { if (onClick == null) it else it.clickable(onClickLabel = label, onClick = onClick) }
          ) {
            CalendarDayCell(
              title = "$day",
              subtitle = when {
                day == nextDay -> upNext
                isRest -> rest
                else -> ""
              },
              properties = DayProperties(
                isCompletedDay = aligned && completedDays[day]?.isAfter(plan.workoutStartDate) == true,
                isLastViewedDay = false,
                isRestDay = isRest
              ),
              selected = day == nextDay,
              markedForDelete = markedForDelete(day)
            )
          }
        }
        repeat(DAYS_PER_ROW - row.size) { Box(Modifier.weight(1f)) }
      }
    }
    if (footer != null) item { footer() }
  }
}

// The list opens scrolled to the next day, which can leave the edit banner (and its Done button)
// above the fold.
@Composable
private fun ScrollToBannerOnEdit(listState: LazyListState, hasBanner: Boolean) {
  LaunchedEffect(hasBanner) {
    if (hasBanner) listState.scrollToItem(0)
  }
}

@Composable
private fun SequenceDayRow(
  day: Int,
  isRest: Boolean,
  isDone: Boolean,
  isNext: Boolean,
  markedForDelete: Boolean,
  onClick: (() -> Unit)?
) {
  val colors = if (markedForDelete) {
    CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.errorContainer,
      contentColor = MaterialTheme.colorScheme.onErrorContainer
    )
  } else if (isNext) {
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

@Preview
@Composable
private fun SequenceDayGridPreview() {
  val start = Instant.parse("2026-12-01T06:00:00Z")
  RefittedTheme {
    SequenceDayList(
      WorkoutPlan("12 weeks", totalDays = 84, workoutStartDate = start, restDays = listOf(7, 14), followsCalendar = false),
      (1..9).associateWith { start.plus(it.toLong(), ChronoUnit.DAYS) },
      PaddingValues(0.dp)
    ) {}
  }
}
