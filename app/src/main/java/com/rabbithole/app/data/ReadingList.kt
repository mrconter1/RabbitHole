package com.rabbithole.app.data

import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class SavedArticle(
    val id: String,
    val title: String,
    val description: String?,
    val thumbnailUrl: String?,
    val savedAt: Long,
) {
    val lang: String get() = id.substringBefore(':')
    val wikiTitle: String get() = id.substringAfter(':')
}

/** Articles put aside for later. Kept in the event log like everything else, so nothing is ever lost. */
class ReadingList(private val eventLog: EventLog) {

    fun save(id: String, title: String, description: String?, thumbnailUrl: String?, from: String) =
        eventLog.log(EventType.SAVED, articleId = id, via = from, text = encode(title, description, thumbnailUrl))

    fun remove(id: String) = eventLog.log(EventType.UNSAVED, articleId = id)

    fun observe(): Flow<List<SavedArticle>> = eventLog.observe(EventType.SAVED, EventType.UNSAVED).map(::current)

    companion object {
        private const val SEP = "\u001F"

        fun encode(title: String, description: String?, thumbnailUrl: String?) =
            listOf(title, description.orEmpty(), thumbnailUrl.orEmpty()).joinToString(SEP)

        /** What is on the list after all saves and removals, newest first. */
        fun current(events: List<EventEntity>): List<SavedArticle> {
            val list = LinkedHashMap<String, SavedArticle>()
            events.sortedBy { it.at }.forEach { e ->
                val id = e.articleId?.replace('_', ' ') ?: return@forEach
                when (e.type) {
                    EventType.SAVED -> {
                        val p = e.text.orEmpty().split(SEP)
                        list[id] = SavedArticle(
                            id, p[0].ifBlank { id.substringAfter(':') },
                            p.getOrNull(1)?.ifBlank { null }, p.getOrNull(2)?.ifBlank { null }, e.at,
                        )
                    }
                    EventType.UNSAVED -> list.remove(id)
                }
            }
            return list.values.sortedByDescending { it.savedAt }
        }
    }
}
