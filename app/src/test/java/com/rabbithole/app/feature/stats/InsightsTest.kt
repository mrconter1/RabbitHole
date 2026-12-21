package com.rabbithole.app.feature.stats

import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.data.recs.DAY_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class InsightsTest {
    private val now = 100 * DAY_MS
    private val utc = ZoneId.of("UTC")
    private fun article(title: String, min: Long) = ArticleEntity(
        "en:$title", "en", title, title, null, null, 1000, 300_000, 0, now, min * 60_000, 1,
    )
    private fun session(title: String, daysAgo: Int, min: Long) =
        ReadingSessionEntity(0, "en:$title", now - daysAgo * DAY_MS, now - daysAgo * DAY_MS + min * 60_000, min * 60_000)

    @Test
    fun `week is compared with the four before it`() {
        val ui = Insights.build(
            listOf(article("Bach", 10), article("Siege", 20)),
            listOf(session("Bach", 2, 10), session("Siege", 10, 20)), emptyList(), now, utc,
        ) { if (it.title == "Bach") "Arts" else "Military" }
        assertEquals("Your week", ui.title)
        assertEquals("You read for 10 minutes in 1 article, 1 of them for two minutes or more, 100 percent more than your usual week.", ui.lines[0].text)
        assertTrue(ui.lines.any { it.text == "Arts took 100 percent of the time. You usually read Military too, but not this time." })
    }

    @Test
    fun `an empty week falls back to the month, and no reading gives nothing`() {
        val ui = Insights.build(listOf(article("Siege", 20)), listOf(session("Siege", 10, 20)), emptyList(), now, utc) { "Military" }
        assertEquals("Your last 30 days", ui.title)
        assertTrue(Insights.build(emptyList(), emptyList(), emptyList(), now, utc) { "" }.lines.isEmpty())
    }
}
