package com.litus_animae.refitted.ui.compose.calendar

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.litus_animae.refitted.data.models.WorkoutPlan
import com.litus_animae.refitted.ui.models.PlanJsonViewModel
import com.litus_animae.refitted.ui.models.PlanJsonViewModel.Status

class PlanJsonLaunchers(
  val exportPlan: () -> Unit,
  val exportDay: (day: Int) -> Unit,
  val importPlan: () -> Unit,
  val importDays: () -> Unit,
  val exportTemplate: () -> Unit,
)

// Pickers often type a .json file by its source (a download, a chat attachment) rather than its
// extension, so plain-text and untyped files stay pickable too.
private val importTypes = arrayOf("application/json", "text/*", "application/octet-stream")

/** Exports and day imports act on [plan], the selected plan when the picker returns. */
@Composable
fun rememberPlanJsonLaunchers(model: PlanJsonViewModel, plan: WorkoutPlan?): PlanJsonLaunchers {
  val currentPlan by rememberUpdatedState(plan)
  // The file picker returns only a uri, so the day being exported waits here.
  var exportingDay by rememberSaveable { mutableStateOf<Int?>(null) }
  val createPlan = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/json")
  ) { uri -> currentPlan?.let { if (uri != null) model.exportPlan(it, uri) } }
  val createDay = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/json")
  ) { uri ->
    val day = exportingDay
    exportingDay = null
    currentPlan?.let { if (uri != null && day != null) model.exportDay(it, day, uri) }
  }
  val openPlan = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    uri?.let(model::importPlan)
  }
  val openDay = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    currentPlan?.let { if (uri != null) model.importDays(it, uri) }
  }
  return remember(createPlan, createDay, openPlan, openDay) {
    PlanJsonLaunchers(
      exportPlan = { currentPlan?.let { createPlan.launch(fileName(it.workout)) } },
      exportDay = { day ->
        currentPlan?.let {
          exportingDay = day
          createDay.launch(fileName("${it.workout} - Day $day"))
        }
      },
      importPlan = { openPlan.launch(importTypes) },
      importDays = { openDay.launch(importTypes) },
      exportTemplate = model::chooseTemplateExercises,
    )
  }
}

private fun fileName(base: String) = base.replace("[\\\\/:*?\"<>|]".toRegex(), "_") + ".json"

@Composable
fun PlanJsonDialogs(
  model: PlanJsonViewModel,
  onPlanImported: (WorkoutPlan) -> Unit,
  onDaysImported: (WorkoutPlan, days: IntRange) -> Unit,
  onExported: (message: String) -> Unit,
) {
  val status by model.status.collectAsStateWithLifecycle()
  // The file picker returns only a uri, so the exercises picked for the template wait here.
  var templateExerciseIds by rememberSaveable { mutableStateOf<List<String>?>(null) }
  val createTemplate = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/json")
  ) { uri ->
    val exerciseIds = templateExerciseIds
    templateExerciseIds = null
    if (uri != null && exerciseIds != null) model.exportTemplate(exerciseIds.toSet(), uri)
  }
  when (val current = status) {
    Status.Idle -> {}
    Status.InProgress -> AlertDialog(
      onDismissRequest = {},
      text = { CircularProgressIndicator() },
      confirmButton = {},
    )
    is Status.Notice -> AlertDialog(
      onDismissRequest = model::dismiss,
      text = { Text(current.message) },
      // TODO localize
      confirmButton = { Button(model::dismiss) { Text("OK") } },
    )
    is Status.TemplateExercisesNeeded -> ExportTemplateDialog(
      plans = current.plans,
      onDismissRequest = model::dismiss,
      onExport = { exerciseIds ->
        templateExerciseIds = exerciseIds.toList()
        model.dismiss()
        createTemplate.launch(
          fileName(if (exerciseIds.isEmpty()) "Refitted plan format guide" else "Refitted exercise template")
        )
      },
    )
    is Status.NameNeeded -> ImportPlanNameDialog(
      suggestedName = current.suggestedName,
      errorMessage = current.error,
      onDismissRequest = model::dismiss,
      onImport = model::importPlanAs,
    )
    is Status.MatchNeeded -> MatchExerciseDialog(
      unknownId = current.current,
      position = current.matches.size + 1,
      count = current.unknown.size,
      available = current.available,
      preferred = current.preferred,
      onChoose = model::chooseMatch,
      onBack = if (current.matches.isEmpty()) null else model::previousMatch,
      onDismissRequest = model::dismiss,
    )
    is Status.PlanImported -> LaunchedEffect(current) {
      onPlanImported(current.plan)
      model.dismiss()
    }
    is Status.DaysImported -> LaunchedEffect(current) {
      onDaysImported(current.plan, current.days)
      model.dismiss()
    }
    is Status.Exported -> LaunchedEffect(current) {
      onExported(current.message)
      model.dismiss()
    }
  }
}
