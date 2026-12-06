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
)

data class RecommendationSet(
    val createdAt: Long,
    /** How many articles had been read when this set was made; drives auto-refresh. */
    val basedOnCount: Int,
    val items: List<Recommendation>,
)

/**
 * Suggests what to read next by sending the whole read list to an LLM (OpenRouter):
 * every article ranked by engaged minutes, with first/last read dates, how much of it
 * was read, and its category, plus what was read lately. The model answers with titles
 * and a one-line reason; each title is checked against Wikipedia (so nothing invented
 * survives) and anything already read is dropped. The last set is kept on disk.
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
    private val client = okHttp.newBuilder().readTimeout(120, TimeUnit.SECONDS).build()

    val hasKey: Boolean get() = BuildConfig.OPENROUTER_API_KEY.isNotBlank()

    fun cached(): RecommendationSet? = runCatching { decode(JSONObject(file.readText())) }.getOrNull()

    /** True when there is no set yet, it is a day old, or five more articles have been read. */
    fun isStale(set: RecommendationSet?, readCount: Int, now: Long = System.currentTimeMillis()): Boolean =
        set == null || now - set.createdAt > 24 * 3_600_000L || readCount - set.basedOnCount >= 5

    /** Builds a fresh set. Throws with a readable message when it cannot. */
    suspend fun refresh(count: Int = 12): RecommendationSet = mutex.withLock {
        if (!hasKey) error("No OpenRouter key in this build.")
        val articles = readingRepo.allArticles()
        if (articles.isEmpty()) error("Read a few articles first.")
        val topics = TopicResolver(eventLog.all())
        val prompt = buildPrompt(articles, topics, count)
        val raw = callModel(prompt)
        val picks = parsePicks(raw)
        val readKeys = articles.map { norm(it.title) }.toSet()
        val lang = articles.groupingBy { it.lang }.eachCount().maxByOrNull { it.value }?.key ?: "en"
        val verified = coroutineScope {
            picks.filter { norm(it.first) !in readKeys }.distinctBy { norm(it.first) }
                .map { (title, reason) ->
                    async {
                        wiki.summary(lang, title)?.let { s ->
                            if (norm(s.title) in readKeys) null
                            else Recommendation(s.lang, s.title, s.displayTitle, s.description, s.thumbnailUrl, reason)
                        }
                    }
                }.awaitAll().filterNotNull().distinctBy { norm(it.title) }
        }
        if (verified.isEmpty()) error("No usable suggestions came back. Try again.")
        val set = RecommendationSet(System.currentTimeMillis(), articles.size, verified.take(count))
        withContext(Dispatchers.IO) { file.writeText(encode(set).toString()) }
        set
    }

    private fun buildPrompt(articles: List<ArticleEntity>, topics: TopicResolver, count: Int): String {
        val day = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault())
        fun d(ms: Long) = day.format(Instant.ofEpochMilli(ms))
        val ranked = articles.sortedByDescending { it.totalEngagedMs }
        val rows = ranked.mapIndexed { i, a ->
            val min = a.totalEngagedMs / 60_000.0
            val pct = if (a.estimatedReadMs > 0) (100 * a.totalEngagedMs / a.estimatedReadMs).coerceAtMost(999) else 0
            val field = topics.fieldOf(a).takeIf { it != TopicResolver.NOT_LABELLED }
            val cat = listOfNotNull(topics.subjectOf(a).label, field, topics.kindOf(a).label).joinToString(" / ")
            "${i + 1}. ${a.displayTitle} | ${"%.1f".format(min)} min | read $pct% | opened ${a.openCount}x" +
                " | first ${d(a.firstReadAt)} | last ${d(a.lastReadAt)} | $cat"
        }
        val recent = articles.sortedByDescending { it.lastReadAt }.take(15).joinToString(", ") { it.displayTitle }
        return """
            You recommend Wikipedia articles to one reader, based on everything they have read in a Wikipedia reader app.

            Today is ${d(System.currentTimeMillis())}. Below is the reader's complete reading history, ranked by engaged reading time (most first).
            Columns: title | minutes actually spent reading | share of the estimated read time | times opened | first read | last read | category (subject / field / kind).
            Long reading time and a high read share mean real interest; an article opened but barely read means mild or no interest. Recent dates show what they are into now.

            ${rows.joinToString("\n")}

            Most recently read: $recent

            Suggest $count English Wikipedia articles this reader has NOT read and would most likely enjoy reading next.
            - Weigh deep, recent interests most, but include 2-3 that bridge two of their interests or open a neighbouring area they have not touched.
            - Prefer substantial articles over stubs, lists and disambiguation pages.
            - Use the exact English Wikipedia article title.
            - Reason: one short sentence that names what in their history it builds on.

            Answer with JSON only, no prose: {"recommendations":[{"title":"...","reason":"..."}]}
        """.trimIndent()
    }

    private suspend fun callModel(prompt: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("model", MODEL)
            .put("max_tokens", 2000)
            .put("response_format", JSONObject().put("type", "json_object"))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        val req = Request.Builder()
            .url("https://openrouter.ai/api/v1/chat/completions")
            .header("Authorization", "Bearer ${BuildConfig.OPENROUTER_API_KEY}")
            .header("X-Title", "Rabbithole")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Recommendation service error ${resp.code}.")
            JSONObject(text).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content")
        }
    }

    /** (title, reason) pairs from the model's answer; tolerates code fences around the JSON. */
    private fun parsePicks(raw: String): List<Pair<String, String>> {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) error("Could not read the suggestions.")
        val arr = JSONObject(raw.substring(start, end + 1)).optJSONArray("recommendations") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val t = o.optString("title").trim()
            if (t.isEmpty()) null else t to o.optString("reason").trim()
        }
    }

    private fun norm(t: String) = t.replace('_', ' ').trim().lowercase()

    private fun encode(s: RecommendationSet) = JSONObject()
        .put("createdAt", s.createdAt)
        .put("basedOnCount", s.basedOnCount)
        .put("items", JSONArray().apply {
            s.items.forEach {
                put(JSONObject().put("lang", it.lang).put("title", it.title).put("displayTitle", it.displayTitle)
                    .put("description", it.description).put("thumbnailUrl", it.thumbnailUrl).put("reason", it.reason))
            }
        })

    private fun decode(o: JSONObject): RecommendationSet {
        val arr = o.getJSONArray("items")
        return RecommendationSet(
            o.getLong("createdAt"), o.getInt("basedOnCount"),
            (0 until arr.length()).map { i ->
                val r = arr.getJSONObject(i)
                Recommendation(
                    r.getString("lang"), r.getString("title"), r.getString("displayTitle"),
                    r.optString("description").ifBlank { null }, r.optString("thumbnailUrl").ifBlank { null },
                    r.optString("reason"),
                )
            },
        )
    }

    companion object {
        const val MODEL = "anthropic/claude-sonnet-5.5"
    }
}
