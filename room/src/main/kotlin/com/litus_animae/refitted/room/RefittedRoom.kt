package com.litus_animae.refitted.room

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.litus_animae.refitted.room.entities.*

@Database(
  entities = [RoomExercise::class, RoomExerciseSet::class, RoomSetRecord::class, RoomWorkoutPlan::class, RoomSavedState::class, RoomDayCompletion::class],
  version = 17
)
@TypeConverters(Converters::class)
abstract class RefittedRoom : RoomDatabase() {
  abstract fun getExerciseDao(): ExerciseDao
  abstract fun getWorkoutPlanDao(): WorkoutPlanDao
  abstract fun getSavedStateDao(): SavedStateDao

  companion object {
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "CREATE TABLE IF NOT EXISTS `SetRecord` " +
            "(`weight` REAL NOT NULL, " +
            "`reps` INTEGER NOT NULL, " +
            "`workout` TEXT, " +
            "`target_set` TEXT, " +
            "`completed` INTEGER NOT NULL, " +
            "`exercise` TEXT NOT NULL, " +
            "PRIMARY KEY(`exercise`, `completed`))"
        )
      }
    }
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "ALTER TABLE `ExerciseSet` " +
            "ADD COLUMN `repsRange` INTEGER NOT NULL default 0"
        )
        db.execSQL(
          "ALTER TABLE `ExerciseSet` " +
            "ADD COLUMN `repsUnit` TEXT"
        )
      }
    }
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.beginTransaction()
        db.execSQL("DROP TABLE `ExerciseSet`")
        db.execSQL(
          "CREATE TABLE `ExerciseSet` (" +
            "`day` TEXT NOT NULL, " +
            "`step` TEXT NOT NULL, " +
            "`workout` TEXT NOT NULL, " +
            "`name` TEXT NOT NULL, " +
            "`note` TEXT NOT NULL, " +
            "`reps` INTEGER NOT NULL, " +
            "`sets` INTEGER NOT NULL, " +
            "`toFailure` INTEGER NOT NULL, " +
            "`rest` INTEGER NOT NULL, " +
            "`repsUnit` TEXT NOT NULL, " +
            "`repsRange` INTEGER NOT NULL, " +
            "PRIMARY KEY(`day`, `step`, `workout`), " +
            "FOREIGN KEY(`name`, `workout`) REFERENCES `Exercise`(`exercise_name`, `exercise_workout`) ON UPDATE NO ACTION ON DELETE NO ACTION )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_exerciseset_name_workout` ON `exerciseset` (`name`, `workout`)")
        db.execSQL("ALTER TABLE `SetRecord` RENAME TO _set_record_old")
        db.execSQL(
          "CREATE TABLE IF NOT EXISTS `SetRecord` " +
            "(`weight` REAL NOT NULL, " +
            "`reps` INTEGER NOT NULL, " +
            "`workout` TEXT NOT NULL, " +
            "`target_set` TEXT NOT NULL, " +
            "`completed` INTEGER NOT NULL, " +
            "`exercise` TEXT NOT NULL, " +
            "PRIMARY KEY(`exercise`, `completed`))"
        )
        db.execSQL(
          "INSERT INTO `SetRecord` (weight, reps, workout, target_set, completed, exercise) " +
            "SELECT weight, reps, COALESCE(workout, ''), COALESCE(target_set, ''), completed, exercise " +
            "FROM _set_record_old"
        )
        db.execSQL("DROP TABLE _set_record_old")
        db.setTransactionSuccessful()
        db.endTransaction()
      }
    }
    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "CREATE TABLE `workouts` (" +
            "`workout` TEXT NOT NULL PRIMARY KEY" +
            ")"
        )
      }
    }
    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "ALTER TABLE `workouts` " +
            "ADD COLUMN `totalDays` INT NOT NULL DEFAULT 84"
        )
        db.execSQL(
          "ALTER TABLE `workouts` " +
            "ADD COLUMN `lastViewedDay` INT NOT NULL DEFAULT 1"
        )
        db.execSQL(
          "CREATE TABLE `SavedState` (" +
            "`key` TEXT NOT NULL PRIMARY KEY," +
            "`value` TEXT NOT NULL" +
            ")"
        )
      }
    }
    val MIGRATION_6_7: Migration = object : Migration(6, 7) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "ALTER TABLE `workouts` " +
            "ADD COLUMN `workoutStartDate` INT NOT NULL DEFAULT 1643673600" // 2/1/22 midnight
        )
      }
    }
    val MIGRATION_7_8: Migration = object : Migration(7, 8) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "ALTER TABLE `workouts` " +
            "ADD COLUMN `restDays` TEXT NOT NULL DEFAULT ''"
        )
      }
    }
    val MIGRATION_8_9: Migration = object : Migration(8, 9) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "ALTER TABLE `exerciseset` " +
            "ADD COLUMN `timeLimit` INT"
        )
        db.execSQL(
          "ALTER TABLE `exerciseset` " +
            "ADD COLUMN `timeLimitUnit` TEXT"
        )
      }
    }
    val MIGRATION_9_10: Migration = object : Migration(9, 10) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `exerciseset`")
        db.execSQL(
          """
          |CREATE TABLE `exerciseset` (
          |    `workout` TEXT NOT NULL, 
          |    `day` TEXT NOT NULL, 
          |    `step` TEXT NOT NULL, 
          |    `primaryStep` INTEGER NOT NULL, 
          |    `superSetStep` INTEGER, 
          |    `alternateStep` TEXT, 
          |    `name` TEXT NOT NULL, 
          |    `note` TEXT NOT NULL, 
          |    `reps` INTEGER NOT NULL, 
          |    `sets` INTEGER NOT NULL, 
          |    `toFailure` INTEGER NOT NULL, 
          |    `rest` INTEGER NOT NULL, 
          |    `repsUnit` TEXT NOT NULL, 
          |    `repsRange` INTEGER NOT NULL, 
          |    `timeLimit` INTEGER, 
          |    `timeLimitUnit` TEXT, 
          |    PRIMARY KEY(`day`, `step`, `workout`), 
          |    FOREIGN KEY(`name`, `workout`) 
          |        REFERENCES `Exercise`(`exercise_name`, `exercise_workout`) 
          |        ON UPDATE NO ACTION 
          |        ON DELETE NO ACTION 
          |)""".trimMargin()
        )
        db.execSQL("CREATE INDEX `index_exerciseset_name_workout` ON `exerciseset` (`name`, `workout`)")
      }
    }

    val MIGRATION_10_11: Migration = object : Migration(10, 11) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "ALTER TABLE `workouts` " +
            "ADD COLUMN `description` TEXT NOT NULL DEFAULT ''"
        )
        db.execSQL(
          "ALTER TABLE `workouts` " +
            "ADD COLUMN `globalAlternateLabels` TEXT NOT NULL DEFAULT ''"
        )
        db.execSQL(
          "ALTER TABLE `workouts` " +
            "ADD COLUMN `globalAlternate` INT"
        )
      }
    }

    val MIGRATION_11_12: Migration = object : Migration(11, 12) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "ALTER TABLE `exerciseset` " +
            "ADD COLUMN `repsSequence` TEXT NOT NULL DEFAULT ''"
        )
      }
    }

    val MIGRATION_12_13: Migration = object : Migration(12, 13) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "ALTER TABLE `workouts` " +
            "ADD COLUMN `isCustom` INTEGER NOT NULL DEFAULT 0"
        )
      }
    }

    val MIGRATION_13_14: Migration = object : Migration(13, 14) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "ALTER TABLE `workouts` " +
            "ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'PROGRAM'"
        )
      }
    }

    // Backfills every existing row's id to its current name - correct because no row can have
    // been renamed since a separate id didn't exist before this migration.
    val MIGRATION_14_15: Migration = object : Migration(14, 15) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "ALTER TABLE `workouts` " +
            "ADD COLUMN `id` TEXT NOT NULL DEFAULT ''"
        )
        db.execSQL("UPDATE `workouts` SET `id` = `workout` WHERE `id` = ''")
      }
    }

    // Backfills each day's completion from the records already logged against it, the same
    // "latest record whose target_set starts with that day" the calendar used to derive on read.
    val MIGRATION_15_16: Migration = object : Migration(15, 16) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "CREATE TABLE IF NOT EXISTS `DayCompletion` " +
            "(`workout` TEXT NOT NULL, " +
            "`day` INTEGER NOT NULL, " +
            "`completed` INTEGER NOT NULL, " +
            "PRIMARY KEY(`workout`, `day`))"
        )
        db.execSQL(
          "INSERT INTO `DayCompletion` (`workout`, `day`, `completed`) " +
            "SELECT `workout`, `day`, MAX(`completed`) FROM (" +
            "SELECT `workout`, `completed`, CAST(CASE WHEN INSTR(`target_set`, '.') > 0 " +
            "THEN SUBSTR(`target_set`, 1, INSTR(`target_set`, '.') - 1) " +
            "ELSE `target_set` END AS INTEGER) AS `day` FROM `SetRecord`" +
            ") WHERE `day` > 0 GROUP BY `workout`, `day`"
        )
      }
    }

    val MIGRATION_16_17: Migration = object : Migration(16, 17) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          "ALTER TABLE `workouts` " +
            "ADD COLUMN `followsCalendar` INTEGER NOT NULL DEFAULT 1"
        )
      }
    }
  }
}
