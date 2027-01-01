package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File

@Database(
    entities = [Document::class, MediaTaskHistory::class, DubCueState::class],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun mediaTaskHistoryDao(): MediaTaskHistoryDao
    abstract fun dubCueStateDao(): DubCueStateDao

    companion object {
        /**
         * v1 -> v2: adds the media_tasks_history table.
         * Older 1.x installs may also be missing columns that were later added to
         * the documents table, so each defensive ALTER is best-effort and safe to
         * run twice. Nothing is destructively wiped on upgrade any more.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `media_tasks_history` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`taskType` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`filePath` TEXT, " +
                        "`fileUri` TEXT, " +
                        "`targetLanguage` TEXT NOT NULL, " +
                        "`srtContent` TEXT NOT NULL, " +
                        "`subtitleCount` INTEGER NOT NULL, " +
                        "`currentChunk` INTEGER NOT NULL, " +
                        "`totalChunks` INTEGER NOT NULL, " +
                        "`status` TEXT NOT NULL, " +
                        "`savedOutputPath` TEXT, " +
                        "`durationMs` INTEGER NOT NULL, " +
                        "`fileSizeBytes` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL)"
                )
                // Best-effort column backfill for very old 1.x databases.
                tryAddColumn(db, "documents", "speed", "REAL NOT NULL DEFAULT 1.0")
                tryAddColumn(db, "documents", "pitch", "REAL NOT NULL DEFAULT 1.0")
                tryAddColumn(db, "documents", "language", "TEXT NOT NULL DEFAULT 'bn'")
                tryAddColumn(db, "documents", "lastModified", "INTEGER NOT NULL DEFAULT 0")
            }

            private fun tryAddColumn(db: SupportSQLiteDatabase, table: String, column: String, decl: String) {
                var exists = false
                try {
                    db.query("PRAGMA table_info(`$table`)").use { cursor ->
                        val nameIdx = cursor.getColumnIndexOrThrow("name")
                        while (cursor.moveToNext()) {
                            if (cursor.getString(nameIdx).equals(column, ignoreCase = true)) {
                                exists = true
                                break
                            }
                        }
                    }
                } catch (_: Exception) {
                    return
                }
                if (!exists) {
                    try {
                        db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $decl")
                    } catch (_: Exception) {
                        // Column appeared concurrently or table shape differs; keep going.
                    }
                }
            }
        }

        /**
         * v2 -> v3: adds the dub_cue_states table (locked subtitle blocks and
         * pinned block voices for Dubber V2). Pure addition, no data loss.
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // No DEFAULT clauses here: the entity declares no
                // @ColumnInfo(defaultValue), so Room's generated schema has
                // no column defaults. Adding DEFAULT 0 made the migrated
                // schema differ from the generated one and Room refused to
                // open the database (crash on launch for upgraders).
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dub_cue_states` (" +
                        "`stateKey` TEXT NOT NULL PRIMARY KEY, " +
                        "`videoKey` TEXT NOT NULL, " +
                        "`cueIndex` INTEGER NOT NULL, " +
                        "`locked` INTEGER NOT NULL, " +
                        "`textOverride` TEXT, " +
                        "`voiceName` TEXT, " +
                        "`voicePinned` INTEGER NOT NULL)"
                )
            }
        }

        /**
         * v3 -> v4: rebuild every table with exactly the entity-generated
         * schema (and copy the rows over). This repairs databases created
         * by the old v2->v3 migration (with DEFAULT 0 columns Room does
         * not expect) and documents tables whose columns were added by
         * ALTER TABLE ... DEFAULT in v1->v2 — both made Room's integrity
         * check fail and the app crash as soon as the database was opened.
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dub_cue_states_new` (" +
                        "`stateKey` TEXT NOT NULL, `videoKey` TEXT NOT NULL, " +
                        "`cueIndex` INTEGER NOT NULL, `locked` INTEGER NOT NULL, " +
                        "`textOverride` TEXT, `voiceName` TEXT, " +
                        "`voicePinned` INTEGER NOT NULL, PRIMARY KEY(`stateKey`))"
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO `dub_cue_states_new` " +
                        "(`stateKey`, `videoKey`, `cueIndex`, `locked`, `textOverride`, `voiceName`, `voicePinned`) " +
                        "SELECT `stateKey`, `videoKey`, `cueIndex`, `locked`, `textOverride`, `voiceName`, `voicePinned` " +
                        "FROM `dub_cue_states`"
                )
                db.execSQL("DROP TABLE IF EXISTS `dub_cue_states`")
                db.execSQL("ALTER TABLE `dub_cue_states_new` RENAME TO `dub_cue_states`")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `documents_new` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`title` TEXT NOT NULL, `content` TEXT NOT NULL, " +
                        "`speed` REAL NOT NULL, `pitch` REAL NOT NULL, " +
                        "`language` TEXT NOT NULL, `lastModified` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO `documents_new` " +
                        "(`id`, `title`, `content`, `speed`, `pitch`, `language`, `lastModified`) " +
                        "SELECT `id`, `title`, `content`, `speed`, `pitch`, `language`, `lastModified` " +
                        "FROM `documents`"
                )
                db.execSQL("DROP TABLE IF EXISTS `documents`")
                db.execSQL("ALTER TABLE `documents_new` RENAME TO `documents`")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `media_tasks_history_new` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`taskType` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                        "`filePath` TEXT, `fileUri` TEXT, " +
                        "`targetLanguage` TEXT NOT NULL, `srtContent` TEXT NOT NULL, " +
                        "`subtitleCount` INTEGER NOT NULL, `currentChunk` INTEGER NOT NULL, " +
                        "`totalChunks` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
                        "`savedOutputPath` TEXT, `durationMs` INTEGER NOT NULL, " +
                        "`fileSizeBytes` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO `media_tasks_history_new` " +
                        "(`id`, `taskType`, `title`, `filePath`, `fileUri`, `targetLanguage`, `srtContent`, " +
                        "`subtitleCount`, `currentChunk`, `totalChunks`, `status`, `savedOutputPath`, " +
                        "`durationMs`, `fileSizeBytes`, `createdAt`, `updatedAt`) " +
                        "SELECT `id`, `taskType`, `title`, `filePath`, `fileUri`, `targetLanguage`, `srtContent`, " +
                        "`subtitleCount`, `currentChunk`, `totalChunks`, `status`, `savedOutputPath`, " +
                        "`durationMs`, `fileSizeBytes`, `createdAt`, `updatedAt` " +
                        "FROM `media_tasks_history`"
                )
                db.execSQL("DROP TABLE IF EXISTS `media_tasks_history`")
                db.execSQL("ALTER TABLE `media_tasks_history_new` RENAME TO `media_tasks_history`")
            }
        }

        const val DATABASE_NAME = "balaspeak_database"

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    // Only downgrades may wipe data. Upgrades must migrate and keep user history.
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .build()
                INSTANCE = instance
                instance
            }
        }

        /**
         * Last-resort startup guard (call from a background thread): try to
         * actually open and query the database. If it cannot be opened at
         * all — e.g. its schema/version came from a different build and
         * Room's integrity check rejects it — delete the database files so
         * the next open recreates a clean one. Without this, such installs
         * crash on every launch forever; with it they lose local history
         * once and then open normally.
         */
        fun ensureHealthy(context: Context) {
            try {
                val db = getDatabase(context)
                db.openHelper.writableDatabase
                    .query("SELECT COUNT(*) FROM `media_tasks_history`")
                    .use { it.moveToFirst() }
            } catch (t: Throwable) {
                try { INSTANCE?.close() } catch (_: Throwable) { }
                synchronized(this) { INSTANCE = null }
                try {
                    val appContext = context.applicationContext
                    val dbFile = appContext.getDatabasePath(DATABASE_NAME)
                    appContext.deleteDatabase(DATABASE_NAME)
                    for (suffix in listOf("-wal", "-shm", "-journal")) {
                        try { File(dbFile.path + suffix).delete() } catch (_: Throwable) { }
                    }
                } catch (_: Throwable) { }
            }
        }
    }
}
