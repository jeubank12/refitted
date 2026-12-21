package com.litus_animae.refitted.ui.compose.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.litus_animae.refitted.data.models.WorkoutPlan

/**
 * What edit, copy and delete modes are in the middle of: the day whose actions are open, and the
 * days checked for deletion. Shared by [WorkoutCalendar] and [SequenceDayList], which both act as
 * the day picker for these modes.
 */
@Stable
internal class PlanEditSelection(editingDay: Int? = null, daysToDelete: List<Int> = emptyList()) {
  var editingDay by mutableStateOf(editingDay)
  var daysToDelete by mutableStateOf(daysToDelete)
  var confirmingDelete by mutableStateOf(false)

  fun toggleDelete(day: Int) {
    daysToDelete = if (day in daysToDelete) daysToDelete - day else daysToDelete + day
  }

  companion object {
    val Saver = listSaver<PlanEditSelection, Int>(
      save = { listOf(it.editingDay ?: 0) + it.daysToDelete },
      restore = { PlanEditSelection(it.first().takeIf { day -> day != 0 }, it.drop(1)) }
    )
  }
}

@Composable
internal fun rememberPlanEditSelection(deleteMode: Boolean): PlanEditSelection {
  val selection = rememberSaveable(saver = PlanEditSelection.Saver) { PlanEditSelection() }
  LaunchedEffect(deleteMode) {
    if (!deleteMode) {
      selection.daysToDelete = emptyList()
      selection.confirmingDelete = false
    }
  }
  return selection
}

@Composable
internal fun PlanEditBanner(
  selection: PlanEditSelection,
  isEmpty: Boolean,
  copyMode: Boolean,
  deleteMode: Boolean,
  onExitEdit: () -> Unit,
  onCancelCopy: () -> Unit,
  onCancelDelete: () -> Unit,
  modifier: Modifier = Modifier
) {
  if (deleteMode) {
    DeleteModeBanner(
      selectedCount = selection.daysToDelete.size,
      onDelete = { selection.confirmingDelete = true },
      onCancel = onCancelDelete,
      modifier = modifier
    )
  } else if (copyMode) {
    CopyModeBanner(onCancel = onCancelCopy, modifier = modifier)
  } else {
    EditModeBanner(isEmpty = isEmpty, onDone = onExitEdit, modifier = modifier)
  }
}

@Composable
internal fun PlanEditDialogs(
  selection: PlanEditSelection,
  plan: WorkoutPlan,
  onClearDay: (day: Int) -> Unit,
  onSetDayRest: (day: Int, isRest: Boolean) -> Unit,
  onEditDay: (day: Int) -> Unit,
  onExportDay: (day: Int) -> Unit,
  onCancelDelete: () -> Unit,
  onDeleteDays: (days: Set<Int>) -> Unit
) {
  if (selection.confirmingDelete) {
    DeleteDaysConfirmDialog(
      count = selection.daysToDelete.size,
      onDismissRequest = { selection.confirmingDelete = false },
      onConfirm = {
        onDeleteDays(selection.daysToDelete.toSet())
        selection.confirmingDelete = false
        onCancelDelete()
      }
    )
  }

  selection.editingDay?.let { day ->
    DayEditDialog(
      day = day,
      isRestDay = plan.restDays.contains(day),
      onDismissRequest = { selection.editingDay = null },
      onEditDay = { onEditDay(day) },
      onClear = { onClearDay(day) },
      onSetRest = { isRest -> onSetDayRest(day, isRest) },
      onExport = { onExportDay(day) }
    )
  }
}

@Composable
private fun EditModeBanner(isEmpty: Boolean, onDone: () -> Unit, modifier: Modifier = Modifier) {
  Surface(
    modifier.fillMaxWidth(),
    shape = RoundedCornerShape(10.dp),
    color = MaterialTheme.colorScheme.primary,
    contentColor = MaterialTheme.colorScheme.onPrimary,
    shadowElevation = 1.dp
  ) {
    Row(
      Modifier
        .fillMaxWidth()
        .padding(14.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      // TODO localize
      Text(
        if (isEmpty) "This is your new plan — tap + below to add your first day"
        else "Editing plan — tap a day to change it",
        Modifier
          .weight(1f)
          .padding(end = 8.dp),
        fontSize = 13.sp
      )
      Button(onClick = onDone) {
        // TODO localize
        Text("Done")
      }
    }
  }
}

@Composable
private fun CopyModeBanner(onCancel: () -> Unit, modifier: Modifier = Modifier) {
  Surface(
    modifier.fillMaxWidth(),
    shape = RoundedCornerShape(10.dp),
    color = MaterialTheme.colorScheme.primary,
    contentColor = MaterialTheme.colorScheme.onPrimary,
    shadowElevation = 1.dp
  ) {
    Row(
      Modifier
        .fillMaxWidth()
        .padding(14.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      // TODO localize
      Text(
        "Copying a day — tap the day you want to copy from",
        Modifier
          .weight(1f)
          .padding(end = 8.dp),
        fontSize = 13.sp
      )
      Button(onClick = onCancel) {
        // TODO localize
        Text("Cancel")
      }
    }
  }
}

@Composable
private fun DeleteModeBanner(
  selectedCount: Int,
  onDelete: () -> Unit,
  onCancel: () -> Unit,
  modifier: Modifier = Modifier
) {
  Surface(
    modifier.fillMaxWidth(),
    shape = RoundedCornerShape(10.dp),
    color = MaterialTheme.colorScheme.errorContainer,
    contentColor = MaterialTheme.colorScheme.onErrorContainer,
    shadowElevation = 1.dp
  ) {
    Row(
      Modifier
        .fillMaxWidth()
        .padding(14.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      // TODO localize
      Text(
        if (selectedCount == 0) "Deleting days — tap the days to remove"
        else "$selectedCount ${if (selectedCount == 1) "day" else "days"} selected",
        Modifier.weight(1f),
        fontSize = 13.sp
      )
      TextButton(onClick = onCancel) {
        // TODO localize
        Text("Cancel")
      }
      Button(
        onClick = onDelete,
        enabled = selectedCount > 0,
        colors = ButtonDefaults.buttonColors(
          containerColor = MaterialTheme.colorScheme.error,
          contentColor = MaterialTheme.colorScheme.onError
        )
      ) {
        // TODO localize
        Text("Delete")
      }
    }
  }
}

@Composable
private fun DeleteDaysConfirmDialog(
  count: Int,
  onDismissRequest: () -> Unit,
  onConfirm: () -> Unit
) {
  AlertDialog(
    onDismissRequest = onDismissRequest,
    // TODO localize
    title = { Text("Delete $count ${if (count == 1) "day" else "days"}?") },
    text = {
      Text(
        "Later days move up to fill the gaps, keeping their completed status. " +
          "This does not remove records of your previous exercise sets."
      )
    },
    confirmButton = { Button(onClick = onConfirm) { Text("Delete") } },
    dismissButton = { TextButton(onClick = onDismissRequest) { Text("Cancel") } }
  )
}
