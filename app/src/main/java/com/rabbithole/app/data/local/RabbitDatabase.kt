package com.rabbithole.app.data.local

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ArticleEntity::class,
        ReadingSessionEntity::class,
        GraphEdgeEntity::class,
        NodePositionEntity::class,
        EventEntity::class,
    ],
    version = 6,
    exportSchema = false,
)
abstract class RabbitDatabase : RoomDatabase() {
    abstract fun articleDao(): ArticleDao
    abstract fun sessionDao(): SessionDao
    abstract fun graphDao(): GraphDao
    abstract fun nodePositionDao(): NodePositionDao
    abstract fun eventDao(): EventDao

    companion object {
        /** v2: persisted graph layout positions. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `node_positions` (" +
                        "`articleId` TEXT NOT NULL, " +
                        "`x` REAL NOT NULL, " +
                        "`y` REAL NOT NULL, " +
                        "PRIMARY KEY(`articleId`))"
                )
            }
        }

        /** v3: remember reading position per article. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `articles` ADD COLUMN `scrollProgress` REAL NOT NULL DEFAULT 0"
                )
            }
        }

        /**
         * v4: append-only event log. Existing history is backfilled as legacy events so
         * the log covers everything since install; legacy edges cannot tell a link tap
         * from a search jump, so they keep their own type.
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `events` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`at` INTEGER NOT NULL, " +
                        "`type` TEXT NOT NULL, " +
                        "`articleId` TEXT, " +
                        "`visitId` TEXT, " +
                        "`fromArticleId` TEXT, " +
                        "`via` TEXT, " +
                        "`text` TEXT, " +
                        "`value` REAL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_events_at` ON `events` (`at`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_events_articleId` ON `events` (`articleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_events_visitId` ON `events` (`visitId`)")
                db.execSQL(
                    "INSERT INTO `events` (`at`, `type`, `articleId`, `text`, `value`) " +
                        "SELECT `startedAt`, '${EventType.LEGACY_SESSION}', `articleId`, " +
                        "CAST(`endedAt` AS TEXT), `engagedMs` FROM `reading_sessions`"
                )
                db.execSQL(
                    "INSERT INTO `events` (`at`, `type`, `articleId`, `fromArticleId`, `via`) " +
                        "SELECT `createdAt`, '${EventType.LEGACY_EDGE}', `toArticleId`, " +
                        "`fromArticleId`, '${Via.UNKNOWN}' FROM `graph_edges`"
                )
            }
        }

        /**
         * v5: no schema change; repairs time counted while the app was in the background.
         * A touch right after leaving restarted the reading clock and the frozen app could
         * not stop it (Vukovar massacre 331 min, Aurelian 154 min, see ReadingClock). The
         * lifecycle pause always ends a real stretch before the app's background event, so a
         * session with a background event inside it ran on in the background: it now ends
         * there, and the article total loses the same amount. The event log is left as it was.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TEMP TABLE `session_fix` AS SELECT s.`id` AS id, s.`articleId` AS articleId, " +
                        "MIN(e.`at`) AS newEnd, s.`startedAt` AS startedAt, s.`engagedMs` AS engagedMs " +
                        "FROM `reading_sessions` s JOIN `events` e ON e.`type` = '${EventType.APP_BACKGROUND}' " +
                        "AND e.`at` > s.`startedAt` AND e.`at` < s.`endedAt` GROUP BY s.`id`"
                )
                db.execSQL(
                    "UPDATE `articles` SET `totalEngagedMs` = MAX(0, `totalEngagedMs` - (" +
                        "SELECT SUM(f.engagedMs - MIN(f.engagedMs, f.newEnd - f.startedAt)) FROM `session_fix` f " +
                        "WHERE f.articleId = `articles`.`id`)) WHERE `id` IN (SELECT articleId FROM `session_fix`)"
                )
                db.execSQL(
                    "UPDATE `reading_sessions` SET " +
                        "`engagedMs` = MIN(`engagedMs`, (SELECT f.newEnd - f.startedAt FROM `session_fix` f WHERE f.id = `reading_sessions`.`id`)), " +
                        "`endedAt` = (SELECT f.newEnd FROM `session_fix` f WHERE f.id = `reading_sessions`.`id`) " +
                        "WHERE `id` IN (SELECT id FROM `session_fix`)"
                )
                db.execSQL("DROP TABLE `session_fix`")
            }
        }

        /**
         * v6: the furthest point reached, kept apart from the last position, which goes
         * back to zero when the reader scrolls up before leaving. Filled from the scroll log.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `articles` ADD COLUMN `furthestProgress` REAL NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE `articles` SET `furthestProgress` = MAX(`scrollProgress`, COALESCE((" +
                        "SELECT MAX(e.`value`) FROM `events` e WHERE e.`type` = '${EventType.SCROLL}' " +
                        "AND e.`articleId` = `articles`.`id`), 0))"
                )
            }
        }

        @Volatile
        private var INSTANCE: RabbitDatabase? = null

        fun get(context: Context): RabbitDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RabbitDatabase::class.java,
                    "rabbithole.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .build()
                    .also { INSTANCE = it }
            }

        /** Each test starts with an empty app folder, so it needs a fresh connection too. */
        @VisibleForTesting
        fun reset() { INSTANCE?.close(); INSTANCE = null }
    }
}
