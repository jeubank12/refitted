package com.litus_animae.refitted.ui.compose.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldDefaults
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.MutableThreePaneScaffoldState
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirectiveWithTwoPanesOnMediumWidth
import androidx.compose.material3.adaptive.layout.calculateThreePaneScaffoldValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.litus_animae.refitted.data.models.WorkoutPlan
import com.litus_animae.refitted.ui.compose.Changelog
import com.litus_animae.refitted.ui.compose.util.cutoutAffects
import com.litus_animae.refitted.ui.compose.util.rememberDisplayCutoutBoundingRects
import com.litus_animae.refitted.ui.models.PlanJsonViewModel
import com.litus_animae.refitted.ui.models.UserViewModel
import com.litus_animae.refitted.ui.models.WorkoutViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun Calendar(
  modifier: Modifier = Modifier,
  navigateToWorkoutDay: (WorkoutPlan, Int, editing: Boolean) -> Unit,
  workoutModel: WorkoutViewModel = viewModel(),
  userModel: UserViewModel = viewModel()
) {
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  var showCreateCustomDialog by rememberSaveable { mutableStateOf(false) }
  var editMode by rememberSaveable { mutableStateOf(false) }
  // Whether the user is currently picking a source day for "copy from…" - see
  // WorkoutDetailPane's onCopyModeChange and Calendar.kt's copyMode-gated tap routing.
  var copyMode by rememberSaveable { mutableStateOf(false) }
  var deleteMode by rememberSaveable { mutableStateOf(false) }
  // True once the user explicitly opens the plan menu at Compact width - the calendar is always
  // the default/home screen, this is only ever set by an explicit tap, never derived from
  // selection state, so there's no state where the menu accidentally becomes the landing screen.
  var planMenuOpen by rememberSaveable { mutableStateOf(false) }
  // Rename/delete dialog targets, shared between the calendar overflow menu and the plan-list
  // row's long-press/swipe actions - transient dialog state, not worth surviving process death.
  var renameTarget by remember { mutableStateOf<String?>(null) }
  var renameError by remember { mutableStateOf<String?>(null) }
  var deleteTarget by remember { mutableStateOf<String?>(null) }

  val selectedWorkoutPlan by workoutModel.currentWorkout.collectAsState(
    initial = workoutModel.savedStateLastWorkoutPlan,
    Dispatchers.IO
  )
  // A freshly created custom plan has nothing to "use" yet - land straight in edit mode.
  LaunchedEffect(selectedWorkoutPlan?.workout) {
    if (selectedWorkoutPlan?.isCustom == true && selectedWorkoutPlan?.totalDays == 0) {
      editMode = true
    }
  }
  val planJsonModel: PlanJsonViewModel = hiltViewModel()
  val planJsonLaunchers = rememberPlanJsonLaunchers(planJsonModel, selectedWorkoutPlan)
  val savedSelectedPlanLoading = workoutModel.savedStateLoading
  val completedDaysLoading = workoutModel.completedDaysLoading

  val completedDays by workoutModel.completedDays.collectAsState(
    initial = emptyMap(),
    Dispatchers.IO
  )

  val shouldShowChangelog by userModel.shouldShowChangelog()
    .collectAsStateWithLifecycle(initialValue = false)
  if (shouldShowChangelog) {
    Changelog { userModel.setChangelogShown() }
  }

  // Zero the built-in gutter - the two panes' own TopAppBars (matched in height/color) plus a
  // single hairline drawn at their shared boundary read as one continuous bar, which a visible
  // gutter would break apart into two separate-looking blocks.
  val windowAdaptiveInfo = currentWindowAdaptiveInfoV2()
  val directive = calculatePaneScaffoldDirectiveWithTwoPanesOnMediumWidth(windowAdaptiveInfo)
    .let { it.copy(horizontalPartitionSpacerSize = 0.dp) }
  val focusedRole = if (planMenuOpen) ListDetailPaneScaffoldRole.List else ListDetailPaneScaffoldRole.Detail
  val scaffoldValue = calculateThreePaneScaffoldValue(
    maxHorizontalPartitions = directive.maxHorizontalPartitions,
    adaptStrategies = ListDetailPaneScaffoldDefaults.adaptStrategies(),
    currentDestination = ThreePaneScaffoldDestinationItem<Nothing>(pane = focusedRole)
  )
  // Backed by MutableThreePaneScaffoldState + animateTo rather than passing scaffoldValue
  // straight through: the value-only overload snaps instantly, which is what made the menu
  // icon/title/pane content all jump independently instead of a single slide transition.
  val paneScaffoldState = remember { MutableThreePaneScaffoldState(scaffoldValue) }
  LaunchedEffect(scaffoldValue) { paneScaffoldState.animateTo(scaffoldValue) }

  // Whether the open/close icon should show at all is a question of window width - can both
  // panes fit together? - not of which pane is currently focused, so it stays constant across
  // every tap at a given width.
  val bothPanesFit = directive.maxHorizontalPartitions >= 2
  // bothPanesFit is width-only - an unfolded phone/tablet in portrait is comfortably Medium+
  // width but has plenty of height, so the compact-height squeeze (calendar's sidebar, the
  // shrunk single-line TopAppBars, the compact sign-in row with no "signed in as" caption) is
  // only warranted in landscape, where height is actually scarce. Same threshold as the
  // exercise screen's bothPanesFit height gate.
  val compactPaneLayout = bothPanesFit &&
    !windowAdaptiveInfo.windowSizeClass.isHeightAtLeastBreakpoint(480)

  BackHandler(enabled = scaffoldValue[ListDetailPaneScaffoldRole.Detail] == PaneAdaptedValue.Hidden) {
    planMenuOpen = false
  }

  // Bounds-based, not edge-based - a cutout is compared against each pane's own measured window
  // bounds rather than assumed from which screen edge a role owns, so it correctly resolves to
  // "unaffected" even for cutouts WindowInsetsSides can't attribute to a side (e.g. a top-mounted
  // punch-hole). null until first layout - cutoutAffects treats that as conservatively affected.
  val cutoutRects = rememberDisplayCutoutBoundingRects()
  var listPaneBounds by remember { mutableStateOf<Rect?>(null) }
  var detailPaneBounds by remember { mutableStateOf<Rect?>(null) }
  val listAffectedByCutout = cutoutAffects(listPaneBounds, cutoutRects)
  val detailAffectedByCutout = cutoutAffects(detailPaneBounds, cutoutRects)

  Box(
    modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
  ) {
    ListDetailPaneScaffold(
      directive = directive,
      scaffoldState = paneScaffoldState,
      detailPane = {
        AnimatedPane(Modifier.onGloballyPositioned { detailPaneBounds = it.boundsInWindow() }) {
          WorkoutDetailPane(
            selectedWorkoutPlan = selectedWorkoutPlan,
            completedDays = completedDays,
            savedSelectedPlanLoading = savedSelectedPlanLoading,
            completedDaysLoading = completedDaysLoading,
            editMode = editMode,
            onEditModeChange = { editMode = it },
            onRenameRequest = {
              renameTarget = it
              renameError = null
            },
            onDeleteRequest = { deleteTarget = it },
            onExportPlan = planJsonLaunchers.exportPlan,
            onExportDay = planJsonLaunchers.exportDay,
            onImportDays = planJsonLaunchers.importDays,
            copyMode = copyMode,
            onCopyModeChange = { copyMode = it },
            onCopyFromDay = { fromDay ->
              selectedWorkoutPlan?.let { plan ->
                val newDayNumber = plan.totalDays + 1
                workoutModel.copyDay(plan, fromDay)
                copyMode = false
                scope.launch {
                  // TODO localize
                  snackbarHostState.showSnackbar("Copied Day $fromDay to Day $newDayNumber")
                }
              }
            },
            deleteMode = deleteMode,
            onDeleteModeChange = { deleteMode = it },
            showMenuButton = !bothPanesFit,
            wideLayout = compactPaneLayout,
            onOpenMenu = { planMenuOpen = true },
            workoutModel = workoutModel,
            userModel = userModel,
            navigateToWorkoutDay = navigateToWorkoutDay,
            affectedByCutout = detailAffectedByCutout
          )
        }
      },
      listPane = {
        AnimatedPane(Modifier.onGloballyPositioned { listPaneBounds = it.boundsInWindow() }) {
          WorkoutPlanListPane(
            workoutModel = workoutModel,
            userModel = userModel,
            snackbarHostState = snackbarHostState,
            showBackButton = !bothPanesFit,
            wideLayout = compactPaneLayout,
            affectedByCutout = listAffectedByCutout,
            selectedWorkoutName = selectedWorkoutPlan?.workout,
            onBack = { planMenuOpen = false },
            onSelect = {
              planMenuOpen = false
              if (it.workout != selectedWorkoutPlan?.workout) {
                editMode = false
                copyMode = false
                deleteMode = false
                workoutModel.loadWorkoutDaysCompleted(it)
              }
            },
            onCreateCustom = {
              planMenuOpen = false
              showCreateCustomDialog = true
            },
            onImportPlan = planJsonLaunchers.importPlan,
            onExportTemplate = planJsonLaunchers.exportTemplate,
            onRenameRequest = {
              renameTarget = it.workout
              renameError = null
            }
          )
        }
      }
    )
    SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
  }

  PlanJsonDialogs(
    planJsonModel,
    onPlanImported = { plan ->
      planMenuOpen = false
      editMode = false
      copyMode = false
      deleteMode = false
      workoutModel.loadWorkoutDaysCompleted(plan)
      // TODO localize
      scope.launch { snackbarHostState.showSnackbar("Imported \"${plan.workout}\"") }
    },
    onDaysImported = { plan, days ->
      workoutModel.loadWorkoutDaysCompleted(plan)
      // TODO localize
      val label = if (days.first == days.last) "Day ${days.first}" else "Days ${days.first}-${days.last}"
      scope.launch { snackbarHostState.showSnackbar("Imported $label") }
    },
    onExported = { message -> scope.launch { snackbarHostState.showSnackbar(message) } },
  )

  if (showCreateCustomDialog) {
    NewCustomWorkoutDialog(
      onDismissRequest = { showCreateCustomDialog = false },
      onCreate = {
        workoutModel.createCustomWorkout(it)
        showCreateCustomDialog = false
      }
    )
  }

  renameTarget?.let { target ->
    RenamePlanDialog(
      currentName = target,
      errorMessage = renameError,
      onDismissRequest = {
        renameTarget = null
        renameError = null
      },
      onRename = { newName ->
        renameError = null
        workoutModel.renameCustomWorkout(
          target,
          newName,
          onSuccess = { renameTarget = null },
          onError = { message -> renameError = message }
        )
      },
      onDelete = {
        renameTarget = null
        renameError = null
        deleteTarget = target
      }
    )
  }

  deleteTarget?.let { target ->
    DeletePlanConfirmDialog(
      planName = target,
      onDismissRequest = { deleteTarget = null },
      onConfirm = {
        workoutModel.deleteCustomWorkout(target)
        if (selectedWorkoutPlan?.workout == target) {
          editMode = false
          copyMode = false
          deleteMode = false
        }
        deleteTarget = null
      }
    )
  }
}
