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
    ],
    version = 3,
    exportSchema = false,
)
abstract class RabbitDatabase : RoomDatabase() {
    abstract fun articleDao(): ArticleDao
    abstract fun sessionDao(): SessionDao
    abstract fun graphDao(): GraphDao
    abstract fun nodePositionDao(): NodePositionDao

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

        @Volatile
        private var INSTANCE: RabbitDatabase? = null

        fun get(context: Context): RabbitDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RabbitDatabase::class.java,
                    "rabbithole.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
