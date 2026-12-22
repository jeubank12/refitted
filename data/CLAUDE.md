# :data Module

## Purpose

Pure Kotlin domain layer defining business models and repository interfaces with no Android or implementation dependencies.

## Key Responsibilities

- Domain models: `Exercise`, `ExerciseSet`, `ExerciseRecord`, `Record`, `WorkoutPlan`, `SavedState`
- Repository interfaces: `ExerciseRepository`, `WorkoutPlanRepository`, `SavedStateRepository`
- Business logic for step parsing, superset detection

## Important Files

- `models/Exercise.kt` - Exercise definitions. `id` encodes `{muscleGroup}_{name}`; `name` and
  `muscleGroup` are parsed from it (no separate stored field). Custom (BYO) exercises follow the
  same scheme, using the muscle group selected when the exercise was added, so they're queryable
  by muscle-group prefix the same way as admin content. Every exercise id's prefix maps to a
  `MuscleGroup` (or the shared Compound bucket): there is no ungrouped exercise, so filtering by
  muscle group never hides one and needs no "Other" fallback.
- `models/ExerciseSet.kt` - Exercise sets with step parsing logic (computed properties: `isSuperSet`, `primaryStep`, `superStep`, `alternateTag`)
- `models/ExerciseRecord.kt` - Aggregates set + records + pagination hints
- `models/Record.kt` - Historical performance with volume calculation
- `models/WorkoutPlan.kt` - Workout program definition
- `models/PlanTemplate.kt` - A custom plan's or day's structure without install state (start date,
  completions, records) - what JSON export/import carries
- `json/PlanJson.kt` - Encodes/decodes plan and day JSON files (kotlinx.serialization). The `@Serializable`
  DTOs are private to the file, so no other module needs the serialization dependency; bump `VERSION`
  only for a change an older app can't read (new optional keys are already ignored by older readers)
  The exercise template carries a builder's guide (`templateInstructions`): explain any new exercise key
  there, since a test fails on an undocumented one, and keep its example importable
- `repository/ExerciseRepository.kt` - Exercise data operations interface
- `repository/WorkoutPlanRepository.kt` - Workout plan operations interface
- `repository/SavedStateRepository.kt` - State persistence interface

## Dependencies

- Pure Kotlin (no Android)
- Kotlin Coroutines for Flow
- kotlinx.serialization JSON (`implementation` only, for `json/PlanJson.kt`)
- Paging 3 for pagination abstractions (exposed as `api`)

## Testing

```bash
./gradlew :data:test
```

## Used By

- `:room` - Implements repositories, maps entities to domain models
- `:dynamo` - Uses domain models for network serialization
- `:ui` - ViewModels depend on repository interfaces
- `:app` - Binds repository implementations
