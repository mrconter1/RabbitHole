package com.rabbithole.app

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.local.RabbitDatabase
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.feature.home.HomeScreen
import com.rabbithole.app.feature.readinglist.ReadingListScreen
import com.rabbithole.app.feature.stats.StatsScreen
import com.rabbithole.app.feature.subject.SubjectScreen
import com.rabbithole.app.ui.theme.RabbitholeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The real app, with a job runner that never starts jobs needing a network. */
class TestApp : RabbitholeApp() {
    override fun onCreate() {
        WorkManagerTestInitHelper.initializeTestWorkManager(this)
        RabbitDatabase.reset()
        super.onCreate()
    }
}

/** Opens each screen with a little data. Jobs never run here, so nothing is asked of the paid model. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w412dp-h900dp")
class ScreensTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<Application>() as RabbitholeApp
    private val now = System.currentTimeMillis()

    @Before
    fun seed() = runBlocking {
        val db = RabbitDatabase.get(app)
        db.articleDao().upsert(ArticleEntity("en:Bach", "en", "Bach", "Bach", "Composer", null, 4000, 1_000_000, now - 900_000, now - 900_000, 600_000, 1, 0.1f, 0.5f))
        db.sessionDao().insert(ReadingSessionEntity(articleId = "en:Bach", startedAt = now - 900_000, endedAt = now - 300_000, engagedMs = 600_000))
        // Already labelled and counted, so nothing is fetched.
        fun e(type: String, text: String?) = EventEntity(at = now - 1000, type = type, articleId = "en:Bach", text = text)
        listOf(
            e(EventType.WIKI_TOPICS, "Culture.Media.Music=0.9"), e(EventType.WIKIDATA_CLASSES, "human"),
            e(EventType.LENGTH_RECOUNT, null), e(EventType.LINK_PREVIEW, "Fugue"),
        ).forEach { db.eventDao().insert(it) }
        fun item(t: String, lane: String) = """{"lang":"en","title":"$t","displayTitle":"$t","reason":"Because.","discovery":true,"thread":"Ideas","lane":"$lane"}"""
        File(app.filesDir, "recommendations.json").writeText(
            """{"version":3,"createdAt":$now,"basedOnCount":1,"profile":"You like music.","summary":"Music.","items":[${item("Samosa", "wild")},${item("Metabolism", "balance")}]}""")
        File(app.filesDir, "subject-picks.json").writeText(
            """{"version":3,"createdAt":$now,"basedOnCount":1,"profile":"","summary":"volcanoes","items":[${item("Mauna Loa", "subject")}]}""")
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent { RabbitholeTheme { content() } }
    private fun events(type: String) = runBlocking { RabbitDatabase.get(app).eventDao().getTypes(listOf(type)) }
    private fun waitFor(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `home asks about the last read and takes answers on suggestions`() {
        show { HomeScreen({ _, _, _ -> }, {}, {}, {}, {}) }
        waitFor("Was Bach worth reading?")
        compose.onNodeWithText("Worth it").performClick()
        waitFor("Why did you stop reading Bach?")
        compose.onNodeWithText("Interrupted").performClick()
        compose.waitUntil(10_000) { events(EventType.STOP_REASON).isNotEmpty() }
        assertEquals("worth", events(EventType.READ_RATING).single().text)
        assertEquals("interrupted", events(EventType.STOP_REASON).single().text)
    }

    @Test
    fun `suggestions can be saved and refused`() {
        show { HomeScreen({ _, _, _ -> }, {}, {}, {}, {}) }
        waitFor("Ask for a subject")
        waitFor("WILDCARD")
        compose.onNodeWithContentDescription("Save Samosa for later").performClick()
        compose.waitUntil(10_000) { events(EventType.SAVED).isNotEmpty() }
        compose.onNodeWithContentDescription("Not for me: Samosa").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Samosa")).fetchSemanticsNodes().isEmpty() }
        assertEquals("less", events(EventType.PICK_FEEDBACK).single().text)
    }

    @Test
    fun `subject screen shows the last answer`() {
        show { SubjectScreen({}, { _, _ -> }) }
        waitFor("1 articles about volcanoes")
        compose.onNodeWithText("Mauna Loa").assertIsDisplayed()
    }

    @Test
    fun `reading list offers links that were only looked at`() {
        show { ReadingListScreen({}, { _, _ -> }) }
        waitFor("Links you looked at, 1")
        compose.onNodeWithContentDescription("Save Fugue for later").performClick()
        waitFor("Saved for later, 1")
    }

    @Test
    fun `stats tells the week in sentences`() {
        show { StatsScreen({ _, _ -> }, {}, {}, {}) }
        waitFor("Bach held you longest, 10 minutes.")
    }
}
