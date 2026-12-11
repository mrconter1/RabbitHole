package com.rabbithole.app.data.recs

import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.data.local.Via
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class InterestTest {
    private val utc = ZoneId.of("UTC")
    private val now = 200 * DAY_MS
    private val min = 60_000L

    private fun article(title: String, engagedMin: Double, estimateMin: Double = 20.0, firstDay: Int = 100, lastDay: Int = 100) =
        ArticleEntity(
            id = "en:$title", lang = "en", title = title, displayTitle = title, description = null, thumbnailUrl = null,
            wordCount = 4000, estimatedReadMs = (estimateMin * min).toLong(),
            firstReadAt = firstDay * DAY_MS, lastReadAt = lastDay * DAY_MS,
            totalEngagedMs = (engagedMin * min).toLong(), openCount = 1,
        )

    private fun session(title: String, day: Int, minutes: Double) =
        ReadingSessionEntity(
            articleId = "en:$title", startedAt = day * DAY_MS, endedAt = day * DAY_MS + (minutes * min).toLong(),
            engagedMs = (minutes * min).toLong(),
        )

    private fun signals(articles: List<ArticleEntity>, sessions: List<ReadingSessionEntity>, subject: (String) -> String = { "History" }) =
        InterestModel.signals(articles, sessions, now, utc) { Labels(subject(it.title), null, "event") }

    @Test
    fun `exact time lands in the right window`() {
        val a = article("Vukovar", engagedMin = 50.0, lastDay = 197)
        val s = signals(listOf(a), listOf(session("Vukovar", 150, 20.0), session("Vukovar", 180, 18.0), session("Vukovar", 197, 12.0))).single()
        assertEquals(12 * min, s.ms7)
        assertEquals(30 * min, s.ms30)
        assertEquals(50 * min, s.totalMs)
        assertEquals(3, s.days)
    }

    @Test
    fun `a quick close is a bounce and scores nothing`() {
        val bounce = article("Opened", engagedMin = 0.2)
        val shortStub = article("Stub", engagedMin = 0.2, estimateMin = 0.3)
        val (b, stub) = signals(listOf(bounce, shortStub), listOf(session("Opened", 199, 0.2), session("Stub", 199, 0.2)))
        assertTrue(b.bounced)
        assertEquals(0.0, b.longScore, 0.0)
        assertEquals(0.0, b.recentScore, 0.0)
        // Fifteen seconds on a stub is most of the stub: read, not bounced.
        assertFalse(stub.bounced)
    }

    @Test
    fun `old long read wins all time, fresh read wins now`() {
        val old = article("Old", engagedMin = 60.0, lastDay = 60)
        val fresh = article("Fresh", engagedMin = 15.0, lastDay = 199)
        val (o, f) = signals(listOf(old, fresh), listOf(session("Old", 60, 60.0), session("Fresh", 199, 15.0)))
        assertTrue(o.longScore > f.longScore)
        assertTrue(f.recentScore > o.recentScore)
    }

    @Test
    fun `an evening of reading does not outweigh months in the area view`() {
        val articles = (1..6).map { article("Math$it", engagedMin = 30.0, firstDay = 20 * it, lastDay = 20 * it) } +
            article("Siege", engagedMin = 60.0, firstDay = 199, lastDay = 199)
        val sessions = (1..6).map { session("Math$it", 20 * it, 30.0) } + session("Siege", 199, 60.0)
        val areas = InterestModel.areas(signals(articles, sessions) { if (it.startsWith("Math")) "Mathematics" else "History" }, now, utc)
        assertEquals("Mathematics", areas.first().name)
        assertEquals(180 * min, areas.first().totalMs)
        assertEquals("new", areas.single { it.name == "History" }.trend)
    }

    @Test
    fun `seeds mix all time and current, at most two per area`() {
        val articles = (1..5).map { article("War$it", engagedMin = 40.0 + it, lastDay = 50) } +
            article("Proof", engagedMin = 6.0, lastDay = 199)
        val sessions = (1..5).map { session("War$it", 50, 40.0 + it) } + session("Proof", 199, 6.0)
        val seeds = InterestModel.seeds(signals(articles, sessions) { if (it.startsWith("War")) "Military" else "Mathematics" }, 4)
        assertEquals(2, seeds.count { it.labels.subject == "Military" })
        assertTrue(seeds.any { it.article.title == "Proof" })
    }

    private fun seen(title: String, day: Int, kind: String = "deepen") =
        EventEntity(at = day * DAY_MS, type = EventType.PICK_SEEN, articleId = "en:$title", text = kind)

    @Test
    fun `a pick seen on three days and never opened is retired`() {
        val events = listOf(seen("Tulip mania", 190), seen("Tulip mania", 190), seen("Tulip mania", 191), seen("Tulip mania", 192), seen("Eyam", 192))
        val fb = Feedback.of(events, emptyList(), utc)
        assertEquals(setOf("tulip mania"), fb.retired)
        assertEquals(3, fb.seenNotOpened["Tulip mania"])
        assertEquals(1, fb.seenNotOpened["Eyam"])
    }

    @Test
    fun `opened picks are split into read and dropped`() {
        val events = listOf(
            seen("Jonestown", 190), seen("Piltdown Man", 190),
            EventEntity(at = 191 * DAY_MS, type = EventType.ARTICLE_OPEN, articleId = "en:Jonestown", via = Via.RECOMMENDED),
            EventEntity(at = 191 * DAY_MS, type = EventType.ARTICLE_OPEN, articleId = "en:Piltdown Man", via = Via.RECOMMENDED),
        )
        val fb = Feedback.of(events, listOf(article("Jonestown", 60.0), article("Piltdown Man", 0.2)), utc)
        assertEquals(listOf("Jonestown"), fb.hits.map { it.first })
        assertEquals(listOf("Piltdown Man"), fb.dropped.map { it.first })
        assertTrue(fb.seenNotOpened.isEmpty())
        assertEquals(PickFeedback.DEFAULT_DISCOVERY, fb.discoveryShare, 0.0)
    }

    @Test
    fun `discovery share follows which kind gets read`() {
        val events = (1..10).map { seen("D$it", 190, "discovery") } + (1..10).map { seen("K$it", 190) }
        val read = (1..8).map { article("D$it", 10.0) } + article("K1", 10.0)
        val fb = Feedback.of(events, read, utc)
        assertTrue(fb.discoveryShare > 0.5)
        assertTrue(fb.discoveryShare <= 0.65)
    }

    @Test
    fun `page is spread over threads by weight`() {
        val ranked = (1..10).map { RankedPick("Collapse$it", "Collapse", false) } +
            (1..3).map { RankedPick("Math$it", "Open problems", false) } +
            (1..6).map { RankedPick("New$it", "Collapse", true) }
        val page = Selection.page(ranked, count = 10, discoveryCount = 5, threadWeights = mapOf("collapse" to 60.0, "open problems" to 40.0)) { it }
        assertEquals(10, page.size)
        assertEquals(5, page.count { it.discovery })
        // 5 deepening seats: Collapse is capped at ceil(0.6 * 5) + 1 = 4, so the quiet thread is seated.
        assertEquals(4, page.count { !it.discovery && it.thread == "Collapse" })
        assertEquals(1, page.count { it.thread == "Open problems" })
    }

    @Test
    fun `a short page is filled from what the caps skipped`() {
        val ranked = (1..6).map { RankedPick("A$it", "Only", false) }
        val page = Selection.page(ranked, count = 5, discoveryCount = 3, threadWeights = mapOf("only" to 100.0)) { it }
        assertEquals(5, page.size)
    }

    @Test
    fun `picks come out of the stream as soon as each one is complete`() {
        val doc = """Here you go: {"threads":[{"name":"A {odd} name","weight":60}],"profile":"You like [brackets] and \"quotes\".",""" +
            """"recommendations":[{"title":"One","reason":"has } and ] inside","meta":{"x":[1,2]}},{"title":"Two","reason":"r"}]}"""
        val stream = StreamedArrays(setOf("threads", "recommendations"))
        val seen = ArrayList<Pair<String, String>>()
        var afterFirstPick = -1
        doc.chunked(7).forEachIndexed { i, piece ->
            seen += stream.feed(piece)
            if (afterFirstPick < 0 && seen.any { it.first == "recommendations" }) afterFirstPick = i
        }
        assertEquals(listOf("threads", "recommendations", "recommendations"), seen.map { it.first })
        assertEquals("""{"name":"A {odd} name","weight":60}""", seen[0].second)
        assertTrue(seen[1].second.startsWith("""{"title":"One""") && seen[1].second.endsWith("""{"x":[1,2]}}"""))
        assertEquals("""{"title":"Two","reason":"r"}""", seen[2].second)
        // The first pick was handed over before the document ended.
        assertTrue(afterFirstPick < doc.chunked(7).size - 1)
        assertEquals(doc, stream.all)
    }

    @Test
    fun `page grows pick by pick and gives the same result as all at once`() {
        val ranked = (1..10).map { RankedPick("Collapse$it", "Collapse", false) } +
            (1..3).map { RankedPick("Math$it", "Open problems", false) } +
            (1..6).map { RankedPick("New$it", "Collapse", true) }
        val weights = mapOf("collapse" to 60.0, "open problems" to 40.0)
        val builder = PageBuilder<RankedPick>(10, 5).also { it.threadWeights = weights }
        assertTrue(builder.offer(ranked[0], ranked[0]))
        assertEquals(1, builder.page.size)
        ranked.drop(1).forEach { builder.offer(it, it) }
        assertEquals(Selection.page(ranked, 10, 5, weights) { it }, builder.finish())
    }
}
