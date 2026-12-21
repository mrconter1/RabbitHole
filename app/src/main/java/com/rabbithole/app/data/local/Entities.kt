package com.rabbithole.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One row per unique Wikipedia article the user has opened.
 * [id] is the stable key "lang:title".
 */
@Entity(tableName = "articles")
data class ArticleEntity(
    @PrimaryKey val id: String,
    val lang: String,
    val title: String,
    val displayTitle: String,
    val description: String?,
    val thumbnailUrl: String?,
    val wordCount: Int,
    val estimatedReadMs: Long,
    val firstReadAt: Long,
    val lastReadAt: Long,
    val totalEngagedMs: Long,
    val openCount: Int,
    /** Last reading position as a fraction of the scrollable article height (0..1). */
    val scrollProgress: Float = 0f,
    /** Furthest position the reader stayed at (0..1); never goes back when they scroll up. */
    val furthestProgress: Float = 0f,
)

/** A single continuous reading session on one article. */
@Entity(
    tableName = "reading_sessions",
    indices = [Index("articleId")],
)
data class ReadingSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val articleId: String,
    val startedAt: Long,
    val endedAt: Long,
    val engagedMs: Long,
)

/** Persisted graph layout position for one article's node (world units). */
@Entity(tableName = "node_positions")
data class NodePositionEntity(
    @PrimaryKey val articleId: String,
    val x: Float,
    val y: Float,
)

/** A directed edge: user navigated from [fromArticleId] to [toArticleId] via a link. */
@Entity(
    tableName = "graph_edges",
    primaryKeys = ["fromArticleId", "toArticleId"],
    indices = [Index("fromArticleId"), Index("toArticleId")],
)
data class GraphEdgeEntity(
    val fromArticleId: String,
    val toArticleId: String,
    val createdAt: Long,
)
