package com.rabbithole.app.data.recs

import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.ReadingSessionEntity

val RATINGS = listOf("worth" to "Worth it", "so-so" to "So-so", "not" to "Not really")
val STOP_REASONS = listOf(
    "finished" to "Finished it", "enough" to "Got what I wanted", "lost interest" to "Lost interest",
    "too long" to "Too long", "interrupted" to "Interrupted",
)

object Rating {
    /** Reading at least this long in the last visit is worth a question. */
    const val MIN_MS = HIT_MS

    /**
     * The article to ask about: the last one opened, if that visit was a real read, it was
     * within a day, and it has not been answered (or skipped) since. Never an older one, so
     * questions cannot pile up.
     */
    fun due(articles: List<ArticleEntity>, sessions: List<ReadingSessionEntity>, ratings: List<EventEntity>, now: Long): ArticleEntity? {
        val a = articles.maxByOrNull { it.lastReadAt } ?: return null
        if (now - a.lastReadAt > DAY_MS) return null
        if (ratings.any { it.articleId == a.id && it.at >= a.lastReadAt }) return null
        // The clock starts a little before the page has loaded and the open is recorded.
        val visit = sessions.filter { it.articleId == a.id && it.endedAt >= a.lastReadAt }.sumOf { it.engagedMs }
        return a.takeIf { visit >= MIN_MS }
    }
}
