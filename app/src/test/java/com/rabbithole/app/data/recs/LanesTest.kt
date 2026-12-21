package com.rabbithole.app.data.recs

import com.rabbithole.app.data.ReadingList
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.local.ReadingSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class LanesTest {
    private fun seen(title: String, lane: String?) =
        EventEntity(at = 1, type = EventType.PICK_SEEN, articleId = "en:$title", via = lane, text = "deepen")

    private fun article(title: String, minutes: Double, lastReadAt: Long = 0) = ArticleEntity(
        id = "en:$title", lang = "en", title = title, displayTitle = title, description = null, thumbnailUrl = null,
        wordCount = 1000, estimatedReadMs = 300_000, firstReadAt = 0, lastReadAt = lastReadAt,
        totalEngagedMs = (minutes * 60_000).toLong(), openCount = 1,
    )

    @Test
    fun `without evidence every lane has its starting seats`() {
        assertEquals(Lane.entries.associateWith { it.seats }, LanePlan.seats(20, emptyList()) { false })
    }

    @Test
    fun `old impressions without a lane change nothing`() {
        val old = (1..80).map { seen("Old$it", null) }
        assertEquals(Lane.entries.associateWith { it.seats }, LanePlan.seats(20, old) { true })
    }

    @Test
    fun `a lane that gets read grows and none disappears`() {
        val events = (1..40).map { seen("W$it", "wild") } + (1..40).map { seen("D$it", "deepen") }
        val seats = LanePlan.seats(20, events) { it.startsWith("w") }
        assertEquals(20, seats.values.sum())
        assertTrue(seats.getValue(Lane.WILD) > Lane.WILD.seats)
        assertTrue(seats.getValue(Lane.DEEPEN) < Lane.DEEPEN.seats)
        assertTrue(seats.values.all { it >= 2 })
    }

    @Test
    fun `dark suggestions are capped even when the model sends nothing else first`() {
        val dark = (1..20).map { RankedPick("Massacre$it", "", Lane.entries[it % 4], dark = true, subject = "S$it") }
        val light = (1..20).map { RankedPick("Fern$it", "", Lane.entries[it % 4], subject = "L$it") }
        val page = Selection.page(dark + light, 20, Lane.entries.associateWith { 5 }, emptyMap()) { it }
        assertEquals(20, page.size)
        assertEquals(8, page.count { it.dark })
    }

    @Test
    fun `one subject cannot fill the page`() {
        val ranked = (1..20).map { RankedPick("War$it", "", Lane.entries[it % 4], subject = "Military") } +
            (1..20).map { RankedPick("X$it", "", Lane.entries[it % 4], subject = "S$it") }
        val page = Selection.page(ranked, 20, Lane.entries.associateWith { 5 }, emptyMap()) { it }
        assertEquals(5, page.count { it.subject == "Military" })
    }

    @Test
    fun `topics split into quiet and untouched`() {
        val now = 100 * DAY_MS
        fun s(title: String, minutes: Double, lately: Double) = ArticleSignal(
            article(title, minutes), Labels("x", null, "x"), (minutes * 60_000).toLong(), 0, (lately * 60_000).toLong(),
            0.5, 1, false, 1.0, 1.0,
        )
        val signals = listOf(s("military-and-warfare", 50.0, 30.0), s("music", 10.0, 0.0), s("fashion", 0.1, 0.0))
        val plan = TopicBalance.plan(signals, { it.article.title }, Random(now))
        assertEquals(listOf("music"), plan.quiet)
        assertTrue("music" !in plan.untouched && "military-and-warfare" !in plan.untouched)
        assertEquals("medicine-and-health", TopicBalance.mainTopic(listOf("Culture.Biography.Biography*" to 0.9, "STEM.Medicine_&_Health" to 0.5)))
    }

    @Test
    fun `not for me and saved are never suggested again`() {
        val events = listOf(
            EventEntity(at = 1, type = EventType.PICK_FEEDBACK, articleId = "en:Eyam", text = "less"),
            EventEntity(at = 2, type = EventType.SAVED, articleId = "en:Samosa", text = ReadingList.encode("Samosa", null, null)),
            EventEntity(at = 3, type = EventType.PICK_FEEDBACK, articleId = "en:Flower", text = "more"),
        )
        val fb = Feedback.of(events, emptyList())
        assertEquals(setOf("eyam", "samosa"), fb.retired)
        assertEquals(listOf("Flower"), fb.liked)
    }

    @Test
    fun `reading list follows saves and removals`() {
        val events = listOf(
            EventEntity(at = 1, type = EventType.SAVED, articleId = "en:A", text = ReadingList.encode("A", "first", null)),
            EventEntity(at = 2, type = EventType.SAVED, articleId = "en:B", text = ReadingList.encode("B", null, "url")),
            EventEntity(at = 3, type = EventType.UNSAVED, articleId = "en:A"),
        )
        val list = ReadingList.current(events)
        assertEquals(listOf("B"), list.map { it.title })
        assertEquals("url", list.single().thumbnailUrl)
        assertNull(list.single().description)
    }

    @Test
    fun `asks once after a real read, not after a look`() {
        val now = 10 * DAY_MS
        val a = article("Jonestown", 5.0, lastReadAt = now - 600_000)
        val long = ReadingSessionEntity(articleId = a.id, startedAt = now - 600_000, endedAt = now - 300_000, engagedMs = 300_000)
        assertEquals(a, Rating.due(listOf(a), listOf(long), emptyList(), now))
        assertNull(Rating.due(listOf(a), listOf(long.copy(engagedMs = 20_000)), emptyList(), now))
        val answered = EventEntity(at = now - 100, type = EventType.READ_RATING, articleId = a.id, text = "skipped")
        assertNull(Rating.due(listOf(a), listOf(long), listOf(answered), now))
        assertNull(Rating.due(listOf(a), listOf(long), emptyList(), now + 2 * DAY_MS))
    }
}
