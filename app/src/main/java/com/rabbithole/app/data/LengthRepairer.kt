package com.rabbithole.app.data

import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.remote.WikipediaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Recounts the length of articles opened while the count still included reference lists
 * and tables. Each article once: from its saved text, else from the blocks logged when it
 * was read, else from Wikipedia, a few per app start.
 */
class LengthRepairer(
    private val eventLog: EventLog,
    private val readingRepo: ReadingRepository,
    private val textStore: ArticleTextStore,
    private val wiki: WikipediaRepository,
) {
    suspend fun run(avgWpm: Int, fromNetwork: Int = 25): Int = withContext(Dispatchers.IO) {
        val done = eventLog.of(EventType.LENGTH_RECOUNT).mapNotNull { it.articleId }.toSet()
        val pending = readingRepo.allArticles().filter { it.id !in done }
        if (pending.isEmpty()) return@withContext 0
        val structures = eventLog.of(EventType.ARTICLE_STRUCTURE).filter { it.articleId != null }
            .associate { it.articleId!! to it.text.orEmpty() }
        var asked = 0
        var fixed = 0
        for (a in pending) {
            val local = textStore.load(a.id)?.content?.wordCount?.takeIf { it > 0 } ?: structures[a.id]?.let(::fromStructure)
            val words = local ?: run {
                if (asked >= fromNetwork) return@run null
                asked++
                delay(1_000) // be gentle with Wikipedia
                wiki.proseWords(a.lang, a.title)
            } ?: continue
            readingRepo.updateLength(a.id, words, avgWpm)
            eventLog.append(EventType.LENGTH_RECOUNT, articleId = a.id, value = words.toDouble())
            fixed++
        }
        fixed
    }

    private fun fromStructure(json: String): Int? = runCatching {
        val o = JSONObject(json)
        val sections = o.getJSONArray("sections").let { s -> (0 until s.length()).map(s::getString) }
        val blocks = o.getJSONArray("blocks").let { b ->
            (0 until b.length()).map { i -> b.getJSONArray(i).let { Triple(it.getString(0), it.getInt(1), it.getInt(2)) } }
        }
        ProseLength.ofBlocks(sections, blocks)
    }.getOrNull()
}
