package com.rabbithole.app.data.recs

import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import kotlin.math.floor
import kotlin.random.Random

/*
 * What keeps the suggestions from narrowing to one mood, which happens when every pick,
 * even one from a new area, has to fit an existing interest.
 */

/** Why a suggestion has its seat on the page. [seats] is the starting share of a page of 20. */
enum class Lane(val key: String, val label: String?, val seats: Int) {
    /** More of a current interest. */
    DEEPEN("deepen", null, 7),
    /** A known kind of story in a new subject, era or place. */
    BRIDGE("bridge", "NEW AREA", 4),
    /** Subjects really read before, but quiet lately. */
    BALANCE("balance", "YOUR QUIETER SIDE", 5),
    /** No link to the history at all. */
    WILD("wild", "WILDCARD", 4);

    companion object {
        fun of(key: String?): Lane? = entries.firstOrNull { it.key == key?.trim()?.lowercase() }
    }
}

/** At most this share of a page may be about death, war, crime, disaster or abuse. */
const val MAX_DARK_SHARE = 0.4

/** At most this share of a page may come from one subject. */
const val MAX_SUBJECT_SHARE = 0.25

object LanePlan {
    /** How many suggestions the starting shares are worth: evidence moves the seats slowly. */
    private const val PRIOR = 15.0
    private const val MIN_SEATS = 2

    /**
     * Seats per lane for a page of [count]. Lanes whose suggestions get read, saved or
     * liked grow, the others shrink, never below two, so every lane keeps being tried.
     * Only impressions with a lane count; older ones were logged for rows never looked at.
     */
    fun seats(count: Int, events: List<EventEntity>, wasRead: (title: String) -> Boolean): Map<Lane, Int> {
        val seen = events.filter { it.type == EventType.PICK_SEEN && it.articleId != null && Lane.of(it.via) != null }
            .groupBy { titleOf(it) }.mapValues { Lane.of(it.value.last().via)!! }
        val liked = events.filter {
            it.articleId != null && (it.type == EventType.SAVED || it.type == EventType.PICK_FEEDBACK && it.text == "more")
        }.map(::titleOf).toSet()
        fun good(title: String) = title in liked || wasRead(title)

        val base = (seen.keys.count(::good) + 2.0) / (seen.size + 10.0)
        val weight = Lane.entries.associateWith { lane ->
            val titles = seen.filterValues { it == lane }.keys
            val rate = (titles.count(::good) + PRIOR * base) / (titles.size + PRIOR)
            lane.seats * rate / base
        }
        val min = if (count >= MIN_SEATS * Lane.entries.size) MIN_SEATS else 0
        val free = count - min * Lane.entries.size
        val total = weight.values.sum()
        val exact = weight.mapValues { (_, w) -> w / total * count - min }.mapValues { it.value.coerceAtLeast(0.0) }
        val scale = free / exact.values.sum().coerceAtLeast(1e-9)
        val out = exact.mapValues { floor(it.value * scale + 1e-9).toInt() + min }.toMutableMap()
        exact.entries.sortedByDescending { it.value * scale - floor(it.value * scale + 1e-9) }
            .take(count - out.values.sum()).forEach { out[it.key] = out.getValue(it.key) + 1 }
        return out
    }

    private fun titleOf(e: EventEntity) = Feedback.normTitle(e.articleId!!.substringAfter(':'))
}

/** Reading time per Wikipedia topic, and which topics are quiet or untouched. */
object TopicBalance {
    /** Topics Wikipedia can search by ("articletopic:"), except regions and people. */
    val SEARCHABLE = listOf(
        "music", "visual-arts", "performing-arts", "food-and-drink", "linguistics", "literature", "films",
        "architecture", "fashion", "sports", "philosophy-and-religion", "internet-culture", "video-games",
        "biology", "chemistry", "earth-and-environment", "computing", "engineering", "mathematics", "physics",
        "space", "medicine-and-health", "technology", "business-and-economics", "education", "transportation",
        "society", "history", "military-and-warfare", "politics-and-government",
    )

    /** "STEM.Medicine_&_Health" -> "medicine-and-health". */
    fun keyword(label: String) = label.substringAfterLast('.').removeSuffix("*").lowercase().replace("&", "and").replace('_', '-')

    /** The searchable topic an article is most about, or null. [scores] best first. */
    fun mainTopic(scores: List<Pair<String, Double>>): String? =
        scores.sortedByDescending { it.second }.map { keyword(it.first) }.firstOrNull { it in SEARCHABLE }

    data class Plan(val quiet: List<String>, val untouched: List<String>)

    /**
     * Quiet: at least 2% of all reading time, but not among the three most read topics of
     * the last 30 days. Untouched: under 1% of the time, drawn at random.
     */
    fun plan(signals: List<ArticleSignal>, topicOf: (ArticleSignal) -> String?, random: Random, quiet: Int = 5, untouched: Int = 5): Plan {
        val byTopic = signals.groupBy(topicOf)
        val total = signals.sumOf { it.totalMs }.coerceAtLeast(1).toDouble()
        val share = SEARCHABLE.associateWith { t -> byTopic[t].orEmpty().sumOf { it.totalMs } / total }
        val current = SEARCHABLE.associateWith { t -> byTopic[t].orEmpty().sumOf { it.ms30 } }
            .filterValues { it > 0 }.entries.sortedByDescending { it.value }.take(3).map { it.key }.toSet()
        return Plan(
            quiet = share.filter { it.value >= 0.02 && it.key !in current }.entries.sortedByDescending { it.value }.take(quiet).map { it.key },
            untouched = share.filter { it.value < 0.01 }.keys.shuffled(random).take(untouched),
        )
    }
}
