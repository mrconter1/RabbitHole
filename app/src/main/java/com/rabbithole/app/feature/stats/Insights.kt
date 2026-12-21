package com.rabbithole.app.feature.stats

import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.data.local.Via
import com.rabbithole.app.data.recs.DAY_MS
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** One finding in a full sentence, so it works read aloud. */
data class Insight(val text: String, val articleId: String? = null)

data class InsightsUi(val title: String = "", val lines: List<Insight> = emptyList())

/** What the last week of reading says, or the last 30 days when the week was empty. */
object Insights {
    private const val DEEP_MS = 120_000L

    fun build(
        articles: List<ArticleEntity>,
        sessions: List<ReadingSessionEntity>,
        events: List<EventEntity>,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        /** Section title where the reader last was in an article, if known. */
        stoppedAt: (articleId: String) -> String? = { null },
        subjectOf: (ArticleEntity) -> String,
    ): InsightsUi {
        val byId = articles.associateBy { it.id }
        val known = sessions.filter { it.articleId in byId }
        val week = known.filter { it.startedAt > now - 7 * DAY_MS }
        val days = if (week.sumOf { it.engagedMs } >= 60_000) 7 else 30
        val from = now - days * DAY_MS
        val span = known.filter { it.startedAt > from }
        val total = span.sumOf { it.engagedMs }
        if (total < 60_000) return InsightsUi()
        val lines = ArrayList<Insight>()
        val time = span.groupBy { it.articleId }.mapValues { e -> e.value.sumOf { it.engagedMs } }

        val before = known.filter { it.startedAt <= from && it.startedAt > from - 4 * 7 * DAY_MS }.sumOf { it.engagedMs } / 4
        val compared = if (days != 7 || before < 60_000) "" else {
            val change = (100.0 * (total - before) / before).roundToInt()
            when {
                abs(change) < 10 -> ", about as much as usual"
                change > 0 -> ", $change percent more than your usual week"
                else -> ", ${-change} percent less than your usual week"
            }
        }
        val deep = time.count { it.value >= DEEP_MS }
        lines += Insight("You read for ${minutes(total)} in ${count(time.size, "article")}, $deep of them for two minutes or more$compared.")

        val top = time.maxBy { it.value }
        val topArticle = byId.getValue(top.key)
        lines += Insight(
            "${topArticle.displayTitle} held you longest, ${minutes(top.value)}." +
                (stoppedAt(top.key)?.let { " You were last in the part called $it." } ?: ""),
            top.key,
        )

        // The followed link that led to the most reading.
        events.filter { it.type == EventType.ARTICLE_OPEN && it.via == Via.LINK && it.at > from && it.articleId in time && it.fromArticleId in byId }
            .maxByOrNull { time.getValue(it.articleId!!) }
            ?.takeIf { it.articleId != top.key && time.getValue(it.articleId!!) >= DEEP_MS }
            ?.let {
                lines += Insight(
                    "The link from ${byId.getValue(it.fromArticleId!!).displayTitle} to ${byId.getValue(it.articleId!!).displayTitle} " +
                        "paid off with ${minutes(time.getValue(it.articleId))}.",
                    it.articleId,
                )
            }

        val subjects = time.entries.groupBy { subjectOf(byId.getValue(it.key)) }.mapValues { e -> e.value.sumOf { it.value } }
        val lead = subjects.maxBy { it.value }
        val allTime = articles.groupBy(subjectOf).mapValues { e -> e.value.sumOf { it.totalEngagedMs } }
        val sum = allTime.values.sum().coerceAtLeast(1)
        val missing = allTime.filter { it.key !in subjects && it.key != "Other" && it.value >= 0.05 * sum }.maxByOrNull { it.value }?.key
        lines += Insight(
            "${lead.key} took ${100 * lead.value / total} percent of the time." +
                (missing?.let { " You usually read $it too, but not this time." } ?: ""),
        )

        val hour = span.groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).hour }.mapValues { e -> e.value.sumOf { it.engagedMs } }.maxBy { it.value }
        lines += Insight("You read most between ${hour.key} and ${(hour.key + 1) % 24} o'clock.")

        val rated = events.filter { it.type == EventType.READ_RATING && it.at > from && it.articleId in byId }.associate { it.articleId!! to it.text }
        val worth = rated.filterValues { it == "worth" }.keys.map { byId.getValue(it).displayTitle }
        if (worth.isNotEmpty()) lines += Insight("You said it was worth reading ${worth.take(4).joinToString(", ")}.")

        val stops = events.filter { it.type == EventType.STOP_REASON && it.at > from }.mapNotNull { it.text }.groupingBy { it }.eachCount()
        stops.maxByOrNull { it.value }?.takeIf { it.value >= 3 }?.let { lines += Insight("Your most common reason to stop was: ${it.key}.") }

        return InsightsUi(if (days == 7) "Your week" else "Your last 30 days", lines)
    }

    /** The section on screen when [articleId] was last read, from the logged page structure. */
    fun lastSection(events: List<EventEntity>, articleId: String): String? {
        val last = events.lastOrNull { it.type == EventType.VIEWPORT && it.articleId == articleId && it.text?.startsWith("-1") == false } ?: return null
        val page = events.lastOrNull { it.type == EventType.ARTICLE_STRUCTURE && it.visitId == last.visitId } ?: return null
        return runCatching {
            val o = JSONObject(page.text.orEmpty())
            val section = o.getJSONArray("blocks").getJSONArray(last.text!!.substringBefore(':').toInt()).getInt(2)
            if (section == 0) null else o.getJSONArray("sections").getString(section)
        }.getOrNull()
    }

    private fun minutes(ms: Long): String = count((ms / 60_000.0).roundToInt().coerceAtLeast(1), "minute")
    private fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"
}
