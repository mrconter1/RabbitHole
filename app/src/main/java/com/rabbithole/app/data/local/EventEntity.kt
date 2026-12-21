package com.rabbithole.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Append-only log of everything the user does in the app. Rows are never updated or
 * deleted (except by "Reset reading data"), so any derived view - rabbit holes,
 * statistics, the graph - can be rebuilt from scratch with new rules later.
 *
 * [type] is one of [EventType]; the other columns are filled where they apply.
 */
@Entity(
    tableName = "events",
    indices = [Index("at"), Index("articleId"), Index("visitId")],
)
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Wall-clock epoch millis. */
    val at: Long,
    val type: String,
    /** "lang:title" of the article the event is about, if any. */
    val articleId: String? = null,
    /** One id per article screen instance, tying an open to its pauses, scrolls and close. */
    val visitId: String? = null,
    /** For opens: the article the user came from. */
    val fromArticleId: String? = null,
    /** For opens: how the user got there, one of [Via]. */
    val via: String? = null,
    /** Search text, link title, pause reason, tab name... */
    val text: String? = null,
    /** Numeric payload: scroll fraction, engaged ms, word count... */
    val value: Double? = null,
)

object EventType {
    const val APP_FOREGROUND = "app_foreground"
    const val APP_BACKGROUND = "app_background"
    const val TAB = "tab"                       // text = route
    const val SEARCH_QUERY = "search_query"     // text = query (debounced), value = result count
    const val SEARCH_PICK = "search_pick"       // text = query, articleId = picked, value = result rank
    const val ARTICLE_OPEN = "article_open"     // via, fromArticleId, value = word count
    const val ARTICLE_LOAD_FAILED = "article_load_failed"
    const val ARTICLE_CLOSE = "article_close"   // value = final scroll fraction
    const val READ_RESUME = "read_resume"       // text = reason
    const val READ_PAUSE = "read_pause"         // text = reason, value = engaged ms of the interval
    const val SCROLL = "scroll"                 // value = fraction 0..1 (throttled)
    const val ARTICLE_STRUCTURE = "article_structure" // text = JSON {sections:[...], blocks:[[tag, words, sectionIdx]...]}, once per visit
    const val VIEWPORT = "viewport"             // text = "first:last" block indexes on screen after a scroll settles
    const val LINK_PREVIEW = "link_preview"     // text = linked title
    const val BACK = "back"
    const val FORWARD = "forward"
    const val HOME = "home"
    const val WIKI_TOPICS = "wiki_topics"       // text = "topic=score;topic=score" from Wikimedia's topic model ("" = none)
    const val WIKIDATA_CLASSES = "wikidata_classes" // text = Wikidata "instance of" labels joined by "|" ("" = none)
    const val PICK_SEEN = "pick_seen"           // a suggestion stayed on screen: articleId, text = discovery|deepen, via = lane, value = rank (older rows: no lane, counted when merely laid out)
    const val PICK_FEEDBACK = "pick_feedback"   // one tap on a suggestion: articleId, text = more|less, via = lane
    const val SAVED = "saved"                   // put on the reading list: articleId, text = JSON {title, description, thumbnail}, via = where
    const val UNSAVED = "unsaved"               // taken off the reading list
    const val READ_RATING = "read_rating"       // after a longer read: articleId, text = worth|so-so|not|skipped
    const val STOP_REASON = "stop_reason"       // why the reader stopped: articleId, text = finished|enough|lost interest|too long|interrupted
    const val SUBJECT_ASK = "subject_ask"       // asked for suggestions about a subject: text = subject
    const val LENGTH_RECOUNT = "length_recount" // word count redone without references: value = words
    const val LEGACY_SESSION = "legacy_session" // backfilled from reading_sessions: at = start, text = end, value = engaged ms
    const val LEGACY_EDGE = "legacy_edge"       // backfilled from graph_edges (link or search unknown)
    const val LEGACY_EDGE_KIND = "legacy_edge_kind" // verdict on a legacy edge: articleId/fromArticleId as in it, text = link|search
}

/** How an article was opened. */
object Via {
    const val LINK = "link"
    const val SEARCH = "search"
    const val FEATURED = "featured"
    const val RECENT = "recent"
    const val GRAPH = "graph"
    const val DETAIL = "detail"
    const val FORWARD = "forward"
    const val HISTORY = "history"
    const val RECOMMENDED = "recommended"
    const val SUBJECT = "subject"
    const val SAVED = "saved"
    const val UNKNOWN = "unknown"
}
