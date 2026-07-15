package com.rabbithole.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ArticleEntity::class, ReadingSessionEntity::class, GraphEdgeEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class RabbitDatabase : RoomDatabase() {
    abstract fun articleDao(): ArticleDao
    abstract fun sessionDao(): SessionDao
    abstract fun graphDao(): GraphDao

    companion object {
        @Volatile
        private var INSTANCE: RabbitDatabase? = null

        fun get(context: Context): RabbitDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RabbitDatabase::class.java,
                    "rabbithole.db",
                ).build().also { INSTANCE = it }
            }
    }
}
