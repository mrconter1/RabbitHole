package com.rabbithole.app.data

import com.rabbithole.app.data.local.ArticleDao
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventDao
import com.rabbithole.app.data.local.GraphDao
import com.rabbithole.app.data.local.GraphEdgeEntity
import com.rabbithole.app.data.local.NodePositionDao
import com.rabbithole.app.data.local.NodePositionEntity
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.data.local.SessionDao
import com.rabbithole.app.domain.ArticleSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * Persistence facade for read history, sessions and the exploration graph.
 * Keeps articles, sessions and edges consistent as the user reads and navigates.
 */
class ReadingRepository(
    private val articleDao: ArticleDao,
    private val sessionDao: SessionDao,
    private val graphDao: GraphDao,
    private val positionDao: NodePositionDao,
    private val eventDao: EventDao,
) {
    fun estimatedReadMs(wordCount: Int, avgWpm: Int): Long =
        if (avgWpm <= 0) 0L else (wordCount.toLong() * 60_000L) / avgWpm

    /** Records that an article was opened, creating or updating its row. */
    suspend fun recordOpen(
        summary: ArticleSummary,
        wordCount: Int,
        avgWpm: Int,
        now: Long,
    ) {
        val existing = articleDao.getById(summary.id)
        val estimate = estimatedReadMs(wordCount, avgWpm)
        val entity = if (existing == null) {
            ArticleEntity(
                id = summary.id,
                lang = summary.lang,
                title = summary.title,
                displayTitle = summary.displayTitle,
                description = summary.description,
                thumbnailUrl = summary.thumbnailUrl,
                wordCount = wordCount,
                estimatedReadMs = estimate,
                firstReadAt = now,
                lastReadAt = now,
                totalEngagedMs = 0,
                openCount = 1,
            )
        } else {
            existing.copy(
                displayTitle = summary.displayTitle,
                description = summary.description ?: existing.description,
                thumbnailUrl = summary.thumbnailUrl ?: existing.thumbnailUrl,
                wordCount = if (wordCount > 0) wordCount else existing.wordCount,
                estimatedReadMs = if (wordCount > 0) estimate else existing.estimatedReadMs,
                lastReadAt = now,
                openCount = existing.openCount + 1,
            )
        }
        articleDao.upsert(entity)
    }

    /** Adds a directed navigation edge between two articles. */
    suspend fun recordNavigation(fromId: String, toId: String, now: Long) {
        if (fromId == toId) return
        graphDao.insertEdge(GraphEdgeEntity(fromId, toId, now))
    }

    /** Persists a completed reading session and folds its time into the article total. */
    suspend fun recordSession(articleId: String, startedAt: Long, endedAt: Long, engagedMs: Long) {
        if (engagedMs <= 0) return
        sessionDao.insert(
            ReadingSessionEntity(
                articleId = articleId,
                startedAt = startedAt,
                endedAt = endedAt,
                engagedMs = engagedMs,
            )
        )
        articleDao.addEngaged(articleId, engagedMs)
    }

    suspend fun getArticle(id: String): ArticleEntity? = articleDao.getById(id)
    fun observeArticle(id: String): Flow<ArticleEntity?> = articleDao.observeById(id)
    fun observeRecent(limit: Int): Flow<List<ArticleEntity>> = articleDao.observeRecent(limit)
    fun observeAllArticles(): Flow<List<ArticleEntity>> = articleDao.observeAll()
    suspend fun allArticles(): List<ArticleEntity> = articleDao.observeAll().first()
    fun observeSessionsFor(id: String): Flow<List<ReadingSessionEntity>> =
        sessionDao.observeForArticle(id)
    suspend fun allSessions(): List<ReadingSessionEntity> = sessionDao.observeAll().first()
    fun observeAllSessions(): Flow<List<ReadingSessionEntity>> = sessionDao.observeAll()
    fun observeEdges(): Flow<List<GraphEdgeEntity>> = graphDao.observeEdges()
    fun observeArticleCount(): Flow<Int> = articleDao.observeCount()
    fun observeTotalEngagedMs(): Flow<Long> = articleDao.observeTotalEngagedMs()
    fun observeTotalWords(): Flow<Long> = articleDao.observeTotalWords()

    /**
     * Repairs display titles saved before entities were decoded ("Goldbach&#039;s
     * conjecture"). Idempotent; only rows that still contain an entity are touched.
     */
    suspend fun decodeStoredTitles(decode: (String) -> String): Int {
        var fixed = 0
        allArticles().filter { Regex("&#?[A-Za-z0-9]+;").containsMatchIn(it.displayTitle) }.forEach { a ->
            val clean = decode(a.displayTitle)
            if (clean != a.displayTitle) { articleDao.updateDisplayTitle(a.id, clean); fixed++ }
        }
        return fixed
    }

    suspend fun saveScrollProgress(articleId: String, progress: Float) =
        articleDao.updateScrollProgress(articleId, progress.coerceIn(0f, 1f))

    suspend fun raiseFurthest(articleId: String, progress: Float) =
        articleDao.raiseFurthest(articleId, progress.coerceIn(0f, 1f))

    suspend fun updateLength(articleId: String, words: Int, avgWpm: Int) =
        articleDao.updateLength(articleId, words, estimatedReadMs(words, avgWpm))

    suspend fun getNodePositions(): List<NodePositionEntity> = positionDao.getAll()
    suspend fun saveNodePositions(positions: List<NodePositionEntity>) =
        positionDao.upsertAll(positions)

    /** Wipes all reading data: history, sessions, the graph, its layout and the event log. Irreversible. */
    suspend fun resetAll() {
        eventDao.deleteAll()
        sessionDao.deleteAll()
        graphDao.deleteAll()
        positionDao.deleteAll()
        articleDao.deleteAll()
    }
}
