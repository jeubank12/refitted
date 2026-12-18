package com.litus_animae.refitted.data.models

import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * Domain model aggregating an exercise set with its historical records and pagination.
 */
data class ExerciseRecord(
  val targetSet: ExerciseSet,
  val defaultRecord: Record,
  val latestRecord: Flow<Record>,
  val allSets: Flow<PagingData<SetRecord>>,
  val currentRecords: Flow<List<Record>>,
  val recentSets: Flow<List<SetRecord>> = emptyFlow(),
  // When other exercises in the same muscle group were trained, newest first.
  val muscleGroupTrainedAt: Flow<List<Instant>> = flowOf(emptyList())
) {
  val currentRecordsCount = currentRecords.map { sets -> sets.size }

  override fun toString(): String {
    return "Record:$targetSet"
  }
}
