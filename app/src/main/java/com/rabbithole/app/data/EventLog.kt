package com.rabbithole.app.data

import com.rabbithole.app.data.local.EventDao
import com.rabbithole.app.data.local.EventEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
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

    /** Like [log], but returns once the row is written (for callers that read it back). */
    suspend fun append(
        type: String, articleId: String? = null, fromArticleId: String? = null, text: String? = null, value: Double? = null,
    ) {
        dao.insert(
            EventEntity(
                at = System.currentTimeMillis(), type = type, articleId = articleId,
                fromArticleId = fromArticleId, text = text, value = value,
            )
        )
    }

    suspend fun all(): List<EventEntity> = dao.getAll()

    fun observeAll(): Flow<List<EventEntity>> = dao.observeAll()

    suspend fun of(vararg types: String): List<EventEntity> = dao.getTypes(types.toList())

    /** Only the given types; scrolls and the like do not cause a new value. */
    fun observe(vararg types: String): Flow<List<EventEntity>> = dao.observeTypes(types.toList()).distinctUntilChanged()
}
