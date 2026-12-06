package com.rabbithole.app.data

import android.content.Context
import com.rabbithole.app.BuildConfig
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.remote.WikipediaRepository
import com.rabbithole.app.feature.graph.TopicResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** One suggested article: verified to exist on Wikipedia, with the model's reason. */
data class Recommendation(
    val lang: String,
    val title: String,
    val displayTitle: String,
    val description: String?,
    val thumbnailUrl: String?,
    val reason: String,
    /** True when it comes from the reader profile in a subject they have not read yet. */
    val discovery: Boolean = false,
)

data class RecommendationSet(
    val createdAt: Long,
    /** How many articles had been read when this set was made; drives auto-refresh. */
    val basedOnCount: Int,
    /** The model's picture of the reader: what grips them, beyond the subjects. */
    val profile: String,
    /** The profile in one short line, for the home screen. */
    val summary: String,
    val items: List<Recommendation>,
)

/**
 * Suggests what to read next in two steps of one LLM call (OpenRouter):
 * 1. From the whole read list (ranked by engaged minutes, with read share, dates and
 *    category) it writes a profile of the reader: the kinds of stories, questions and
 *    moods that hold them, which cut across subjects.
 * 2. From that profile it suggests articles, mostly in subjects the reader has never
 *    touched ("discovery"), the rest deepening current interests.
 * Every title is checked against Wikipedia and anything read or already shown is
 * dropped. [loadMore] pages further with the same profile and no repeats.
 */
class Recommender(
    context: Context,
    okHttp: OkHttpClient,
    private val readingRepo: ReadingRepository,
    private val eventLog: EventLog,
    private val wiki: WikipediaRepository,
) {
    private val file = File(context.filesDir, "recommendations.json")
    private val mutex = Mutex()
    private val client = okHttp.newBuilder().readTimeout(180, TimeUnit.SECONDS).build()

    val hasKey: Boolean get() = BuildConfig.OPENROUTER_API_KEY.isNotBlank()

    fun cached(): RecommendationSet? = runCatching { decode(JSONObject(file.readText())) }.getOrNull()

    /** True when there is no set yet, it is a day old, or five more articles have been read. */
    fun isStale(set: RecommendationSet?, readCount: Int, now: Long = System.currentTimeMillis()): Boolean =
        set == null || set.profile.isBlank() || set.summary.isBlank() || now - set.createdAt > 24 * 3_600_000L ||
            readCount - set.basedOnCount >= 5

    /** A fresh profile and first page. Throws with a readable message when it cannot. */
    suspend fun refresh(count: Int = PAGE): RecommendationSet = mutex.withLock {
        val articles = requireHistory()
        val reply = ask(buildPrompt(articles, profile = null, exclude = emptyList(), count = count))
        val profile = reply.optString("profile").trim()
        val summary = reply.optString("summary").trim()
        val items = verify(parsePicks(reply), articles, alreadyShown = emptyList())
        if (items.isEmpty()) error("No usable suggestions came back. Try again.")
        save(RecommendationSet(System.currentTimeMillis(), articles.size, profile, summary, items))
    }

    /** The next page for the current profile, appended to the saved set. */
    suspend fun loadMore(count: Int = PAGE): RecommendationSet = mutex.withLock {
        val current = cached() ?: error("Nothing to continue from yet.")
        val articles = requireHistory()
        val shown = current.items.map { it.displayTitle }
        val reply = ask(buildPrompt(articles, current.profile.ifBlank { null }, shown, count))
        val more = verify(parsePicks(reply), articles, alreadyShown = current.items.map { it.title })
        if (more.isEmpty()) error("No new suggestions this time. Try again.")
        save(current.copy(items = current.items + more))
    }

    private suspend fun requireHistory(): List<ArticleEntity> {
        if (!hasKey) error("No OpenRouter key in this build.")
        return readingRepo.allArticles().ifEmpty { error("Read a few articles first.") }
    }

    private suspend fun save(set: RecommendationSet): RecommendationSet {
        withContext(Dispatchers.IO) { file.writeText(encode(set).toString()) }
        return set
    }

    private suspend fun verify(
        picks: List<Pick>,
        articles: List<ArticleEntity>,
        alreadyShown: List<String>,
    ): List<Recommendation> = coroutineScope {
        val skip = (articles.map { it.title } + alreadyShown).map(::norm).toSet()
        val lang = articles.groupingBy { it.lang }.eachCount().maxByOrNull { it.value }?.key ?: "en"
        picks.filter { norm(it.title) !in skip }.distinctBy { norm(it.title) }
            .map { p ->
                async {
                    wiki.summary(lang, p.title)?.takeIf { norm(it.title) !in skip }?.let { s ->
                        Recommendation(s.lang, s.title, s.displayTitle, s.description, s.thumbnailUrl, p.reason, p.discovery)
                    }
                }
            }.awaitAll().filterNotNull().distinctBy { norm(it.title) }
    }

    private suspend fun buildPrompt(
        articles: List<ArticleEntity>,
        profile: String?,
        exclude: List<String>,
        count: Int,
    ): String {
        val topics = TopicResolver(eventLog.all())
        val day = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault())
        fun d(ms: Long) = day.format(Instant.ofEpochMilli(ms))
        val rows = articles.sortedByDescending { it.totalEngagedMs }.mapIndexed { i, a ->
            val min = a.totalEngagedMs / 60_000.0
            val pct = if (a.estimatedReadMs > 0) (100 * a.totalEngagedMs / a.estimatedReadMs).coerceAtMost(999) else 0
            val field = topics.fieldOf(a).takeIf { it != TopicResolver.NOT_LABELLED }
            val cat = listOfNotNull(topics.subjectOf(a).label, field, topics.kindOf(a).label).joinToString(" / ")
            "${i + 1}. ${a.displayTitle} | ${"%.1f".format(min)} min | read $pct% | opened ${a.openCount}x" +
                " | first ${d(a.firstReadAt)} | last ${d(a.lastReadAt)} | $cat"
        }
        val recent = articles.sortedByDescending { it.lastReadAt }.take(15).joinToString(", ") { it.displayTitle }
        val discovery = (count * 2 + 2) / 3
        val profileStep = if (profile == null) """
            STEP 1 - PROFILE. Before suggesting anything, work out who this reader is, beyond the subjects.
            Look across all the articles for what they have in common underneath: the kinds of stories, questions,
            moods and angles that hold this person (for example: unexplained mysteries, how ordinary people act in
            extreme situations, frauds and their unravelling, how systems collapse, the human cost of history).
            Write it as a short profile of 3-5 sentences, addressed to the reader as "you".
            Also write "summary": the same profile in ONE short line of at most 12 words, addressed as "you"
            (for example: "You are drawn to people at their breaking point, and to unsolved mysteries.").
        """ else """
            STEP 1 - PROFILE. You already described this reader as:
            "$profile"
            Keep using that profile; put it back unchanged in the "profile" field.
        """
        val excludeBlock = if (exclude.isEmpty()) "" else
            "\nAlready suggested earlier, do NOT repeat any of these: ${exclude.joinToString(", ")}\n"
        return """
            You recommend Wikipedia articles to one reader, based on everything they have read in a Wikipedia reader app.

            Today is ${d(System.currentTimeMillis())}. Below is the reader's complete reading history, ranked by engaged reading time (most first).
            Columns: title | minutes actually spent reading | share of the estimated read time | times opened | first read | last read | category (subject / field / kind).
            Long reading time and a high read share mean real interest; an article opened but barely read means mild or no interest. Recent dates show what they are into now.

            ${rows.joinToString("\n")}

            Most recently read: $recent
            $excludeBlock
${profileStep.trimIndent()}

            STEP 2 - SUGGESTIONS. Suggest $count English Wikipedia articles the reader has NOT read.
            - $discovery of them must be DISCOVERY picks: from subjects, eras and places that do not appear in the history
              at all, chosen because they fit the profile (the same kind of story or question in a new domain).
              Spread them widely; no two discovery picks from the same subject.
            - The rest deepen their strongest and most recent interests.
            - Prefer substantial, well-known articles over stubs, lists and disambiguation pages.
            - Use the exact English Wikipedia article title.
            - Reason: one short sentence. For a discovery pick, name the trait from the profile it fits, not a subject they read.

            Answer with JSON only, no prose:
            {"profile":"...","summary":"...","recommendations":[{"title":"...","reason":"...","discovery":true}]}
        """.trimIndent()
    }

    private suspend fun ask(prompt: String): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("model", MODEL)
            .put("max_tokens", 4000)
            .put("response_format", JSONObject().put("type", "json_object"))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        val req = Request.Builder()
            .url("https://openrouter.ai/api/v1/chat/completions")
            .header("Authorization", "Bearer ${BuildConfig.OPENROUTER_API_KEY}")
            .header("X-Title", "Rabbithole")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val content = client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Recommendation service error ${resp.code}.")
            JSONObject(text).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content")
        }
        // Tolerate code fences or stray prose around the JSON.
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        if (start < 0 || end <= start) error("Could not read the suggestions.")
        JSONObject(content.substring(start, end + 1))
    }

    private data class Pick(val title: String, val reason: String, val discovery: Boolean)

    private fun parsePicks(reply: JSONObject): List<Pick> {
        val arr = reply.optJSONArray("recommendations") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val t = o.optString("title").trim()
            if (t.isEmpty()) null else Pick(t, o.optString("reason").trim(), o.optBoolean("discovery"))
        }
    }

    private fun norm(t: String) = t.replace('_', ' ').trim().lowercase()

    private fun encode(s: RecommendationSet) = JSONObject()
        .put("createdAt", s.createdAt)
        .put("basedOnCount", s.basedOnCount)
        .put("profile", s.profile)
        .put("summary", s.summary)
        .put("items", JSONArray().apply {
            s.items.forEach {
                put(JSONObject().put("lang", it.lang).put("title", it.title).put("displayTitle", it.displayTitle)
                    .put("description", it.description).put("thumbnailUrl", it.thumbnailUrl)
                    .put("reason", it.reason).put("discovery", it.discovery))
            }
        })

    private fun decode(o: JSONObject): RecommendationSet {
        val arr = o.getJSONArray("items")
        return RecommendationSet(
            o.getLong("createdAt"), o.getInt("basedOnCount"), o.optString("profile"), o.optString("summary"),
            (0 until arr.length()).map { i ->
                val r = arr.getJSONObject(i)
                Recommendation(
                    r.getString("lang"), r.getString("title"), r.getString("displayTitle"),
                    r.optString("description").ifBlank { null }, r.optString("thumbnailUrl").ifBlank { null },
                    r.optString("reason"), r.optBoolean("discovery"),
                )
            },
        )
    }

    companion object {
        const val MODEL = "anthropic/claude-sonnet-5.5"
        const val PAGE = 20
    }
}
