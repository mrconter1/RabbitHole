package com.rabbithole.app.data

import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.remote.WikipediaRepository
import com.rabbithole.app.feature.graph.encodeWikiTopics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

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
        val have = eventLog.of(EventType.WIKIDATA_CLASSES)
            .filter { it.articleId != null }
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
        val have = eventLog.of(EventType.WIKI_TOPICS)
            .filter { it.articleId != null }
            .map { it.articleId!!.replace('_', ' ') }
            .toSet()
        val missing = readingRepo.allArticles().filter { it.id.replace('_', ' ') !in have }
        var fetched = 0
        for (a in missing) {
            // One article Wikipedia cannot label must not hold up the rest.
            val scores = try {
                wiki.topics(a.lang, a.title)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                if (e.code() == 429) break else continue
            } catch (e: Exception) {
                break // offline: next run
            }
            eventLog.append(EventType.WIKI_TOPICS, articleId = a.id, text = encodeWikiTopics(scores))
            fetched++
            delay(150) // be gentle with the shared Wikimedia API
        }
        fetched
    }
}
