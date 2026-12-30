package ru.gigagym.app.data.db

/**
 * SQL миграций вынесен отдельно от Android-класса, чтобы его можно было
 * прогнать в JVM-тесте на настоящем SQLite и сверить со схемой Room.
 */
object MigrationSql {

    val V1_TO_V2: List<String> = listOf(
        "ALTER TABLE `exercises` ADD COLUMN `barWeightKg` REAL",
        "ALTER TABLE `exercises` ADD COLUMN `isTimed` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `exercises` ADD COLUMN `isArchived` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `exercises` ADD COLUMN `createdAt` INTEGER NOT NULL DEFAULT 0",

        "ALTER TABLE `workout_templates` ADD COLUMN `isArchived` INTEGER NOT NULL DEFAULT 0",

        "ALTER TABLE `template_exercises` ADD COLUMN `supersetGroup` INTEGER",
        "ALTER TABLE `template_exercises` ADD COLUMN `restSeconds` INTEGER",
        "ALTER TABLE `template_exercises` ADD COLUMN `startWeightKg` REAL",

        "ALTER TABLE `sessions` ADD COLUMN `dayOfWeek` INTEGER",
        "ALTER TABLE `sessions` ADD COLUMN `feeling` TEXT NOT NULL DEFAULT ''",

        "ALTER TABLE `set_logs` ADD COLUMN `sessionExerciseId` INTEGER",
        "ALTER TABLE `set_logs` ADD COLUMN `note` TEXT NOT NULL DEFAULT ''",

        """
        CREATE TABLE IF NOT EXISTS `session_exercises` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `sessionId` INTEGER NOT NULL,
            `exerciseId` INTEGER NOT NULL,
            `sortOrder` INTEGER NOT NULL,
            `plannedSets` INTEGER NOT NULL,
            `repMin` INTEGER NOT NULL,
            `repMax` INTEGER NOT NULL,
            `note` TEXT NOT NULL,
            `supersetGroup` INTEGER,
            `replacedFromExerciseId` INTEGER,
            `isSkipped` INTEGER NOT NULL,
            FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
            FOREIGN KEY(`exerciseId`) REFERENCES `exercises`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
        )
        """.trimIndent(),

        "CREATE INDEX IF NOT EXISTS `index_session_exercises_sessionId` ON `session_exercises` (`sessionId`)",
        "CREATE INDEX IF NOT EXISTS `index_session_exercises_exerciseId` ON `session_exercises` (`exerciseId`)",

        // Снимок плана для тренировок, начатых до обновления.
        """
        INSERT INTO `session_exercises`
            (`sessionId`, `exerciseId`, `sortOrder`, `plannedSets`, `repMin`, `repMax`, `note`, `isSkipped`)
        SELECT s.`id`, sl.`exerciseId`,
               (SELECT COUNT(DISTINCT sl2.`exerciseId`) FROM `set_logs` sl2
                 WHERE sl2.`sessionId` = s.`id` AND sl2.`exerciseId` < sl.`exerciseId`),
               (SELECT COUNT(*) FROM `set_logs` sl3
                 WHERE sl3.`sessionId` = s.`id` AND sl3.`exerciseId` = sl.`exerciseId` AND sl3.`isWarmup` = 0),
               1, 99, '', 0
        FROM `sessions` s
        JOIN `set_logs` sl ON sl.`sessionId` = s.`id`
        GROUP BY s.`id`, sl.`exerciseId`
        """.trimIndent(),
    )

    val V2_TO_V3: List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS `pain_marks` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `exerciseId` INTEGER NOT NULL,
            `epochDay` INTEGER NOT NULL,
            `zone` TEXT NOT NULL,
            `createdAt` INTEGER NOT NULL DEFAULT 0,
            FOREIGN KEY(`exerciseId`) REFERENCES `exercises`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS `index_pain_marks_exerciseId` ON `pain_marks` (`exerciseId`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_pain_marks_exerciseId_epochDay_zone` " +
            "ON `pain_marks` (`exerciseId`, `epochDay`, `zone`)",
    )

    val V3_TO_V4: List<String> = listOf(
        "ALTER TABLE `exercises` ADD COLUMN `distanceCapable` INTEGER NOT NULL DEFAULT 0",
        "UPDATE `exercises` SET `distanceCapable` = 1 WHERE `name` IN " +
            "('Прогулка фермера', 'Переноска груза у груди') AND `isTimed` = 1",
        "ALTER TABLE `set_logs` ADD COLUMN `durationSeconds` INTEGER",
        "ALTER TABLE `set_logs` ADD COLUMN `distanceMeters` REAL",
        "UPDATE `set_logs` SET `durationSeconds` = `reps` " +
            "WHERE `exerciseId` IN (SELECT `id` FROM `exercises` WHERE `isTimed` = 1)",
        """
        CREATE TABLE IF NOT EXISTS `goals` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `title` TEXT NOT NULL, `description` TEXT NOT NULL, `startEpochDay` INTEGER NOT NULL,
            `deadlineEpochDay` INTEGER, `status` TEXT NOT NULL, `note` TEXT NOT NULL,
            `progressAggregation` TEXT NOT NULL, `achievedAtEpochDay` INTEGER,
            `remindersEnabled` INTEGER NOT NULL DEFAULT 1,
            `reminderIntervalDays` INTEGER NOT NULL DEFAULT 14, `lastReviewedEpochDay` INTEGER
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS `index_goals_status` ON `goals` (`status`)",
        "CREATE INDEX IF NOT EXISTS `index_goals_startEpochDay` ON `goals` (`startEpochDay`)",
        """
        CREATE TABLE IF NOT EXISTS `goal_criteria` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL,
            `type` TEXT NOT NULL, `exerciseId` INTEGER, `metricKey` TEXT NOT NULL,
            `condition` TEXT NOT NULL, `targetWeightKg` REAL, `targetQuantity` REAL,
            `targetSets` INTEGER, `targetValue` REAL, `targetRangeMax` REAL, `unit` TEXT NOT NULL,
            FOREIGN KEY(`goalId`) REFERENCES `goals`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
            FOREIGN KEY(`exerciseId`) REFERENCES `exercises`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS `index_goal_criteria_goalId` ON `goal_criteria` (`goalId`)",
        "CREATE INDEX IF NOT EXISTS `index_goal_criteria_exerciseId` ON `goal_criteria` (`exerciseId`)",
        "CREATE INDEX IF NOT EXISTS `index_goal_criteria_type` ON `goal_criteria` (`type`)",
        """
        CREATE TABLE IF NOT EXISTS `body_measurements` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `epochDay` INTEGER NOT NULL,
            `type` TEXT NOT NULL, `centimeters` REAL NOT NULL
        )
        """.trimIndent(),
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_body_measurements_epochDay_type` " +
            "ON `body_measurements` (`epochDay`, `type`)",
        """
        CREATE TABLE IF NOT EXISTS `goal_tests` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `criterionId` INTEGER NOT NULL,
            `epochDay` INTEGER NOT NULL, `value` REAL NOT NULL, `comment` TEXT NOT NULL,
            `feeling` TEXT NOT NULL, `pain` TEXT NOT NULL,
            FOREIGN KEY(`criterionId`) REFERENCES `goal_criteria`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS `index_goal_tests_criterionId` ON `goal_tests` (`criterionId`)",
        "CREATE INDEX IF NOT EXISTS `index_goal_tests_epochDay` ON `goal_tests` (`epochDay`)",
        """
        CREATE TABLE IF NOT EXISTS `goal_status_history` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL,
            `status` TEXT NOT NULL, `epochDay` INTEGER NOT NULL,
            FOREIGN KEY(`goalId`) REFERENCES `goals`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS `index_goal_status_history_goalId` ON `goal_status_history` (`goalId`)",
        "CREATE INDEX IF NOT EXISTS `index_goal_status_history_goalId_status_epochDay` " +
            "ON `goal_status_history` (`goalId`, `status`, `epochDay`)",
    )

    val V4_TO_V5: List<String> = listOf(
        "ALTER TABLE `cardio_logs` ADD COLUMN `type` TEXT NOT NULL DEFAULT 'RUN'",
    )

    val V5_TO_V6: List<String> = listOf(
        "ALTER TABLE `exercises` ADD COLUMN `progression` TEXT NOT NULL DEFAULT 'DOUBLE'",
    )

    val V6_TO_V7: List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS `nutrition_entries` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `epochDay` INTEGER NOT NULL,
            `meal` TEXT NOT NULL DEFAULT 'SNACK', `name` TEXT NOT NULL,
            `grams` REAL NOT NULL, `kcal` INTEGER NOT NULL, `proteinG` REAL NOT NULL,
            `fatG` REAL NOT NULL, `carbsG` REAL NOT NULL, `createdAt` INTEGER NOT NULL
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS `index_nutrition_entries_epochDay` ON `nutrition_entries` (`epochDay`)",
    )

    val V7_TO_V8: List<String> = listOf(
        "ALTER TABLE `workout_templates` ADD COLUMN `programId` INTEGER NOT NULL DEFAULT 1",
        "CREATE INDEX IF NOT EXISTS `index_workout_templates_programId` ON `workout_templates` (`programId`)",
        """
        CREATE TABLE IF NOT EXISTS `training_programs` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `name` TEXT NOT NULL,
            `isActive` INTEGER NOT NULL DEFAULT 0,
            `createdAt` INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
        "INSERT OR IGNORE INTO `training_programs` (`id`, `name`, `isActive`, `createdAt`) " +
            "VALUES (1, 'Основная программа', 1, 0)",
        """
        CREATE TABLE IF NOT EXISTS `food_products` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `barcode` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `brand` TEXT NOT NULL DEFAULT '',
            `kcalPer100g` INTEGER NOT NULL,
            `proteinPer100g` REAL NOT NULL,
            `fatPer100g` REAL NOT NULL,
            `carbsPer100g` REAL NOT NULL,
            `defaultGrams` REAL NOT NULL DEFAULT 100.0,
            `updatedAt` INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_food_products_barcode` ON `food_products` (`barcode`)",
        """
        CREATE TABLE IF NOT EXISTS `progress_photos` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `epochDay` INTEGER NOT NULL,
            `photoPath` TEXT NOT NULL,
            `pose` TEXT NOT NULL DEFAULT 'FRONT',
            `note` TEXT NOT NULL DEFAULT '',
            `createdAt` INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS `index_progress_photos_epochDay` ON `progress_photos` (`epochDay`)",
    )

    val V8_TO_V9: List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS `water_logs` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `epochDay` INTEGER NOT NULL,
            `ml` INTEGER NOT NULL,
            `createdAt` INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS `index_water_logs_epochDay` ON `water_logs` (`epochDay`)",
        """
        CREATE TABLE IF NOT EXISTS `meal_templates` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `name` TEXT NOT NULL,
            `itemsJson` TEXT NOT NULL DEFAULT '[]',
            `createdAt` INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
    )
}
