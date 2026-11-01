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

    /**
     * Wikidata "instance of" labels for every article that has none yet, stored raw as
     * [EventType.WIKIDATA_CLASSES] events; the kind (person, event, place...) is derived
     * from them at read time, so the rules can change without refetching.
     */
    suspend fun fetchMissingClasses(): Int = mutex.withLock {
        val have = eventLog.all()
            .filter { it.type == EventType.WIKIDATA_CLASSES && it.articleId != null }
            .map { it.articleId!!.replace('_', ' ') }
            .toSet()
        val missing = readingRepo.allArticles().filter { it.id.replace('_', ' ') !in have }
        var fetched = 0
        missing.groupBy { it.lang }.forEach { (lang, list) ->
            val classes = runCatching { wiki.wikidataClasses(lang, list.map { it.title }) }.getOrNull()
                ?: return@forEach // offline: next run
            list.forEach { a ->
                eventLog.append(EventType.WIKIDATA_CLASSES, articleId = a.id, text = classes[a.title].orEmpty().joinToString("|"))
                fetched++
            }
        }
        fetched
    }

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
