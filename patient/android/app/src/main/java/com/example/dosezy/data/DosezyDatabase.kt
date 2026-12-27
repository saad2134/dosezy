/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.dosezy.data.converters.Converters
import com.example.dosezy.data.dao.MedicineDao
import com.example.dosezy.data.dao.ScheduleDao
import com.example.dosezy.data.dao.SharedStockDao
import com.example.dosezy.data.dao.UserDao
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.SharedStock
import com.example.dosezy.data.model.User

@Database(
    entities = [User::class, Medicine::class, ScheduleEntry::class, SharedStock::class],
    version = 29,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class DosezyDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun medicineDao(): MedicineDao
    abstract fun scheduleDao(): ScheduleDao
    abstract fun sharedStockDao(): SharedStockDao

    companion object {
        @Volatile
        private var INSTANCE: DosezyDatabase? = null

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE medicines ADD COLUMN currentStock INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE medicines ADD COLUMN refillThreshold INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE medicines ADD COLUMN autoDeductOnTake INTEGER NOT NULL DEFAULT 1")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // User table additions
                db.execSQL("ALTER TABLE users ADD COLUMN allergies TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE users ADD COLUMN medicalConditions TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE users ADD COLUMN naggingRemindersEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE users ADD COLUMN naggingIntervalMinutes INTEGER NOT NULL DEFAULT 5")
                db.execSQL("ALTER TABLE users ADD COLUMN naggingMaxRepeats INTEGER NOT NULL DEFAULT 3")

                // Medicine table additions
                db.execSQL("ALTER TABLE medicines ADD COLUMN notes TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE medicines ADD COLUMN pillShape TEXT NOT NULL DEFAULT 'ROUND'")
                db.execSQL("ALTER TABLE medicines ADD COLUMN pillColor TEXT NOT NULL DEFAULT '#1193D4'")
                db.execSQL("ALTER TABLE medicines ADD COLUMN startDate INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE medicines ADD COLUMN endDate INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE medicines ADD COLUMN durationDays INTEGER DEFAULT NULL")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN alarmSound TEXT NOT NULL DEFAULT 'SYSTEM_DEFAULT'")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE medicines ADD COLUMN isArchived INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN alarmDurationSeconds INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN customAlarmSoundPath TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE users ADD COLUMN customAlarmSoundTitle TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN allowDoseSkipping INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE schedule_entries ADD COLUMN skipReason TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN allowCustomDoseTime INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN hideAddMedicineNavButton INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE medicines ADD COLUMN customDosages TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE schedule_entries ADD COLUMN dosage REAL DEFAULT NULL")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN allowDoseUndo INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE users ADD COLUMN promptDoseNotes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE schedule_entries ADD COLUMN doseNotes TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN allowDoseNotes INTEGER NOT NULL DEFAULT 0")
            }
        }

        // Guard: Migration 16->17 adds slideActionsEnabled, timelineModeEnabled, and thickerCalendarDayHighlight columns with non-destructive defaults
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN slideActionsEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE users ADD COLUMN timelineModeEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE users ADD COLUMN thickerCalendarDayHighlight INTEGER NOT NULL DEFAULT 0")
            }
        }

        // Guard: Migration 17->18 adds intakeSafeguardEnabled and intakeCountdownSeconds columns with non-destructive defaults (#104)
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN intakeSafeguardEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE users ADD COLUMN intakeCountdownSeconds INTEGER NOT NULL DEFAULT 120")
            }
        }

        // Guard: Migration 18->19 adds lockscreenDetailsEnabled and customSnoozePopupEnabled columns with safe defaults
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN lockscreenDetailsEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE users ADD COLUMN customSnoozePopupEnabled INTEGER NOT NULL DEFAULT 0")
            }
        }

        // Guard: Migration 19->20 adds reminderType column to users (default ALARM) and medicines (default NULL) (#111)
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN reminderType TEXT NOT NULL DEFAULT 'ALARM'")
                db.execSQL("ALTER TABLE medicines ADD COLUMN reminderType TEXT DEFAULT NULL")
            }
        }

        // Guard: Migration 20->21 converts legacy hour-based considerLateAfter and considerMissedAfter (< 15) to minutes (#119)
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE users SET considerLateAfter = considerLateAfter * 60 WHERE considerLateAfter > 0 AND considerLateAfter < 15")
                db.execSQL("UPDATE users SET considerMissedAfter = considerMissedAfter * 60 WHERE considerMissedAfter > 0 AND considerMissedAfter < 15")
            }
        }

        // Guard: Migration 21->22 migrates currentStock and refillThreshold to REAL to support half doses and fractional inventory tracking (#123)
        // Guard: Explicitly disable foreign keys before dropping medicines table to prevent SQLite ON DELETE CASCADE from wiping schedule_entries
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("PRAGMA foreign_keys = OFF")
                db.execSQL("CREATE TABLE IF NOT EXISTS `medicines_new` (`medicineId` TEXT NOT NULL, `userId` TEXT NOT NULL, `medicationName` TEXT NOT NULL, `dosage` REAL NOT NULL, `dosageUnit` TEXT NOT NULL, `timesPerDay` INTEGER NOT NULL, `frequency` TEXT NOT NULL, `scheduledTimes` TEXT NOT NULL, `imageUri` TEXT, `currentStock` REAL, `refillThreshold` REAL, `autoDeductOnTake` INTEGER NOT NULL, `notes` TEXT, `pillShape` TEXT NOT NULL, `pillColor` TEXT NOT NULL, `startDate` INTEGER, `endDate` INTEGER, `durationDays` INTEGER, `isArchived` INTEGER NOT NULL, `customDosages` TEXT, `reminderType` TEXT, PRIMARY KEY(`medicineId`), FOREIGN KEY(`userId`) REFERENCES `users`(`userId`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("INSERT INTO `medicines_new` (`medicineId`, `userId`, `medicationName`, `dosage`, `dosageUnit`, `timesPerDay`, `frequency`, `scheduledTimes`, `imageUri`, `currentStock`, `refillThreshold`, `autoDeductOnTake`, `notes`, `pillShape`, `pillColor`, `startDate`, `endDate`, `durationDays`, `isArchived`, `customDosages`, `reminderType`) SELECT `medicineId`, `userId`, `medicationName`, `dosage`, `dosageUnit`, `timesPerDay`, `frequency`, `scheduledTimes`, `imageUri`, `currentStock`, `refillThreshold`, `autoDeductOnTake`, `notes`, `pillShape`, `pillColor`, `startDate`, `endDate`, `durationDays`, `isArchived`, `customDosages`, `reminderType` FROM `medicines`")
                db.execSQL("DROP TABLE `medicines`")
                db.execSQL("ALTER TABLE `medicines_new` RENAME TO `medicines`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_medicines_userId` ON `medicines` (`userId`)")
                db.execSQL("PRAGMA foreign_keys = ON")
            }
        }

        // Guard: Migration 22->23 adds slotRollupEnabled column to users with default 0 (disabled) to ensure dose visibility and patient safety (#138)
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN slotRollupEnabled INTEGER NOT NULL DEFAULT 0")
            }
        }

        // Guard: Migration 23->24 adds phases column to medicines for non-overlapping multi-phase regimens (#132)
        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE medicines ADD COLUMN phases TEXT DEFAULT NULL")
            }
        }

        // Guard: Migration 24->25 adds allowDoseAdjustment column to users with default 0 (disabled) (#132)
        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN allowDoseAdjustment INTEGER NOT NULL DEFAULT 0")
            }
        }

        // Guard: Migration 25->26 adds profile avatar columns (#185) and notification icon style (#184) to users
        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN avatarIcon TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE users ADD COLUMN avatarColor TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE users ADD COLUMN notificationIconStyle TEXT NOT NULL DEFAULT 'DEFAULT'")
            }
        }

        // Guard: Migration 26->27 adds optional medicationForm label column to medicines (#189)
        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE medicines ADD COLUMN medicationForm TEXT DEFAULT NULL")
            }
        }

        // Guard: Migration 27->28 adds profile weekendDays preference and per-medicine weekendScheduledTimes overrides (#191)
        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN weekendDays TEXT NOT NULL DEFAULT 'SYSTEM'")
                db.execSQL("ALTER TABLE medicines ADD COLUMN weekendScheduledTimes TEXT DEFAULT NULL")
            }
        }

        // Guard: Migration 28->29 adds shared_stocks pool table and nullable sharedStockId FK (SET NULL) on medicines (#161)
        // Guard: Explicitly disable foreign keys before rebuilding medicines table so schedule_entries are preserved
        val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `shared_stocks` (" +
                        "`sharedStockId` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`medicationName` TEXT NOT NULL, " +
                        "`normalizedMedicationName` TEXT NOT NULL, " +
                        "`createdByUserId` TEXT, " +
                        "`createdByName` TEXT NOT NULL, " +
                        "`currentStock` REAL, " +
                        "`refillThreshold` REAL, " +
                        "`createdAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`sharedStockId`)" +
                        ")"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_shared_stocks_normalizedMedicationName` ON `shared_stocks` (`normalizedMedicationName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_shared_stocks_createdByUserId` ON `shared_stocks` (`createdByUserId`)")

                db.execSQL("PRAGMA foreign_keys = OFF")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `medicines_new` (" +
                        "`medicineId` TEXT NOT NULL, `userId` TEXT NOT NULL, `medicationName` TEXT NOT NULL, " +
                        "`dosage` REAL NOT NULL, `dosageUnit` TEXT NOT NULL, `timesPerDay` INTEGER NOT NULL, " +
                        "`frequency` TEXT NOT NULL, `scheduledTimes` TEXT NOT NULL, `imageUri` TEXT, " +
                        "`currentStock` REAL, `refillThreshold` REAL, `autoDeductOnTake` INTEGER NOT NULL, " +
                        "`notes` TEXT, `pillShape` TEXT NOT NULL, `pillColor` TEXT NOT NULL, " +
                        "`startDate` INTEGER, `endDate` INTEGER, `durationDays` INTEGER, " +
                        "`isArchived` INTEGER NOT NULL, `customDosages` TEXT, `reminderType` TEXT, " +
                        "`phases` TEXT, `medicationForm` TEXT, `weekendScheduledTimes` TEXT, `sharedStockId` TEXT, " +
                        "PRIMARY KEY(`medicineId`), " +
                        "FOREIGN KEY(`userId`) REFERENCES `users`(`userId`) ON UPDATE NO ACTION ON DELETE CASCADE, " +
                        "FOREIGN KEY(`sharedStockId`) REFERENCES `shared_stocks`(`sharedStockId`) ON UPDATE NO ACTION ON DELETE SET NULL" +
                        ")"
                )
                db.execSQL(
                    "INSERT INTO `medicines_new` (" +
                        "`medicineId`, `userId`, `medicationName`, `dosage`, `dosageUnit`, `timesPerDay`, " +
                        "`frequency`, `scheduledTimes`, `imageUri`, `currentStock`, `refillThreshold`, `autoDeductOnTake`, " +
                        "`notes`, `pillShape`, `pillColor`, `startDate`, `endDate`, `durationDays`, " +
                        "`isArchived`, `customDosages`, `reminderType`, `phases`, `medicationForm`, `weekendScheduledTimes`, `sharedStockId`" +
                        ") SELECT " +
                        "`medicineId`, `userId`, `medicationName`, `dosage`, `dosageUnit`, `timesPerDay`, " +
                        "`frequency`, `scheduledTimes`, `imageUri`, `currentStock`, `refillThreshold`, `autoDeductOnTake`, " +
                        "`notes`, `pillShape`, `pillColor`, `startDate`, `endDate`, `durationDays`, " +
                        "`isArchived`, `customDosages`, `reminderType`, `phases`, `medicationForm`, `weekendScheduledTimes`, NULL " +
                        "FROM `medicines`"
                )
                db.execSQL("DROP TABLE `medicines`")
                db.execSQL("ALTER TABLE `medicines_new` RENAME TO `medicines`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_medicines_userId` ON `medicines` (`userId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_medicines_sharedStockId` ON `medicines` (`sharedStockId`)")
                db.execSQL("PRAGMA foreign_keys = ON")
            }
        }

        // Guard: Single authoritative migration list shared by DosezyDatabase.getInstance and cross-version migration tests
        internal val ALL_MIGRATIONS: Array<Migration> = arrayOf(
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
            MIGRATION_28_29
        )

        // Guard: Visible for testing to inject in-memory database instance into broadcast receivers and static managers
        @androidx.annotation.VisibleForTesting
        fun setInstance(db: DosezyDatabase?) {
            INSTANCE = db
        }

        fun getInstance(context: Context): DosezyDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    DosezyDatabase::class.java,
                    "dosezy_database"
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .addCallback(object : RoomDatabase.Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            db.execSQL("PRAGMA foreign_keys = ON;")
                        }
                    })
                    // Guard: Only permit destructive migration on app version downgrades; prevent silent patient data wipe on forward upgrades (#ISO13485, #PatientSafety)
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
