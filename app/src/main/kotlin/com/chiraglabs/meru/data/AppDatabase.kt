package com.chiraglabs.meru.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TaskEntity::class,
        HabitEntity::class,
        CompletionEntity::class,
        EffortSessionEntity::class,
        TagEntity::class,
        HabitTagCrossRef::class,
        TaskTagCrossRef::class,
        CountEventEntity::class,
        TaskCompletionEntity::class,
        HabitPlanVersionEntity::class,
        PlanOverrideEntity::class,
        RestDayEntity::class,
        WeeklyFocusEntity::class,
        StageEntity::class,
        SavedLinkEntity::class,
        DayLogEntity::class,
        NoteEntity::class,
    ],
    version = 28,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun habitDao(): HabitDao
    abstract fun effortSessionDao(): EffortSessionDao
    abstract fun tagDao(): TagDao
    abstract fun countEventDao(): CountEventDao
    abstract fun taskCompletionDao(): TaskCompletionDao
    abstract fun planDao(): PlanDao
    abstract fun stageDao(): StageDao
    abstract fun savedLinkDao(): SavedLinkDao
    abstract fun dayLogDao(): DayLogDao
    abstract fun noteDao(): NoteDao

    companion object {
        /**
         * v1 -> v2: habits become soft-deletable (history survives), and an
         * append-only effort log is created and backfilled from existing
         * completions so no practice is ever lost. Minutes-tracked habits
         * carry their logged minutes; other check-ins count as sessions with
         * zero minutes.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `habits` ADD COLUMN `deleted` INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `effort_sessions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `habitId` INTEGER,
                        `habitTitle` TEXT NOT NULL,
                        `habitIcon` TEXT NOT NULL,
                        `day` INTEGER NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `endedAt` INTEGER NOT NULL,
                        `minutes` REAL NOT NULL DEFAULT 0,
                        `source` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_effort_sessions_habitId` ON `effort_sessions` (`habitId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_effort_sessions_day` ON `effort_sessions` (`day`)",
                )
                db.execSQL(
                    """
                    INSERT INTO `effort_sessions`
                        (`habitId`, `habitTitle`, `habitIcon`, `day`, `startedAt`, `endedAt`, `minutes`, `source`)
                    SELECT
                        hc.`habitId`,
                        COALESCE(h.`title`, 'Habit'),
                        COALESCE(h.`icon`, 'meditation'),
                        hc.`day`,
                        hc.`createdAt`,
                        hc.`createdAt`,
                        CASE WHEN h.`trackingMode` = 2 THEN hc.`value` ELSE 0 END,
                        CASE WHEN h.`trackingMode` = 2 THEN 1 ELSE 2 END
                    FROM `habit_completions` hc
                    LEFT JOIN `habits` h ON h.`id` = hc.`habitId`
                    """.trimIndent(),
                )
            }
        }

        /** v2 -> v3: per-habit accent color key. Defaults to "auto" (stable palette assignment). */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `habits` ADD COLUMN `colorKey` TEXT NOT NULL DEFAULT 'auto'",
                )
            }
        }

        /** v3 -> v4: sub-task hierarchy stored as JSON in habits.stepsJson. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `habits` ADD COLUMN `stepsJson` TEXT NOT NULL DEFAULT '[]'",
                )
            }
        }

        /**
         * v4 -> v5: consolidated migration for 14-feature expansion.
         *  - effort_sessions.note    (session journal)
         *  - habits.pausedAt         (vacation mode)
         *  - habits.sortOrder        (drag-to-reorder)
         *  - habits.category         (life-area grouping)
         * sortOrder is backfilled from createdAt ordering so existing users
         * keep their current habit sequence.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `effort_sessions` ADD COLUMN `note` TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE `habits` ADD COLUMN `pausedAt` INTEGER DEFAULT NULL",
                )
                db.execSQL(
                    "ALTER TABLE `habits` ADD COLUMN `sortOrder` INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE `habits` ADD COLUMN `category` TEXT NOT NULL DEFAULT ''",
                )
                // Backfill sortOrder from creation order so existing users keep
                // their current habit sequence.
                db.execSQL(
                    """
                    UPDATE `habits` SET `sortOrder` = (
                        SELECT COUNT(*) FROM `habits` h2
                        WHERE h2.`createdAt` < `habits`.`createdAt`
                    )
                    """.trimIndent(),
                )
            }
        }

        /**
         * v5 -> v6: task drag-to-reorder manual sorting.
         *  - tasks.sortOrder (manual drag-to-reorder)
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `tasks` ADD COLUMN `sortOrder` INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    """
                    UPDATE `tasks` SET `sortOrder` = (
                        SELECT COUNT(*) FROM `tasks` t2
                        WHERE t2.`createdAt` < `tasks`.`createdAt`
                    )
                    """.trimIndent(),
                )
            }
        }

        /**
         * v6 -> v7: index backfill for drift fixes — adds `sortOrder`/`deleted`/`pausedAt`
         * on habits and `sortOrder`/`done`/`dueAt` on tasks for query performance.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habits_sortOrder` ON `habits` (`sortOrder`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habits_deleted` ON `habits` (`deleted`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habits_pausedAt` ON `habits` (`pausedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_sortOrder` ON `tasks` (`sortOrder`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_done` ON `tasks` (`done`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_dueAt` ON `tasks` (`dueAt`)")
            }
        }

        /**
         * v7 -> v8: Reusable Tags and Accumulating Count tracking.
         *  - tags: shared tag namespace with case-insensitive unique normalizedName.
         *  - habit_tag_cross_ref: M:N binding for habits to tags.
         *  - task_tag_cross_ref: M:N binding for tasks to tags.
         *  - count_events: append-only log for lifetime counter increments & task completions.
         *  - habits: countBehavior, unitLabel, linkedTagId.
         *  - Migrates legacy habits.category into tags and habit_tag_cross_ref.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Add accumulator columns to habits
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `countBehavior` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `unitLabel` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `linkedTagId` INTEGER DEFAULT NULL")

                // 2. Create tags table & unique index
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tags` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `normalizedName` TEXT NOT NULL,
                        `colorKey` TEXT DEFAULT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_normalizedName` ON `tags` (`normalizedName`)")

                // 3. Create habit_tag_cross_ref table & indices
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `habit_tag_cross_ref` (
                        `habitId` INTEGER NOT NULL,
                        `tagId` INTEGER NOT NULL,
                        PRIMARY KEY(`habitId`, `tagId`),
                        FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_tag_cross_ref_tagId` ON `habit_tag_cross_ref` (`tagId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_tag_cross_ref_habitId` ON `habit_tag_cross_ref` (`habitId`)")

                // 4. Create task_tag_cross_ref table & indices
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `task_tag_cross_ref` (
                        `taskId` INTEGER NOT NULL,
                        `tagId` INTEGER NOT NULL,
                        PRIMARY KEY(`taskId`, `tagId`),
                        FOREIGN KEY(`taskId`) REFERENCES `tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_tag_cross_ref_tagId` ON `task_tag_cross_ref` (`tagId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_tag_cross_ref_taskId` ON `task_tag_cross_ref` (`taskId`)")

                // 5. Create count_events table & indices
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `count_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `habitId` INTEGER NOT NULL,
                        `day` INTEGER NOT NULL,
                        `amount` REAL NOT NULL,
                        `source` INTEGER NOT NULL,
                        `sourceTaskId` INTEGER DEFAULT NULL,
                        `note` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`sourceTaskId`) REFERENCES `tasks`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_count_events_habitId` ON `count_events` (`habitId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_count_events_sourceTaskId` ON `count_events` (`sourceTaskId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_count_events_day` ON `count_events` (`day`)")

                // 6. Migrate existing habit categories into tags & cross-refs
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `tags` (`name`, `normalizedName`, `createdAt`)
                    SELECT TRIM(`category`), LOWER(TRIM(`category`)), MIN(`createdAt`)
                    FROM `habits`
                    WHERE TRIM(`category`) != ''
                    GROUP BY LOWER(TRIM(`category`))
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `habit_tag_cross_ref` (`habitId`, `tagId`)
                    SELECT h.`id`, t.`id`
                    FROM `habits` h
                    INNER JOIN `tags` t ON LOWER(TRIM(h.`category`)) = t.`normalizedName`
                    WHERE TRIM(h.`category`) != ''
                    """.trimIndent(),
                )
            }
        }

        /** v8 -> v9: optional icon key / emoji for tags. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tags` ADD COLUMN `icon` TEXT DEFAULT NULL")
            }
        }

        /** v9 -> v10: completedAt timestamp on tasks for Logbook & daily rollover. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `completedAt` INTEGER DEFAULT NULL")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_completedAt` ON `tasks` (`completedAt`)")
                db.execSQL("UPDATE `tasks` SET `completedAt` = `updatedAt` WHERE `done` = 1 AND `completedAt` IS NULL")
            }
        }

        /**
         * v10 -> v11: append-only task accomplishment record. Backfills one
         * completion event per currently-completed task so existing history
         * survives every future row cleanup. detailSnapshot is forward-compat
         * for subtask/checklist summaries.
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `task_completions` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`taskId` INTEGER DEFAULT NULL, " +
                        "`titleSnapshot` TEXT NOT NULL, " +
                        "`prioritySnapshot` INTEGER NOT NULL, " +
                        "`completedAt` INTEGER NOT NULL, " +
                        "`detailSnapshot` TEXT DEFAULT NULL, " +
                        "FOREIGN KEY(`taskId`) REFERENCES `tasks`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE SET NULL)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_task_completions_taskId` ON `task_completions` (`taskId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_completions_completedAt` ON `task_completions` (`completedAt`)")
                db.execSQL(
                    "INSERT OR IGNORE INTO `task_completions` " +
                        "(`taskId`, `titleSnapshot`, `prioritySnapshot`, `completedAt`) " +
                        "SELECT `id`, `title`, `priority`, `completedAt` FROM `tasks` " +
                        "WHERE `done` = 1 AND `completedAt` IS NOT NULL",
                )
            }
        }

        /**
         * v11 -> v12: task checklists stored as JSON on the task row (same
         * philosophy as habits.stepsJson). Default "[]" keeps every existing
         * row valid with no backfill.
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `checklistJson` TEXT NOT NULL DEFAULT '[]'")
            }
        }

        /**
         * v12 -> v13: isPinned flag on tasks for pinning at top of screen or inside groups.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `isPinned` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_isPinned` ON `tasks` (`isPinned`)")
            }
        }

        /**
         * v13 -> v14: smart distributed reminders for habits with targets.
         *  - habits.distributedReminderJson
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `distributedReminderJson` TEXT DEFAULT NULL")
            }
        }

        /**
         * v14 -> v15: deadline notifications for tasks.
         *  - tasks.reminderEnabled
         */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `reminderEnabled` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v15 -> v16: Data integrity:
         *  - deduplicate habit_completions and add unique index on (habitId, day)
         *  - drop index_count_events_sourceTaskId and add unique index on (habitId, sourceTaskId)
         *
         * Portable SQL only (no window functions): bundled SQLite on API 26-29
         * predates ROW_NUMBER() support, so dedupe uses a self-join instead.
         */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Deduplicate any existing duplicate completions per (habitId, day),
                // keeping the max-value row (then latest, then highest id).
                db.execSQL(
                    """
                    DELETE FROM `habit_completions` WHERE `id` IN (
                        SELECT c1.`id` FROM `habit_completions` c1
                        JOIN `habit_completions` c2
                          ON c1.`habitId` = c2.`habitId` AND c1.`day` = c2.`day`
                         AND (c2.`value` > c1.`value`
                              OR (c2.`value` = c1.`value`
                                  AND (c2.`createdAt` > c1.`createdAt`
                                       OR (c2.`createdAt` = c1.`createdAt` AND c2.`id` > c1.`id`))))
                    )
                    """.trimIndent(),
                )
                // Deduplicate linked-task count events per (habitId, sourceTaskId),
                // keeping the latest row. NULL sourceTaskId rows never collide.
                db.execSQL(
                    """
                    DELETE FROM `count_events`
                    WHERE `sourceTaskId` IS NOT NULL AND `id` IN (
                        SELECT c1.`id` FROM `count_events` c1
                        JOIN `count_events` c2
                          ON c1.`habitId` = c2.`habitId`
                         AND c1.`sourceTaskId` = c2.`sourceTaskId`
                         AND c2.`id` > c1.`id`
                    )
                    """.trimIndent(),
                )
                db.execSQL("DROP INDEX IF EXISTS `index_habit_completions_habitId`")
                db.execSQL("DROP INDEX IF EXISTS `index_habit_completions_habitId_day`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_habit_completions_habitId_day` ON `habit_completions` (`habitId`, `day`)")

                // Fix count_events: unique constraint should be scoped to (habitId, sourceTaskId)
                db.execSQL("DROP INDEX IF EXISTS `index_count_events_sourceTaskId`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_count_events_sourceTaskId` ON `count_events` (`sourceTaskId`)")
                db.execSQL("DROP INDEX IF EXISTS `index_count_events_habitId_sourceTaskId`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_count_events_habitId_sourceTaskId` ON `count_events` (`habitId`, `sourceTaskId`)")
            }
        }

        /**
         * v16 -> v17: repair pass for databases that already ran v16 or carry
         * legacy ordering ties:
         *  - re-dedupe count_events (idempotent; covers DBs migrated by the
         *    earlier v16 build that lacked the count_events dedupe)
         *  - renumber sortOrder deterministically (createdAt, id) so rows
         *    created in the same millisecond no longer share an order value
         */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    DELETE FROM `count_events`
                    WHERE `sourceTaskId` IS NOT NULL AND `id` IN (
                        SELECT c1.`id` FROM `count_events` c1
                        JOIN `count_events` c2
                          ON c1.`habitId` = c2.`habitId`
                         AND c1.`sourceTaskId` = c2.`sourceTaskId`
                         AND c2.`id` > c1.`id`
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    UPDATE `habits` SET `sortOrder` = (
                        SELECT COUNT(*) FROM `habits` h2
                        WHERE h2.`createdAt` < `habits`.`createdAt`
                           OR (h2.`createdAt` = `habits`.`createdAt` AND h2.`id` < `habits`.`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    UPDATE `tasks` SET `sortOrder` = (
                        SELECT COUNT(*) FROM `tasks` t2
                        WHERE t2.`createdAt` < `tasks`.`createdAt`
                           OR (t2.`createdAt` = `tasks`.`createdAt` AND t2.`id` < `tasks`.`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        /**
         * v17 -> v18: plans, moments and task stages for the redesign (Build
         * plan §5). Additive only: nothing is dropped and no history rewritten.
         *  - moments, seeded with the seven defaults
         *  - habits: plan columns. A reminder becomes a CLOCK plan at that
         *    minute, anything else ANYTIME, window 40; bad-day minimum half the
         *    target for time and targeted count habits (v17's streak rule)
         *  - habit_plan_versions: one per habit (archived too) from the local
         *    day of its createdAt, so every past day has the plan it had
         *  - plan_overrides, rest_days, weekly_focus: empty. The weekly
         *    intention moves out of SettingsStore on first launch, not here
         *  - habit_completions/effort_sessions.loggedLater = 0
         *  - tasks: stage (done -> Done, else Next), duration, recurrence
         */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `moments` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `minuteOfDay` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                listOf("Waking up" to 375, "Coffee" to 390, "Shower" to 480, "Lunch" to 780, "Work ends" to 1080, "Dinner" to 1230, "Bedtime" to 1350)
                    .forEachIndexed { i, (name, minute) ->
                        db.execSQL("INSERT INTO `moments` (`name`, `minuteOfDay`, `sortOrder`) VALUES (?, ?, ?)", arrayOf<Any>(name, minute, i))
                    }

                db.execSQL("ALTER TABLE `habits` ADD COLUMN `planKind` INTEGER NOT NULL DEFAULT ${PlanKind.ANYTIME.ordinal}")
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `momentId` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `afterHabitId` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `planMinute` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `windowMinutes` INTEGER NOT NULL DEFAULT $DEFAULT_WINDOW_MINUTES")
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `minimumAmount` REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `why` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "UPDATE `habits` SET `planKind` = ${PlanKind.CLOCK.ordinal}, `planMinute` = `reminderMinutes` " +
                        "WHERE `reminderMinutes` IS NOT NULL",
                )
                // v17 kept a streak on any day at half the target or more
                // (its half-target streak rule). Carry that over as the bad-day
                // minimum, so streaks survive the upgrade: half the target
                // rounded up, at most target - 1, as the editor allows.
                db.execSQL(
                    "UPDATE `habits` SET `minimumAmount` = MIN(`target` - 1, " +
                        "CAST(`target` / 2.0 AS INTEGER) + (`target` / 2.0 > CAST(`target` / 2.0 AS INTEGER))) " +
                        "WHERE `target` >= 2 AND (`trackingMode` = ${TrackingMode.MINUTES.ordinal} OR " +
                        "(`trackingMode` = ${TrackingMode.COUNT.ordinal} AND `countBehavior` = ${CountBehavior.TARGETED.ordinal}))",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `habit_plan_versions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `habitId` INTEGER NOT NULL,
                        `fromDay` INTEGER NOT NULL,
                        `planKind` INTEGER NOT NULL,
                        `momentId` INTEGER,
                        `afterHabitId` INTEGER,
                        `planMinute` INTEGER,
                        `windowMinutes` INTEGER NOT NULL,
                        FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_habit_plan_versions_habitId_fromDay` " +
                        "ON `habit_plan_versions` (`habitId`, `fromDay`)",
                )
                // fromDay = local midnight of createdAt, the same value
                // Schedule.startOfDayMillis gives: the local date, read back as
                // local time and converted to UTC epoch ms.
                db.execSQL(
                    """
                    INSERT INTO `habit_plan_versions`
                        (`habitId`, `fromDay`, `planKind`, `momentId`, `afterHabitId`, `planMinute`, `windowMinutes`)
                    SELECT `id`,
                        CAST(strftime('%s', date(`createdAt` / 1000, 'unixepoch', 'localtime'), 'utc') AS INTEGER) * 1000,
                        `planKind`, `momentId`, `afterHabitId`, `planMinute`, `windowMinutes`
                    FROM `habits`
                    """.trimIndent(),
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `plan_overrides` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `habitId` INTEGER NOT NULL,
                        `day` INTEGER NOT NULL,
                        `minute` INTEGER NOT NULL,
                        `durationMinutes` INTEGER NOT NULL,
                        FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_plan_overrides_habitId_day` ON `plan_overrides` (`habitId`, `day`)",
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `rest_days` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `day` INTEGER NOT NULL,
                        `habitId` INTEGER,
                        FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_rest_days_day` ON `rest_days` (`day`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_rest_days_habitId` ON `rest_days` (`habitId`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `weekly_focus` (" +
                        "`weekStart` INTEGER NOT NULL, `text` TEXT NOT NULL, PRIMARY KEY(`weekStart`))",
                )

                db.execSQL("ALTER TABLE `habit_completions` ADD COLUMN `loggedLater` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `effort_sessions` ADD COLUMN `loggedLater` INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `stage` INTEGER NOT NULL DEFAULT ${TaskStage.NEXT.ordinal}")
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `durationMinutes` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `recurrence` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `recurAfterDays` INTEGER DEFAULT NULL")
                db.execSQL("UPDATE `tasks` SET `stage` = ${TaskStage.DONE.ordinal} WHERE `done` = 1")
            }
        }

        /** v18 -> v19: a paused habit can come back on a set day (Edit habit › Pause). */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `resumeAt` INTEGER DEFAULT NULL")
            }
        }

        /**
         * v19 → v20: plan_overrides.extra marks a second session that day
         * (never scored). The unique index widens to (habitId, day, extra) so
         * a day can hold both a moved time and an extra session.
         */
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `plan_overrides` ADD COLUMN `extra` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("DROP INDEX IF EXISTS `index_plan_overrides_habitId_day`")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_plan_overrides_habitId_day_extra` " +
                        "ON `plan_overrides` (`habitId`, `day`, `extra`)",
                )
            }
        }

        /**
         * v20 → v21: named Board stages. The four seeds take the old TaskStage
         * ordinals as ids, so tasks.stage needs no rewrite.
         */
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `stages` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                        "`colorKey` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                seedStages(db)
            }
        }

        /** v21 -> v22: links saved for a practice from the share sheet. */
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `saved_links` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`habitId` INTEGER NOT NULL, `title` TEXT NOT NULL, `url` TEXT NOT NULL, " +
                        "`savedAt` INTEGER NOT NULL, `doneAt` INTEGER)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_links_habitId` ON `saved_links` (`habitId`)")
            }
        }

        /**
         * v22 -> v23: how Meru nudges each habit and task (0 Quiet, 1 Normal,
         * 2 Firm). A habit whose reminder was None, and a task whose reminder
         * was off, start Quiet (Meru 0.2 decisions 6 and 8); paced habits keep
         * Normal even though their single reminder time is empty.
         */
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `habits` ADD COLUMN `nudge` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `nudge` INTEGER NOT NULL DEFAULT 1")
                // Quiet only when nothing reminded: no reminder, not paced, and no step with its own alert.
                db.execSQL(
                    "UPDATE `habits` SET `nudge` = 0 WHERE `reminderMinutes` IS NULL AND " +
                        "(`distributedReminderJson` IS NULL OR REPLACE(`distributedReminderJson`, ' ', '') LIKE '%\"enabled\":false%') AND " +
                        "`stepsJson` NOT LIKE '%reminderMinutes%'",
                )
                db.execSQL("UPDATE `tasks` SET `nudge` = 0 WHERE `reminderEnabled` = 0")
            }
        }

        /** v24: a task can be a list that never ends (widgets canvas, board 4). Every task so far is Gone. */
        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `neverEnds` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v25: a task can remind some minutes before its due time (every task so far: at the time,
         * null), and two new tables: the day log (sleep, wake, meals) and notes. Both start empty.
         */
        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `remindBefore` INTEGER")
                db.execSQL("CREATE TABLE IF NOT EXISTS `day_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` INTEGER NOT NULL, `at` INTEGER NOT NULL, `label` TEXT NOT NULL, `what` TEXT NOT NULL, `timeGiven` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_day_log_at` ON `day_log` (`at`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `text` TEXT NOT NULL, `habitId` INTEGER, `taskId` INTEGER, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_createdAt` ON `notes` (`createdAt`)")
            }
        }

        // Existing log entries remain independent until the user links one explicitly.
        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE habits ADD COLUMN liveAction TEXT")
                db.execSQL("ALTER TABLE habits ADD COLUMN logActivity TEXT")
                db.execSQL("ALTER TABLE day_log ADD COLUMN sessionId INTEGER")
            }
        }

        // A task's planned time, beside its due date, and whether a one-day time rings.
        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN plannedDay INTEGER")
                db.execSQL("ALTER TABLE tasks ADD COLUMN plannedMinute INTEGER")
                db.execSQL("ALTER TABLE tasks ADD COLUMN plannedMinutes INTEGER")
                db.execSQL("ALTER TABLE tasks ADD COLUMN plannedRemind INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE plan_overrides ADD COLUMN remind INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v27 -> v28: Your day's moments are gone. A habit planned around one keeps its time as a plain clock
         * time, today's plan and past ones alike; one whose moment is missing becomes any time.
         */
        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("habits", "habit_plan_versions")) {
                    db.execSQL(
                        "UPDATE `$table` SET `planMinute` = (SELECT MAX(0, MIN(1439, m.`minuteOfDay` + COALESCE(`$table`.`planMinute`, 0))) " +
                            "FROM `moments` m WHERE m.`id` = `$table`.`momentId`) WHERE `planKind` = ${PlanKind.RETIRED.ordinal}",
                    )
                    // Its reminder came ten minutes into the moment. At a clock time it comes at that time, as Edit habit says.
                    if (table == "habits") db.execSQL(
                        "UPDATE `habits` SET `reminderMinutes` = `planMinute` WHERE `planKind` = ${PlanKind.RETIRED.ordinal} AND `reminderMinutes` = MIN(1439, `planMinute` + $AFTER_NUDGE_MINUTES)",
                    )
                    db.execSQL(
                        "UPDATE `$table` SET `planKind` = CASE WHEN `planMinute` IS NULL THEN ${PlanKind.ANYTIME.ordinal} ELSE ${PlanKind.CLOCK.ordinal} END " +
                            "WHERE `planKind` = ${PlanKind.RETIRED.ordinal}",
                    )
                    db.execSQL("UPDATE `$table` SET `momentId` = NULL")
                }
                db.execSQL("DROP TABLE `moments`")
            }
        }

        private fun seedStages(db: SupportSQLiteDatabase) {
            DEFAULT_STAGES.forEach { s ->
                db.execSQL(
                    "INSERT OR IGNORE INTO `stages` (`id`, `name`, `colorKey`, `sortOrder`) VALUES (?, ?, ?, ?)",
                    arrayOf<Any>(s.id, s.name, s.colorKey, s.sortOrder),
                )
            }
        }

        /** Every migration, in order. The database and the migration tests both use this. */
        val ALL_MIGRATIONS: Array<Migration> by lazy {
            arrayOf(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8,
                MIGRATION_8_9,
                MIGRATION_9_10,
                MIGRATION_10_11,
                MIGRATION_11_12,
                MIGRATION_12_13,
                MIGRATION_13_14,
                MIGRATION_14_15,
                MIGRATION_15_16,
                MIGRATION_16_17,
                MIGRATION_17_18,
                MIGRATION_18_19,
                MIGRATION_19_20,
                MIGRATION_20_21,
                MIGRATION_21_22,
                MIGRATION_22_23,
                MIGRATION_23_24,
                MIGRATION_24_25,
                MIGRATION_25_26,
                MIGRATION_26_27,
                MIGRATION_27_28,
            )
        }

        /** New installs start with the default stages; upgrades got them from their migrations. */
        private val seedOnCreate = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                seedStages(db)
            }
        }

        /** The database file's name since the first version, from before the app was called Meru.
         *  Phones that already have Meru keep their data in it, so it never changes. */
        const val FILE_NAME = "sadhana.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    FILE_NAME,
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .addCallback(seedOnCreate)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = false)
                    .build().also { instance = it }
            }
    }
}
