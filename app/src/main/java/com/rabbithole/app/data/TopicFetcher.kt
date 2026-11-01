package com.rabbithole.app.data

import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.remote.WikipediaRepository
import com.rabbithole.app.feature.graph.encodeWikiTopics
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fetches Wikipedia's topic labels for every read article that has none yet and stores
 * the raw scores as [EventType.WIKI_TOPICS] events. Raw scores (not our category) are
 * kept so the category mapping can change later without refetching. Stops quietly when
 * offline; the next run picks up where it left off.
 */
class TopicFetcher(
    private val eventLog: EventLog,
    private val readingRepo: ReadingRepository,
    private val wiki: WikipediaRepository,
) {
    private val mutex = Mutex()

    suspend fun fetchMissing(): Int = mutex.withLock {
        val have = eventLog.all()
            .filter { it.type == EventType.WIKI_TOPICS && it.articleId != null }
            .map { it.articleId!!.replace('_', ' ') }
            .toSet()
        val missing = readingRepo.allArticles().filter { it.id.replace('_', ' ') !in have }
        var fetched = 0
        for (a in missing) {
            val scores = runCatching { wiki.topics(a.lang, a.title) }.getOrNull() ?: break
            eventLog.append(EventType.WIKI_TOPICS, articleId = a.id, text = encodeWikiTopics(scores))
            fetched++
            delay(150) // be gentle with the shared Wikimedia API
        }
        fetched
    }
}
