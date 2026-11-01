package com.rabbithole.app.data.local

import android.content.Context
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
    version = 4,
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

        @Volatile
        private var INSTANCE: RabbitDatabase? = null

        fun get(context: Context): RabbitDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RabbitDatabase::class.java,
                    "rabbithole.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
