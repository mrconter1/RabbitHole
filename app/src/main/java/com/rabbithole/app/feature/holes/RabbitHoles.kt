package com.rabbithole.app.feature.holes

import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.data.local.Via

/** A pause longer than this ends a rabbit hole; following a link afterwards starts a new one. */
const val HOLE_GAP_MS = 30 * 60_000L

/**
 * One rabbit hole: an unbroken run of link taps. It starts where the user arrived from
 * outside the chain (search, home, a jump from another article, a return after a long
 * pause) and grows only by following links inside articles.
 */
data class RabbitHole(
    /** Start time; stable across rebuilds, so it doubles as the hole's id. */
    val startedAt: Long,
    val lastActivityAt: Long,
    /** Article ids in the order they joined the hole; the first is the root. */
    val articleIds: List<String>,
    /** Link taps (from, to) in order. The first edge into each article forms a tree. */
    val edges: List<Pair<String, String>>,
    /** Reading time spent on each article while this hole was active. */
    val engagedMs: Map<String, Long>,
    /** Article the user was on when they searched their way into this hole, if any. */
    val jumpedFrom: String?,
) {
    val key: Long get() = startedAt
    val totalEngagedMs: Long get() = engagedMs.values.sum()
}

/** Canonical article id: titles reach us both as "Falkland_Islands" and "Falkland Islands". */
fun canonicalId(id: String): String = id.replace('_', ' ')

private enum class StepKind { LINK, JUMP, START }

private data class Step(val at: Long, val kind: StepKind, val articleId: String, val fromId: String?)

/**
 * Rebuilds every rabbit hole from scratch out of the raw history: the event log, plus
 * the articles and sessions tables for the time before the event log existed.
 *
 * Legacy history only knows "went from A to B". [legacyEdgeKinds] (from the one-off
 * Wikipedia link check) tells which of those were real link taps; unchecked ones count
 * as links so nothing splits apart before the check has run.
 */
fun buildRabbitHoles(
    articles: List<ArticleEntity>,
    sessions: List<ReadingSessionEntity>,
    events: List<EventEntity>,
    legacyEdgeKinds: Map<Pair<String, String>, Boolean>,
): List<RabbitHole> {
    val opens = events.filter { it.type == EventType.ARTICLE_OPEN && it.articleId != null }
    // Before this moment only legacy data exists; from it on, article_open events are the truth.
    val eventLogStart = opens.minOfOrNull { it.at } ?: Long.MAX_VALUE

    val steps = ArrayList<Step>()
    val legacyTargets = HashSet<String>()
    events.filter { it.type == EventType.LEGACY_EDGE && it.articleId != null && it.fromArticleId != null }
        .forEach { e ->
            val from = canonicalId(e.fromArticleId!!)
            val to = canonicalId(e.articleId!!)
            val isLink = legacyEdgeKinds[e.fromArticleId to e.articleId] ?: true
            steps += Step(e.at, if (isLink) StepKind.LINK else StepKind.JUMP, to, from)
            legacyTargets += to
        }
    articles.filter { it.firstReadAt < eventLogStart }.forEach { a ->
        val id = canonicalId(a.id)
        if (id !in legacyTargets) steps += Step(a.firstReadAt, StepKind.START, id, null)
    }
    opens.forEach { e ->
        val kind = when (e.via) {
            // Forward re-walks a link the user already took from the same source.
            Via.LINK, Via.FORWARD -> if (e.fromArticleId != null) StepKind.LINK else StepKind.START
            Via.SEARCH -> if (e.fromArticleId != null) StepKind.JUMP else StepKind.START
            else -> StepKind.START
        }
        steps += Step(e.at, kind, canonicalId(e.articleId!!), e.fromArticleId?.let(::canonicalId))
    }

    // Merge steps and sessions into one timeline; on equal times, navigation goes first
    // so the session lands in the hole the navigation just put the article in.
    data class Tick(val at: Long, val order: Int, val step: Step?, val session: ReadingSessionEntity?)
    val timeline = steps.map { Tick(it.at, 0, it, null) } +
        sessions.map { Tick(it.startedAt, 1, null, it) }

    class Builder(val startedAt: Long, root: String, val jumpedFrom: String?) {
        var last = startedAt
        val articleIds = mutableListOf(root)
        val edges = mutableListOf<Pair<String, String>>()
        val engaged = LinkedHashMap<String, Long>()
    }
    val holes = ArrayList<Builder>()
    val latestHoleOf = HashMap<String, Builder>()

    fun startHole(at: Long, root: String, jumpedFrom: String?): Builder =
        Builder(at, root, jumpedFrom).also { holes += it; latestHoleOf[root] = it }

    for (tick in timeline.sortedWith(compareBy<Tick>({ it.at }, { it.order }))) {
        val step = tick.step
        if (step != null) {
            val from = step.fromId
            if (step.kind != StepKind.LINK || from == null) {
                startHole(step.at, step.articleId, jumpedFrom = from)
                continue
            }
            val current = latestHoleOf[from]
            val hole = if (current != null && step.at - current.last <= HOLE_GAP_MS) {
                current
            } else {
                // Picked a thread back up after a long pause: a new hole that starts at
                // the article the user returned to.
                startHole(step.at, from, jumpedFrom = null)
            }
            if (step.articleId !in hole.articleIds) hole.articleIds += step.articleId
            hole.edges += from to step.articleId
            hole.last = maxOf(hole.last, step.at)
            latestHoleOf[step.articleId] = hole
        } else {
            val s = tick.session!!
            val id = canonicalId(s.articleId)
            // Reading only extends a hole it continues; a re-read days later belongs to
            // no hole by itself (navigation, not reading, creates holes).
            val hole = latestHoleOf[id] ?: continue
            if (s.startedAt - hole.last > HOLE_GAP_MS) continue
            hole.last = maxOf(hole.last, s.endedAt)
            hole.engaged[id] = (hole.engaged[id] ?: 0L) + s.engagedMs
        }
    }

    return holes.map {
        RabbitHole(
            startedAt = it.startedAt,
            lastActivityAt = it.last,
            articleIds = it.articleIds.toList(),
            edges = it.edges.toList(),
            engagedMs = it.engaged.toMap(),
            jumpedFrom = it.jumpedFrom,
        )
    }
}
