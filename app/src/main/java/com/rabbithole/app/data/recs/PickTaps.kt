package com.rabbithole.app.data.recs

import com.rabbithole.app.data.EventLog
import com.rabbithole.app.data.ReadingList
import com.rabbithole.app.data.Recommendation
import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.local.Via
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** The reader's answers to suggestions, by normalized title. */
data class PickTapsState(
    val liked: Set<String> = emptySet(),
    val disliked: Set<String> = emptySet(),
    val saved: Set<String> = emptySet(),
)

/** Writes and reads one-tap answers; shared by the home page and subject requests. */
class PickTaps(private val eventLog: EventLog, private val readingList: ReadingList) {

    val state: Flow<PickTapsState> =
        combine(eventLog.observe(EventType.PICK_FEEDBACK), readingList.observe()) { events, saved ->
            val latest = latest(events)
            PickTapsState(
                liked = latest.filterValues { it == "more" }.keys,
                disliked = latest.filterValues { it == "less" }.keys,
                saved = saved.map { Feedback.normTitle(it.wikiTitle) }.toSet(),
            )
        }

    fun more(p: Recommendation) = answer(p, "more")
    fun less(p: Recommendation) = answer(p, "less")

    fun toggleSave(p: Recommendation, saved: Boolean) {
        val id = "${p.lang}:${p.title}"
        if (saved) readingList.remove(id)
        else readingList.save(id, p.displayTitle, p.description ?: p.reason, p.thumbnailUrl, from = Via.RECOMMENDED)
    }

    /** The suggestion stayed on screen at place [rank] of the list. */
    fun seen(p: Recommendation, rank: Int) = eventLog.log(
        EventType.PICK_SEEN, articleId = "${p.lang}:${p.title}", via = p.lane, value = rank.toDouble(),
        text = if (p.discovery) "discovery" else "deepen",
    )

    private fun answer(p: Recommendation, text: String) =
        eventLog.log(EventType.PICK_FEEDBACK, articleId = "${p.lang}:${p.title}", via = p.lane, text = text)

    companion object {
        fun latest(events: List<EventEntity>): Map<String, String?> =
            events.filter { it.articleId != null }.associate { Feedback.normTitle(it.articleId!!.substringAfter(':')) to it.text }
    }
}
