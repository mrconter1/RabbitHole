package com.rabbithole.app.feature.stats

import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.feature.holes.RabbitHole
import com.rabbithole.app.feature.holes.canonicalId
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Breaks shorter than this (screen off, the idle timer, a quick detour) keep one reading
 * or sitting going. 10 min, so a 6-minute pause in the middle of an article still counts
 * as the same reading.
 */
const val SITTING_GAP_MS = 10 * 60_000L

/** One personal record. [ms] or [count] is the headline number; tapping opens [articleId] or [holeKey]. */
data class RecordStat(
    val label: String,
    val ms: Long? = null,
    val count: Int? = null,
    val countUnit: String = "",
    val detail: String,
    val articleId: String? = null,
    val holeKey: Long? = null,
    /** Tapping opens the top-25 longest-read list instead of a single article. */
    val opensTopRead: Boolean = false,
)

/**
 * Personal records, all derived from the raw reading sessions (and rabbit holes), so
 * they cover the whole history and change with nothing stored.
 */
fun computeRecords(
    sessions: List<ReadingSessionEntity>,
    articles: List<ArticleEntity>,
    holes: List<RabbitHole>,
    zone: ZoneId = ZoneId.systemDefault(),
): List<RecordStat> {
    if (sessions.isEmpty()) return emptyList()
    val byId = articles.associateBy { canonicalId(it.id) }
    fun title(id: String) = byId[id]?.displayTitle ?: id.substringAfter(':')
    fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val sorted = sessions.sortedBy { it.startedAt }
    val out = ArrayList<RecordStat>()

    // Most time on one article, all visits together.
    val perArticle = sorted.groupBy { canonicalId(it.articleId) }.mapValues { (_, s) -> s.sumOf { it.engagedMs } }
    perArticle.maxByOrNull { it.value }?.let { (id, ms) ->
        out += RecordStat("Longest-read article", ms = ms, detail = "${title(id)} · see top $TOP_READ_COUNT", opensTopRead = true)
    }

    // Sittings: reading with no break longer than SITTING_GAP_MS, across articles.
    data class Sitting(val start: Long, var end: Long, var engaged: Long, val articles: MutableSet<String>)
    val sittings = ArrayList<Sitting>()
    // Longest uninterrupted read of a single article (same rule, same article only).
    var bestRun: Triple<String, Long, Long>? = null // article, engaged, start
    var runArticle: String? = null
    var runEngaged = 0L
    var runStart = 0L
    var runEnd = 0L
    for (s in sorted) {
        val id = canonicalId(s.articleId)
        val cur = sittings.lastOrNull()
        if (cur != null && s.startedAt - cur.end <= SITTING_GAP_MS) {
            cur.end = maxOf(cur.end, s.endedAt); cur.engaged += s.engagedMs; cur.articles += id
        } else {
            sittings += Sitting(s.startedAt, s.endedAt, s.engagedMs, mutableSetOf(id))
        }
        if (id == runArticle && s.startedAt - runEnd <= SITTING_GAP_MS) {
            runEngaged += s.engagedMs
        } else {
            runArticle = id; runEngaged = s.engagedMs; runStart = s.startedAt
        }
        runEnd = s.endedAt
        if (bestRun == null || runEngaged > bestRun.second) bestRun = Triple(id, runEngaged, runStart)
    }
    sittings.maxByOrNull { it.engaged }?.let { st ->
        out += RecordStat(
            "Longest reading sitting", ms = st.engaged,
            detail = "${day(st.start)} · ${st.articles.size} " + if (st.articles.size == 1) "article" else "articles",
        )
    }
    bestRun?.let { (id, ms, start) ->
        out += RecordStat("Longest single read", ms = ms, detail = "${title(id)} · ${day(start)}", articleId = id)
    }

    // Best day.
    sorted.groupBy { day(it.startedAt) }.mapValues { (_, s) -> s.sumOf { it.engagedMs } }
        .maxByOrNull { it.value }?.let { (d, ms) ->
            out += RecordStat("Most reading in a day", ms = ms, detail = "$d")
        }

    // Longest streak of consecutive reading days, ever.
    val days = sorted.map { day(it.startedAt) }.toSortedSet()
    var best = 0
    var bestEnd: LocalDate? = null
    var run = 0
    var prev: LocalDate? = null
    for (d in days) {
        run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
        if (run > best) { best = run; bestEnd = d }
        prev = d
    }
    if (best > 0) {
        out += RecordStat(
            "Longest streak", count = best, countUnit = if (best == 1) "day" else "days",
            detail = "ended ${bestEnd}",
        )
    }

    // Biggest rabbit hole by number of articles.
    holes.filter { it.articleIds.size > 1 }.maxByOrNull { it.articleIds.size }?.let { h ->
        out += RecordStat(
            "Biggest rabbit hole", count = h.articleIds.size, countUnit = "articles",
            detail = "${title(h.articleIds.first())} › … › ${title(h.articleIds.last())}",
            holeKey = h.key,
        )
    }
    return out
}
