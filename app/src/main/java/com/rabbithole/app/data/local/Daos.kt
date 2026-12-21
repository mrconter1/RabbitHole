package com.rabbithole.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ArticleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(article: ArticleEntity)

    @Query("SELECT * FROM articles WHERE id = :id")
    suspend fun getById(id: String): ArticleEntity?

    @Query("SELECT * FROM articles WHERE id = :id")
    fun observeById(id: String): Flow<ArticleEntity?>

    @Query("SELECT * FROM articles ORDER BY lastReadAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles ORDER BY lastReadAt DESC")
    fun observeAll(): Flow<List<ArticleEntity>>

    @Query("SELECT COUNT(*) FROM articles")
    fun observeCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(totalEngagedMs), 0) FROM articles")
    fun observeTotalEngagedMs(): Flow<Long>

    @Query("SELECT COALESCE(SUM(wordCount), 0) FROM articles")
    fun observeTotalWords(): Flow<Long>

    @Query("UPDATE articles SET displayTitle = :displayTitle WHERE id = :id")
    suspend fun updateDisplayTitle(id: String, displayTitle: String)

    @Query("UPDATE articles SET scrollProgress = :progress WHERE id = :id")
    suspend fun updateScrollProgress(id: String, progress: Float)

    @Query("UPDATE articles SET furthestProgress = MAX(furthestProgress, :progress) WHERE id = :id")
    suspend fun raiseFurthest(id: String, progress: Float)

    /** In one statement, so it cannot write back an older position saved at the same moment. */
    @Query("UPDATE articles SET totalEngagedMs = totalEngagedMs + :ms WHERE id = :id")
    suspend fun addEngaged(id: String, ms: Long)

    @Query("UPDATE articles SET wordCount = :words, estimatedReadMs = :estimateMs WHERE id = :id")
    suspend fun updateLength(id: String, words: Int, estimateMs: Long)

    @Query("DELETE FROM articles")
    suspend fun deleteAll()
}

@Dao
interface SessionDao {
    @Insert
    suspend fun insert(session: ReadingSessionEntity): Long

    @Query("SELECT * FROM reading_sessions WHERE articleId = :articleId ORDER BY startedAt DESC")
    fun observeForArticle(articleId: String): Flow<List<ReadingSessionEntity>>

    @Query("SELECT * FROM reading_sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<ReadingSessionEntity>>

    @Query("DELETE FROM reading_sessions")
    suspend fun deleteAll()
}

@Dao
interface GraphDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEdge(edge: GraphEdgeEntity)

    @Query("SELECT * FROM graph_edges")
    fun observeEdges(): Flow<List<GraphEdgeEntity>>

    @Query("DELETE FROM graph_edges")
    suspend fun deleteAll()
}

@Dao
interface EventDao {
    @Insert
    suspend fun insert(event: EventEntity): Long

    @Query("SELECT * FROM events ORDER BY at, id")
    suspend fun getAll(): List<EventEntity>

    @Query("SELECT * FROM events ORDER BY at, id")
    fun observeAll(): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE type IN (:types) ORDER BY at, id")
    fun observeTypes(types: List<String>): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE type IN (:types) ORDER BY at, id")
    suspend fun getTypes(types: List<String>): List<EventEntity>

    @Query("DELETE FROM events")
    suspend fun deleteAll()
}

@Dao
interface NodePositionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(positions: List<NodePositionEntity>)

    @Query("SELECT * FROM node_positions")
    suspend fun getAll(): List<NodePositionEntity>

    @Query("DELETE FROM node_positions")
    suspend fun deleteAll()
}
