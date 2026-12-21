package com.rabbithole.app.data.recs

import com.rabbithole.app.data.ReadingList
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.data.local.Via
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

/*
 * The deterministic half of the recommender: everything that can be worked out from the
 * reading log without a model. Pure functions, no Android, covered by unit tests.
 *
 * Ideas borrowed from the recommender literature, scaled down to one reader:
 * - dwell time as the interest signal, with a quick close as weak negative feedback
 *   (Wu et al., "Neural News Recommendation with Negative Feedback", 2021);
 * - separate long-term and short-term interest (LSTUR-style, and the static / short /
 *   long profiles of SERAL, 2025), here as all-time, 30-day and 7-day reading time;
 * - several interests side by side instead of one taste vector (multi-interest
 *   modelling, e.g. LDMI 2025), here as areas with their own weight and trend;
 * - calibration: suggestions spread over interests in proportion to their weight
 *   (Steck, "Calibrated Recommendations", 2018);
 * - impression discounting: something shown again and again and never opened is dropped.
 */

const val DAY_MS = 86_400_000L

/** Opened and left almost at once: read under this long and under [BOUNCE_SHARE] of it. */
const val BOUNCE_MS = 20_000L
const val BOUNCE_SHARE = 0.05

/** Half-life of the short-term interest signal, in days. */
const val RECENT_HALF_LIFE_DAYS = 14.0

/** A suggestion seen on this many different days without being opened is retired. */
const val RETIRE_AFTER_SEEN_DAYS = 3

/** A suggestion that was opened counts as a hit when read at least this long. */
const val HIT_MS = 120_000L

data class Labels(val subject: String, val field: String?, val kind: String)

/** One read article with the exact time spent on it, overall and lately. */
data class ArticleSignal(
    val article: ArticleEntity,
    val labels: Labels,
    val totalMs: Long,
    val ms7: Long,
    val ms30: Long,
    /** Engaged time as a share of the estimated read time (above 1 = re-read or studied). */
    val share: Double,
    /** How many different days it was read on. */
    val days: Int,
    val bounced: Boolean,
    /** All-time interest: reading time with diminishing returns, completion and return visits. */
    val longScore: Double,
    /** Current interest: the same, on reading time that fades with a two-week half-life. */
    val recentScore: Double,
)

/** One area of reading (subject, or subject / field) seen from a distance. */
data class Area(
    val name: String,
    val articles: Int,
    /** Articles really read, not just opened. */
    val deep: Int,
    val totalMs: Long,
    val ms30: Long,
    val ms7: Long,
    val firstAt: Long,
    val lastAt: Long,
    /** Different calendar months with reading in this area. */
    val months: Int,
    val trend: String,
)

object InterestModel {

    fun signals(
        articles: List<ArticleEntity>,
        sessions: List<ReadingSessionEntity>,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        /** What the reader said afterwards: article id to worth, so-so or not. */
        ratings: Map<String, String> = emptyMap(),
        labels: (ArticleEntity) -> Labels,
    ): List<ArticleSignal> {
        val byArticle = sessions.groupBy { it.articleId }
        return articles.map { a ->
            val own = byArticle[a.id].orEmpty()
            val ms7 = own.filter { it.endedAt >= now - 7 * DAY_MS }.sumOf { it.engagedMs }
            val ms30 = own.filter { it.endedAt >= now - 30 * DAY_MS }.sumOf { it.engagedMs }
            val share = if (a.estimatedReadMs > 0) a.totalEngagedMs.toDouble() / a.estimatedReadMs else 0.0
            val days = own.map { day(it.startedAt, zone) }.distinct().size.coerceAtLeast(1)
            val bounced = a.totalEngagedMs < BOUNCE_MS && share < BOUNCE_SHARE
            val said = when (ratings[a.id]) { "worth" -> 1.4; "not" -> 0.3; else -> 1.0 }
            val completion = (0.5 + min(share, 1.0)) * said
            val revisit = 1.0 + 0.25 * ln(days.toDouble())
            val fadedMin = own.sumOf { s ->
                val ageDays = (now - s.endedAt).coerceAtLeast(0) / DAY_MS.toDouble()
                s.engagedMs / 60_000.0 * 0.5.pow(ageDays / RECENT_HALF_LIFE_DAYS)
            }
            ArticleSignal(
                article = a, labels = labels(a), totalMs = a.totalEngagedMs, ms7 = ms7, ms30 = ms30,
                share = share, days = days, bounced = bounced,
                longScore = if (bounced) 0.0 else ln(1 + a.totalEngagedMs / 60_000.0) * completion * revisit,
                recentScore = if (bounced) 0.0 else ln(1 + fadedMin) * completion,
            )
        }
    }

    /**
     * The step back: reading time per area over the whole history, the last 30 days and
     * the last 7, so one long evening cannot pass for the whole reader.
     */
    fun areas(signals: List<ArticleSignal>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Area> {
        val total = signals.sumOf { it.totalMs }.coerceAtLeast(1)
        val total30 = signals.sumOf { it.ms30 }
        return signals.groupBy { s -> listOfNotNull(s.labels.subject, s.labels.field).joinToString(" / ") }
            .map { (name, list) ->
                val ms = list.sumOf { it.totalMs }
                val ms30 = list.sumOf { it.ms30 }
                val last = list.maxOf { it.article.lastReadAt }
                val shareAll = ms.toDouble() / total
                val share30 = if (total30 > 0) ms30.toDouble() / total30 else 0.0
                val trend = when {
                    now - last > 60 * DAY_MS -> "dormant"
                    list.minOf { it.article.firstReadAt } > now - 30 * DAY_MS -> "new"
                    total30 > 0 && share30 > shareAll * 1.5 -> "rising"
                    total30 > 0 && share30 < shareAll * 0.5 -> "fading"
                    else -> "steady"
                }
                Area(
                    name = name, articles = list.size,
                    deep = list.count { it.totalMs >= 180_000 || it.share >= 0.5 },
                    totalMs = ms, ms30 = ms30, ms7 = list.sumOf { it.ms7 },
                    firstAt = list.minOf { it.article.firstReadAt }, lastAt = last,
                    months = list.flatMap { listOf(month(it.article.firstReadAt, zone), month(it.article.lastReadAt, zone)) }
                        .distinct().size,
                    trend = trend,
                )
            }.sortedByDescending { it.totalMs }
    }

    /** Per calendar month: total minutes and the areas that took most of them. */
    fun timeline(
        signals: List<ArticleSignal>,
        sessions: List<ReadingSessionEntity>,
        zone: ZoneId = ZoneId.systemDefault(),
        top: Int = 4,
    ): List<Pair<YearMonth, List<Pair<String, Long>>>> {
        val subjectOf = signals.associate { it.article.id to it.labels.subject }
        return sessions.filter { it.articleId in subjectOf }
            .groupBy { month(it.startedAt, zone) }.toSortedMap()
            .map { (m, list) ->
                m to list.groupBy { subjectOf.getValue(it.articleId) }
                    .mapValues { e -> e.value.sumOf { it.engagedMs } }
                    .entries.sortedByDescending { it.value }.take(top).map { it.key to it.value }
            }
    }

    /**
     * Articles to look for neighbours of: the strongest all-time interests and the
     * strongest current ones, alternating, at most two per area so one topic cannot
     * fill the candidate pool.
     */
    fun seeds(signals: List<ArticleSignal>, count: Int): List<ArticleSignal> {
        val long = signals.filter { it.longScore > 0 }.sortedByDescending { it.longScore }
        val recent = signals.filter { it.recentScore > 0.05 }.sortedByDescending { it.recentScore }
        val out = ArrayList<ArticleSignal>()
        val perArea = HashMap<String, Int>()
        val perSubject = HashMap<String, Int>()
        fun offer(s: ArticleSignal?) {
            if (s == null || out.size >= count || out.any { it.article.id == s.article.id }) return
            val key = s.labels.subject + "/" + s.labels.field
            if ((perArea[key] ?: 0) >= 2 || (perSubject[s.labels.subject] ?: 0) >= 3) return
            perSubject[s.labels.subject] = (perSubject[s.labels.subject] ?: 0) + 1
            perArea[key] = (perArea[key] ?: 0) + 1
            out += s
        }
        for (i in 0 until maxOf(long.size, recent.size)) {
            offer(long.getOrNull(i)); offer(recent.getOrNull(i))
            if (out.size >= count) break
        }
        return out
    }

    private fun day(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    private fun month(ms: Long, zone: ZoneId): YearMonth = YearMonth.from(Instant.ofEpochMilli(ms).atZone(zone))
}

/** What happened to earlier suggestions: the only ground truth about the recommender itself. */
data class PickFeedback(
    /** Opened from the suggestions and really read: title to engaged ms. */
    val hits: List<Pair<String, Long>>,
    /** Opened from the suggestions and left quickly. */
    val dropped: List<Pair<String, Long>>,
    /** Seen but not opened yet: title to number of different days seen. */
    val seenNotOpened: Map<String, Int>,
    /** Never suggest again: seen on [RETIRE_AFTER_SEEN_DAYS] or more days and not opened, refused, or already saved. */
    val retired: Set<String>,
    /** "More like this". */
    val liked: List<String> = emptyList(),
    /** "Not for me". */
    val disliked: List<String> = emptyList(),
    /** Put on the reading list. */
    val saved: List<String> = emptyList(),
)

object Feedback {

    fun normTitle(t: String) = t.replace('_', ' ').trim().lowercase()
    private fun titleOf(articleId: String) = articleId.substringAfter(':')

    fun of(
        events: List<EventEntity>,
        articles: List<ArticleEntity>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): PickFeedback {
        val read = articles.associateBy { normTitle(it.title) }
        val seen = events.filter { it.type == EventType.PICK_SEEN && it.articleId != null }
        val seenDays = seen.groupBy { normTitle(titleOf(it.articleId!!)) }
            .mapValues { e -> e.value.map { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }.distinct().size }
        val display = seen.associate { normTitle(titleOf(it.articleId!!)) to titleOf(it.articleId!!).replace('_', ' ') }

        val openedViaPicks = events
            .filter { it.type == EventType.ARTICLE_OPEN && it.via == Via.RECOMMENDED && it.articleId != null }
            .map { normTitle(titleOf(it.articleId!!)) }.distinct()
        val outcomes = openedViaPicks.mapNotNull { read[it] }.map { it.displayTitle to it.totalEngagedMs }

        // The latest tap on each suggestion counts.
        val taps = events.filter { it.type == EventType.PICK_FEEDBACK && it.articleId != null }
            .associate { titleOf(it.articleId!!).replace('_', ' ') to it.text }
        val liked = taps.filterValues { it == "more" }.keys.toList()
        val disliked = taps.filterValues { it == "less" }.keys.toList()
        val saved = ReadingList.current(events).map { it.wikiTitle }

        val notOpened = seenDays.filterKeys { it !in read }
        return PickFeedback(
            hits = outcomes.filter { it.second >= HIT_MS }.sortedByDescending { it.second },
            dropped = outcomes.filter { it.second < HIT_MS },
            seenNotOpened = notOpened.mapKeys { display[it.key] ?: it.key },
            retired = notOpened.filterValues { it >= RETIRE_AFTER_SEEN_DAYS }.keys + (disliked + saved).map(::normTitle),
            liked = liked, disliked = disliked, saved = saved,
        )
    }
}

/** A verified suggestion on its way through selection. */
data class RankedPick(
    val title: String,
    val thread: String,
    val lane: Lane,
    /** About death, war, crime, disaster or abuse. */
    val dark: Boolean = false,
    val subject: String = "",
)

/**
 * Makes the final page from the model's ranking, one pick at a time so the page can
 * grow on screen while the answer is still arriving. Each lane has its [seats]; the
 * deepening ones are spread over interest threads in proportion to their weight (plus
 * one, so a small thread still gets a seat). Dark subjects and any single subject are
 * capped here, not just asked for. A short page is filled from what the lane seats turned
 * away; what the caps turned away only when the page would otherwise be half empty.
 */
class PageBuilder<T>(private val count: Int, private val seats: Map<Lane, Int>) {
    /** Thread name (trimmed, lower case) to weight; may be set after the first offers. */
    var threadWeights: Map<String, Double> = emptyMap()
    private val taken = ArrayList<T>()
    private val skipped = ArrayList<Pair<T, RankedPick>>()
    private val perLane = HashMap<Lane, Int>()
    private val perThread = HashMap<String, Int>()
    private val perSubject = HashMap<String, Int>()
    private var dark = 0
    private val maxDark = (count * MAX_DARK_SHARE).toInt()
    private val maxSubject = ceil(count * MAX_SUBJECT_SHARE).toInt().coerceAtLeast(2)

    private fun threadCap(thread: String): Int {
        val sum = threadWeights.values.sum().takeIf { it > 0 } ?: 1.0
        val w = threadWeights[thread] ?: return 2
        return ceil(w / sum * (seats[Lane.DEEPEN] ?: 0)).toInt() + 1
    }

    /** True when the pick takes a seat on the page now. */
    fun offer(item: T, pick: RankedPick): Boolean {
        val thread = pick.thread.trim().lowercase()
        val subject = pick.subject.trim().lowercase()
        val ok = (perLane[pick.lane] ?: 0) < (seats[pick.lane] ?: 0) &&
            (pick.lane != Lane.DEEPEN || (perThread[thread] ?: 0) < threadCap(thread)) &&
            (!pick.dark || dark < maxDark) &&
            (subject.isEmpty() || (perSubject[subject] ?: 0) < maxSubject)
        if (!ok) { skipped += item to pick; return false }
        perLane[pick.lane] = (perLane[pick.lane] ?: 0) + 1
        if (pick.lane == Lane.DEEPEN) perThread[thread] = (perThread[thread] ?: 0) + 1
        if (subject.isNotEmpty()) perSubject[subject] = (perSubject[subject] ?: 0) + 1
        if (pick.dark) dark++
        taken += item
        return true
    }

    val page: List<T> get() = taken.toList()

    fun finish(): List<T> {
        val out = ArrayList(taken)
        val rest = ArrayList<T>()
        for ((item, pick) in skipped) {
            val subject = pick.subject.trim().lowercase()
            val fits = !pick.dark && (subject.isEmpty() || (perSubject[subject] ?: 0) < maxSubject)
            if (fits && out.size < count) {
                out += item
                perSubject[subject] = (perSubject[subject] ?: 0) + 1
            } else rest += item
        }
        out += rest.take((count / 2 - out.size).coerceAtLeast(0))
        return out
    }
}

object Selection {
    fun <T> page(
        ranked: List<T>,
        count: Int,
        seats: Map<Lane, Int>,
        threadWeights: Map<String, Double>,
        key: (T) -> RankedPick,
    ): List<T> {
        val builder = PageBuilder<T>(count, seats).also { it.threadWeights = threadWeights }
        ranked.forEach { builder.offer(it, key(it)) }
        return builder.finish()
    }
}

/**
 * Pulls finished objects out of named arrays of a JSON document while it is still
 * being written: fed the text piece by piece, it returns each `{...}` of
 * `"recommendations":[...]` (or any array in [arrays] of the top-level object) the
 * moment its closing brace arrives. This is what lets a suggestion show a few seconds
 * into the answer instead of after all of it.
 */
class StreamedArrays(private val arrays: Set<String>) {
    private val text = StringBuilder()
    private var pos = 0
    private var depthObj = 0
    private var depthArr = 0
    private var inString = false
    private var escape = false
    private var stringStart = 0
    private var lastString = ""
    private var current: String? = null
    private var objStart = -1

    fun feed(chunk: String): List<Pair<String, String>> {
        text.append(chunk)
        val out = ArrayList<Pair<String, String>>()
        while (pos < text.length) {
            val c = text[pos]
            if (inString) {
                when {
                    escape -> escape = false
                    c == '\\' -> escape = true
                    c == '"' -> {
                        inString = false
                        if (depthObj == 1 && depthArr == 0) lastString = text.substring(stringStart, pos)
                    }
                }
            } else when (c) {
                '"' -> { inString = true; stringStart = pos + 1 }
                '{' -> {
                    if (current != null && depthObj == 1 && depthArr == 1) objStart = pos
                    depthObj++
                }
                '}' -> {
                    depthObj--
                    if (current != null && depthObj == 1 && depthArr == 1 && objStart >= 0) {
                        out += current!! to text.substring(objStart, pos + 1)
                        objStart = -1
                    }
                }
                '[' -> {
                    if (depthObj == 1 && depthArr == 0 && lastString in arrays) current = lastString
                    depthArr++
                }
                ']' -> {
                    depthArr--
                    if (depthArr == 0) current = null
                }
            }
            pos++
        }
        return out
    }

    val all: String get() = text.toString()
}
