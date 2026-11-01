package com.rabbithole.app.data

import com.rabbithole.app.data.local.EventDao
import com.rabbithole.app.data.local.EventEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fire-and-forget writer for the append-only [EventEntity] log. Writes run on an
 * app-lifetime scope, so an event logged as a screen is torn down still lands.
 * The timestamp is taken at the call, not when the write happens.
 */
class EventLog(private val dao: EventDao) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun log(
        type: String,
        articleId: String? = null,
        visitId: String? = null,
        fromArticleId: String? = null,
        via: String? = null,
        text: String? = null,
        value: Double? = null,
        at: Long = System.currentTimeMillis(),
    ) {
        val event = EventEntity(
            at = at, type = type, articleId = articleId, visitId = visitId,
            fromArticleId = fromArticleId, via = via, text = text, value = value,
        )
        scope.launch { dao.insert(event) }
    }

    suspend fun all(): List<EventEntity> = dao.getAll()
}
