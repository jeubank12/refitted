package com.litus_animae.refitted.ui.models

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.litus_animae.refitted.data.reminder.TodayReminder
import com.litus_animae.refitted.data.reminder.TodayReminderRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TodayReminderViewModel @Inject constructor(
  private val repository: TodayReminderRepository
) : ViewModel() {
  /** Null until the stored settings have loaded. */
  val reminder: StateFlow<TodayReminder?> =
    repository.reminder.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

  fun save(reminder: TodayReminder) {
    viewModelScope.launch { repository.setReminder(reminder) }
  }
}
