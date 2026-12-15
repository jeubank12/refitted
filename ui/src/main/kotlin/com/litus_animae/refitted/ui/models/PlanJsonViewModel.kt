package com.litus_animae.refitted.ui.models

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.litus_animae.refitted.data.ExerciseRepository
import com.litus_animae.refitted.data.WorkoutPlanRepository
import com.litus_animae.refitted.data.json.PlanJson
import com.litus_animae.refitted.data.json.PlanJsonResult
import com.litus_animae.refitted.data.models.PlanTemplate
import com.litus_animae.refitted.data.models.WorkoutPlan
import com.litus_animae.refitted.util.LogUtil
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Exports custom plans and days to JSON files, and imports them back as a new plan or a new day.
 * Also exports an exercise template: the exercises available to build from, for writing a plan's
 * days outside the app. See [PlanJson] for the file format.
 */
@HiltViewModel
class PlanJsonViewModel @Inject constructor(
  private val contentResolver: ContentResolver,
  private val workoutPlanRepo: WorkoutPlanRepository,
  private val exerciseRepo: ExerciseRepository,
  private val log: LogUtil,
) : ViewModel() {
  sealed interface Status {
    data object Idle : Status
    data object InProgress : Status
    data class Notice(val message: String) : Status
    data class Exported(val message: String) : Status

    /** The file's plan name is blank or taken - [error] says which, when it's not the first ask. */
    data class NameNeeded(val template: PlanTemplate, val suggestedName: String, val error: String?) : Status
    data class PlanImported(val plan: WorkoutPlan) : Status
    data class DayImported(val plan: WorkoutPlan, val day: Int) : Status
  }

  private val _status = MutableStateFlow<Status>(Status.Idle)
  val status: StateFlow<Status> = _status.asStateFlow()

  fun exportPlan(plan: WorkoutPlan, destination: Uri) = export(destination, "Plan exported.") {
    PlanJson.encode(workoutPlanRepo.exportCustomPlan(plan))
  }

  fun exportDay(plan: WorkoutPlan, day: Int, destination: Uri) = export(destination, "Day $day exported.") {
    PlanJson.encode(workoutPlanRepo.exportCustomDay(plan, day))
  }

  fun exportTemplate(destination: Uri) = export(destination, "Exercise template exported.") {
    val exercises = exerciseRepo.availableExercises()
    check(exercises.isNotEmpty()) { "No exercises are available yet. Go online and refresh the plan list." }
    PlanJson.encodeTemplate(exercises)
  }

  fun importPlan(source: Uri) = import(source) { result ->
    when (result) {
      is PlanJsonResult.Plan -> importPlanNamed(result.plan, result.plan.name)
      is PlanJsonResult.Day -> Status.Notice(
        "That file is a single day. To add it to a plan, open the plan's Edit mode and use Import day."
      )
      else -> rejected(result)
    }
  }

  fun importDay(plan: WorkoutPlan, source: Uri) = import(source) { result ->
    when (result) {
      is PlanJsonResult.Day -> {
        val day = workoutPlanRepo.importCustomDay(plan, result.day)
        Status.DayImported(workoutPlanRepo.workoutByName(plan.workout).first() ?: plan, day)
      }
      is PlanJsonResult.Plan -> Status.Notice(
        "That file is a whole plan. Import it from the plan list with Import a plan."
      )
      else -> rejected(result)
    }
  }

  fun importPlanAs(name: String) {
    val pending = _status.value as? Status.NameNeeded ?: return
    _status.value = Status.InProgress
    viewModelScope.launch {
      _status.value = withContext(Dispatchers.IO) { importPlanNamed(pending.template, name.trim()) }
    }
  }

  fun dismiss() {
    _status.value = Status.Idle
  }

  private suspend fun importPlanNamed(template: PlanTemplate, name: String): Status {
    if (name.isBlank()) return Status.NameNeeded(template, name, error = null)
    return workoutPlanRepo.importCustomPlan(template, name).fold(
      onSuccess = { Status.PlanImported(it) },
      onFailure = { Status.NameNeeded(template, name, it.message ?: "That name can't be used.") }
    )
  }

  private fun rejected(result: PlanJsonResult): Status = Status.Notice(
    when (result) {
      is PlanJsonResult.Invalid -> result.reason
      is PlanJsonResult.NewerThanApp ->
        "That file is from a newer version of Refitted (format ${result.fileVersion}, this app " +
          "reads ${result.appVersion}). Update the app first."
      is PlanJsonResult.Plan, is PlanJsonResult.Day -> error("not a rejection: $result")
    }
  )

  private fun export(destination: Uri, success: String, encode: suspend () -> String) {
    _status.value = Status.InProgress
    viewModelScope.launch {
      _status.value = withContext(Dispatchers.IO) {
        try {
          val text = encode()
          val stream = contentResolver.openOutputStream(destination)
            ?: return@withContext Status.Notice(COULD_NOT_OPEN)
          stream.bufferedWriter().use { it.write(text) }
          Status.Exported(success)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          log.e(TAG, "Export failed", e)
          deletePartial(destination)
          Status.Notice("Export failed: ${e.message}")
        }
      }
    }
  }

  private fun import(source: Uri, apply: suspend (PlanJsonResult) -> Status) {
    _status.value = Status.InProgress
    viewModelScope.launch {
      _status.value = withContext(Dispatchers.IO) {
        try {
          val text = readCapped(source) ?: return@withContext Status.Notice(COULD_NOT_OPEN)
          if (text.length > MAX_FILE_CHARS) {
            return@withContext Status.Notice("That file is too large to be a Refitted plan.")
          }
          apply(PlanJson.decode(text))
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          log.e(TAG, "Import failed", e)
          Status.Notice("Import failed: ${e.message}")
        }
      }
    }
  }

  /** Stops soon after [MAX_FILE_CHARS], so picking a huge file by mistake can't exhaust memory. */
  private fun readCapped(source: Uri): String? {
    val stream = contentResolver.openInputStream(source) ?: return null
    return stream.bufferedReader().use { reader ->
      val text = StringBuilder()
      val chunk = CharArray(8 * 1024)
      while (text.length <= MAX_FILE_CHARS) {
        val read = reader.read(chunk)
        if (read < 0) break
        text.appendRange(chunk, 0, read)
      }
      text.toString()
    }
  }

  private fun deletePartial(destination: Uri) {
    try {
      DocumentsContract.deleteDocument(contentResolver, destination)
    } catch (e: Exception) {
      log.w(TAG, "Could not delete partial export", e)
    }
  }

  private companion object {
    const val TAG = "PlanJsonViewModel"
    const val COULD_NOT_OPEN = "Couldn't open the chosen file."
    const val MAX_FILE_CHARS = 2_000_000
  }
}
