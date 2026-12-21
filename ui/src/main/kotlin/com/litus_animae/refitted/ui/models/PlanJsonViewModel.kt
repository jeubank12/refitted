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
import com.litus_animae.refitted.data.models.DayTemplate
import com.litus_animae.refitted.data.models.Exercise
import com.litus_animae.refitted.data.models.PlanTemplate
import com.litus_animae.refitted.data.models.exerciseIds
import com.litus_animae.refitted.data.models.withMatchedExercises
import com.litus_animae.refitted.data.models.WorkoutPlan
import com.litus_animae.refitted.util.LogUtil
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Exports custom plans and days to JSON files, and imports them back as a new plan or a new day.
 * Also exports an exercise template: the exercises the user picks from their server plans, or none
 * for the format guide alone, for writing a plan's days outside the app. See [PlanJson] for the format.
 *
 * An import may only use exercises available in the user's server plans, so any other id in the
 * file is matched to one of them ([Status.MatchNeeded]) before anything is written.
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

    /** Picking the exercises for an exercise template from [plans], the user's server plans. */
    data class TemplateExercisesNeeded(val plans: List<PlanExercises>) : Status

    /** The file's plan name is blank or taken - [error] says which, when it's not the first ask. */
    data class NameNeeded(val template: PlanTemplate, val suggestedName: String, val error: String?) : Status
    /**
     * The file uses exercise ids that aren't [available]. The user picks a match for each of
     * [unknown] in order; [matches] holds those picked so far, so [current] is the one being asked.
     * [preferred] is the file's own catalog, offered first.
     */
    data class MatchNeeded(
      val pending: PendingImport,
      val unknown: List<String>,
      val available: List<Exercise>,
      val matches: Map<String, Exercise>,
    ) : Status {
      val current: String get() = unknown[matches.size]
      val preferred: Set<String>
        get() = when (pending) {
          is PendingImport.Plan -> pending.template.exerciseCatalog
          is PendingImport.Day -> pending.catalog
        }
    }
    data class PlanImported(val plan: WorkoutPlan) : Status
    data class DayImported(val plan: WorkoutPlan, val day: Int) : Status
  }

  data class PlanExercises(val plan: WorkoutPlan, val exercises: List<Exercise>)

  sealed interface PendingImport {
    data class Plan(val template: PlanTemplate) : PendingImport
    data class Day(val plan: WorkoutPlan, val day: DayTemplate, val catalog: Set<String> = emptySet()) : PendingImport
  }

  private var templateCatalog: Map<String, Exercise>? = null

  private val _status = MutableStateFlow<Status>(Status.Idle)
  val status: StateFlow<Status> = _status.asStateFlow()

  fun exportPlan(plan: WorkoutPlan, destination: Uri) = export(destination, "Plan exported.") {
    PlanJson.encode(workoutPlanRepo.exportCustomPlan(plan))
  }

  fun exportDay(plan: WorkoutPlan, day: Int, destination: Uri) = export(destination, "Day $day exported.") {
    PlanJson.encode(workoutPlanRepo.exportCustomDay(plan, day))
  }

  fun chooseTemplateExercises() {
    _status.value = Status.InProgress
    viewModelScope.launch {
      _status.value = withContext(Dispatchers.IO) {
        try {
          val plans = workoutPlanRepo.accessibleWorkouts.first()
            .sortedWith(compareBy({ it.kind.ordinal }, { it.workout }))
          val sections = coroutineScope {
            plans.map { plan -> async { PlanExercises(plan, exerciseRepo.exercisesInPlans(listOf(plan.workout))) } }
              .awaitAll()
          }.filter { it.exercises.isNotEmpty() }
          templateCatalog = catalogOf(sections.flatMap { it.exercises })
          Status.TemplateExercisesNeeded(sections)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          log.e(TAG, "Loading exercises failed", e)
          Status.Notice("Couldn't load the exercises: ${e.message}")
        }
      }
    }
  }

  /** Writes the exercises with [exerciseIds] as a template, or the format guide alone when there are none. */
  fun exportTemplate(exerciseIds: Set<String>, destination: Uri) {
    export(destination, if (exerciseIds.isEmpty()) "Plan format guide exported." else "Exercise template exported.") {
      if (exerciseIds.isEmpty()) return@export PlanJson.encodeTemplate(emptyList())
      // Gone if the app was stopped while the file picker was open.
      val catalog = templateCatalog ?: catalogOf(exerciseRepo.availableExercises())
      val exercises = exerciseIds.mapNotNull(catalog::get).sortedBy { it.id }
      check(exercises.isNotEmpty()) { "Those exercises aren't available. Go online and try again." }
      PlanJson.encodeTemplate(exercises)
    }
  }

  private fun catalogOf(exercises: List<Exercise>): Map<String, Exercise> =
    exercises.groupBy { it.id }
      .mapValues { (_, copies) -> copies.firstOrNull { !it.description.isNullOrBlank() } ?: copies.first() }

  fun importPlan(source: Uri) = import(source) { result ->
    when (result) {
      is PlanJsonResult.Plan -> checkExercises(PendingImport.Plan(result.plan))
      is PlanJsonResult.Day -> Status.Notice(
        "That file is a single day. To add it to a custom plan, select the plan and use Import day in its ⋮ menu."
      )
      else -> rejected(result)
    }
  }

  fun importDay(plan: WorkoutPlan, source: Uri) = import(source) { result ->
    when (result) {
      is PlanJsonResult.Day -> checkExercises(PendingImport.Day(plan, result.day))
      // A filled-in exercise template is a plan file, so one holding a single day imports as that day.
      is PlanJsonResult.Plan -> result.plan.days.singleOrNull()
        ?.let { checkExercises(PendingImport.Day(plan, it, result.plan.exerciseCatalog)) }
        ?: Status.Notice(
          "That file has ${result.plan.days.size} days. Import day adds one, so keep only that day in " +
            "\"days\", or import the whole file from the plan list with Import a plan."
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

  fun chooseMatch(exercise: Exercise) {
    val pending = _status.value as? Status.MatchNeeded ?: return
    val matches = pending.matches + (pending.current to exercise)
    if (matches.size < pending.unknown.size) {
      _status.value = pending.copy(matches = matches)
      return
    }
    _status.value = Status.InProgress
    viewModelScope.launch {
      _status.value = withContext(Dispatchers.IO) {
        try {
          applyImport(pending.pending, matches)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          log.e(TAG, "Import failed", e)
          Status.Notice("Import failed: ${e.message}")
        }
      }
    }
  }

  fun previousMatch() {
    val pending = _status.value as? Status.MatchNeeded ?: return
    if (pending.matches.isEmpty()) return
    _status.value = pending.copy(matches = pending.matches - pending.unknown[pending.matches.size - 1])
  }

  fun dismiss() {
    _status.value = Status.Idle
  }

  private suspend fun checkExercises(pending: PendingImport): Status {
    val ids = when (pending) {
      is PendingImport.Plan -> pending.template.exerciseIds
      is PendingImport.Day -> pending.day.exerciseIds
    }
    if (ids.isEmpty()) return applyImport(pending, emptyMap())
    val available = exerciseRepo.availableExercises()
    if (available.isEmpty()) {
      return Status.Notice(
        "Couldn't check the file's exercises against the ones available. Go online and refresh the plan list, then import again."
      )
    }
    val availableIds = available.mapTo(HashSet()) { it.id }
    val unknown = ids.filterNot { it in availableIds }
    if (unknown.isEmpty()) return applyImport(pending, emptyMap())
    return Status.MatchNeeded(pending, unknown, available, matches = emptyMap())
  }

  private suspend fun applyImport(pending: PendingImport, matches: Map<String, Exercise>): Status = when (pending) {
    is PendingImport.Plan -> {
      val template = pending.template.withMatchedExercises(matches)
      importPlanNamed(template, template.name)
    }
    is PendingImport.Day -> {
      val day = workoutPlanRepo.importCustomDays(pending.plan, listOf(pending.day.withMatchedExercises(matches))).first
      Status.DayImported(workoutPlanRepo.workoutByName(pending.plan.workout).first() ?: pending.plan, day)
    }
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
