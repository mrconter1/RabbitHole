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
}

@Dao
interface SessionDao {
    @Insert
    suspend fun insert(session: ReadingSessionEntity): Long

    @Query("SELECT * FROM reading_sessions WHERE articleId = :articleId ORDER BY startedAt DESC")
    fun observeForArticle(articleId: String): Flow<List<ReadingSessionEntity>>

    @Query("SELECT * FROM reading_sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<ReadingSessionEntity>>
}

@Dao
interface GraphDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEdge(edge: GraphEdgeEntity)

    @Query("SELECT * FROM graph_edges")
    fun observeEdges(): Flow<List<GraphEdgeEntity>>
}
