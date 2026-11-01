package com.rabbithole.app.data

import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.remote.WikipediaRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One-off repair of pre-event-log history. Old navigation was stored as plain "A -> B"
 * pairs, whether the user tapped a link or searched while reading A. This asks
 * Wikipedia whether A actually links to B (directly or through a redirect) and records
 * the verdict as a [EventType.LEGACY_EDGE_KIND] event. Unchecked edges are retried on a
 * later run, e.g. when the phone was offline.
 */
class LegacyEdgeClassifier(
    private val eventLog: EventLog,
    private val wiki: WikipediaRepository,
) {
    private val mutex = Mutex()

    /** Verdicts recorded so far, keyed by (fromArticleId, articleId) as stored in the legacy edge. */
    fun verdicts(events: List<EventEntity>): Map<Pair<String, String>, Boolean> =
        events.filter { it.type == EventType.LEGACY_EDGE_KIND && it.fromArticleId != null && it.articleId != null }
            .associate { (it.fromArticleId!! to it.articleId!!) to (it.text == "link") }

    /** Checks every legacy edge without a verdict. Returns how many were classified. */
    suspend fun classifyPending(): Int = mutex.withLock {
        val events = eventLog.all()
        val done = verdicts(events).keys
        val pending = events
            .filter { it.type == EventType.LEGACY_EDGE && it.fromArticleId != null && it.articleId != null }
            .map { it.fromArticleId!! to it.articleId!! }
            .filter { it !in done }
            .distinct()
        if (pending.isEmpty()) return 0

        var classified = 0
        pending.groupBy { it.first.substringBefore(':') }.forEach { (lang, edges) ->
            fun title(id: String) = id.substringAfter(':')
            val linked = runCatching {
                wiki.linksBetween(lang, edges.map { title(it.first) }, edges.map { title(it.second) })
            }.getOrNull() ?: return@forEach // offline: try again next time
            for ((from, to) in edges) {
                var isLink = (title(from) to title(to)) in linked
                if (!isLink) {
                    // A link may point at a redirect that resolves to the article we opened.
                    val viaRedirect = runCatching {
                        val redirects = wiki.redirectsTo(lang, title(to))
                        redirects.isNotEmpty() &&
                            wiki.linksBetween(lang, listOf(title(from)), redirects).isNotEmpty()
                    }.getOrNull() ?: continue // network trouble: leave this edge for next time
                    isLink = viaRedirect
                }
                eventLog.append(
                    EventType.LEGACY_EDGE_KIND,
                    articleId = to, fromArticleId = from,
                    text = if (isLink) "link" else "search",
                )
                classified++
            }
        }
        classified
    }
}
