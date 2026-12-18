package com.litus_animae.refitted.data.models

/**
 * Ranks available exercises as likely matches for an exercise id that isn't one of them (e.g. from
 * a hand- or AI-written plan file), by shared name words, then by muscle group. Exercises in
 * [preferred] (the file's own catalog) all come before the rest.
 */
object ExerciseMatcher {
  fun suggestions(id: String, available: List<Exercise>, preferred: Set<String> = emptySet()): List<Exercise> {
    val wanted = Exercise("", id)
    val words = words(wanted.name ?: id)
    val group = wanted.muscleGroup?.let { MuscleGroup.ofPrefix(it) }
    return available
      .map { it to score(words, group, it) }
      .sortedWith(
        compareByDescending<Pair<Exercise, Double>> { it.first.id in preferred }
          .thenByDescending { it.second }
          .thenBy { it.first.id }
      )
      .map { it.first }
  }

  private fun score(words: Set<String>, group: MuscleGroup?, candidate: Exercise): Double {
    val candidateWords = words(candidate.name ?: candidate.id)
    val union = (words + candidateWords).size
    val overlap = if (union == 0) 0.0 else (words intersect candidateWords).size.toDouble() / union
    val sameGroup = group != null && candidate.muscleGroup?.let { MuscleGroup.ofPrefix(it) } == group
    return overlap + if (sameGroup) 0.25 else 0.0
  }

  private fun words(name: String): Set<String> =
    name.lowercase()
      .split("[^a-z0-9]+".toRegex())
      .filter { it.isNotEmpty() }
      .map { it.removeSuffix("s") }
      .toSet()
}
