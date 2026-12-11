package com.rabbithole.app.data

import android.content.Context
import android.util.Log
import com.rabbithole.app.BuildConfig
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.data.recs.ArticleSignal
import com.rabbithole.app.data.recs.Feedback
import com.rabbithole.app.data.recs.InterestModel
import com.rabbithole.app.data.recs.Labels
import com.rabbithole.app.data.recs.PickFeedback
import com.rabbithole.app.data.recs.RankedPick
import com.rabbithole.app.data.recs.PageBuilder
import com.rabbithole.app.data.recs.StreamedArrays
import com.rabbithole.app.data.remote.WikipediaRepository
import com.rabbithole.app.feature.graph.TopicResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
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
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.random.Random

/** One suggested article: verified to exist on Wikipedia, with the model's reason. */
data class Recommendation(
    val lang: String,
    val title: String,
    val displayTitle: String,
    val description: String?,
    val thumbnailUrl: String?,
    val reason: String,
    /** True when it is in a subject the reader has not read yet. */
    val discovery: Boolean = false,
    /** The interest thread it belongs to ("" for older sets). */
    val thread: String = "",
)

/** One lasting interest of the reader, found by looking at the whole history at once. */
data class InterestThread(
    val name: String,
    /** Share of the reader's interest, percent. */
    val weight: Int,
    /** rising, steady, fading or dormant. */
    val trend: String,
    val note: String,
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
    val threads: List<InterestThread> = emptyList(),
    /** Algorithm version that made the set; an older one is refreshed at once. */
    val version: Int = 1,
)

/**
 * Suggests what to read next. Two stages, as in production recommenders, with a
 * language model as the ranker:
 *
 * 1. Signals (local, [InterestModel]): exact engaged time per article overall, in the
 *    last 30 days and the last 7; read share; return visits; quick closes as negative
 *    feedback; reading time per area and per month. What happened to earlier
 *    suggestions ([Feedback]): read, dropped, or seen and passed over.
 * 2. Candidates from three sources: Wikipedia's text-similarity neighbours of the
 *    strongest all-time and current reads, links the reader previewed but never
 *    opened, and the model's own ideas (the only source of discovery picks).
 * 3. One model call sees the whole picture, names the reader's separate interest
 *    threads with weights and trends, then ranks candidates and its own ideas, scoring
 *    how much of each the reader has in effect already read.
 * 4. Local filters: the title must exist on Wikipedia; nothing opened before, shown on
 *    this list, retired after being passed over, or largely covered by a deep read.
 *    The page is then spread over threads in proportion to their weight.
 */
class Recommender(
    context: Context,
    okHttp: OkHttpClient,
    private val readingRepo: ReadingRepository,
    private val eventLog: EventLog,
    private val wiki: WikipediaRepository,
) {
    private val file = File(context.filesDir, "recommendations.json")
    /** The last prompt and raw reply, kept for inspecting what the recommender saw and said. */
    private val lastPrompt = File(context.filesDir, "recommender-last-prompt.txt")
    private val lastReply = File(context.filesDir, "recommender-last-reply.json")
    private val mutex = Mutex()
    private val client = okHttp.newBuilder().readTimeout(90, TimeUnit.SECONDS).build()

    val hasKey: Boolean get() = BuildConfig.OPENROUTER_API_KEY.isNotBlank()

    fun cached(): RecommendationSet? = runCatching { decode(JSONObject(file.readText())) }.getOrNull()

    /** True when there is no set yet, it is from an older algorithm, a day old, or five more articles have been read. */
    fun isStale(set: RecommendationSet?, readCount: Int, now: Long = System.currentTimeMillis()): Boolean =
        set == null || set.version < VERSION || set.profile.isBlank() || set.summary.isBlank() ||
            now - set.createdAt > 24 * 3_600_000L || readCount - set.basedOnCount >= 5

    /**
     * The set being made right now, growing as suggestions arrive; null when idle.
     * The home screen shows it so the first article is there seconds into the answer.
     */
    val live = MutableStateFlow<RecommendationSet?>(null)

    /** A fresh look at the reader and a first page. Throws with a readable message when it cannot. */
    suspend fun refresh(count: Int = PAGE): RecommendationSet = mutex.withLock {
        try {
            val ctx = context()
            val (reply, threads, items) = generate(ctx, known = null, shownItems = emptyList(), count = count) { soFar, th ->
                live.value = RecommendationSet(ctx.now, ctx.articles.size, "", "", soFar, th, VERSION)
            }
            if (items.isEmpty()) error("No usable suggestions came back. Try again.")
            save(
                RecommendationSet(
                    ctx.now, ctx.articles.size, reply.optString("profile").trim(), reply.optString("summary").trim(),
                    items, threads, VERSION,
                )
            )
        } finally {
            live.value = null
        }
    }

    /** The next page for the current picture of the reader, appended to the saved set. */
    suspend fun loadMore(count: Int = PAGE): RecommendationSet = mutex.withLock {
        try {
            val current = cached() ?: error("Nothing to continue from yet.")
            val ctx = context()
            val (_, threads, more) = generate(ctx, known = current.takeIf { it.profile.isNotBlank() }, shownItems = current.items, count = count) { soFar, _ ->
                live.value = current.copy(items = current.items + soFar)
            }
            if (more.isEmpty()) error("No new suggestions this time. Try again.")
            save(current.copy(items = current.items + more, threads = current.threads.ifEmpty { threads }))
        } finally {
            live.value = null
        }
    }

    /**
     * One streamed model call. Each suggestion is checked against Wikipedia and the
     * reader's history the moment it arrives, takes its seat on the page if the thread
     * caps allow, and is reported through [onProgress].
     */
    private suspend fun generate(
        ctx: ReaderContext,
        known: RecommendationSet?,
        shownItems: List<Recommendation>,
        count: Int,
        onProgress: (List<Recommendation>, List<InterestThread>) -> Unit,
    ): Triple<JSONObject, List<InterestThread>, List<Recommendation>> {
        val skip = HashSet((ctx.articles.map { it.title } + shownItems.map { it.title }).map(::norm) + ctx.feedback.retired)
        val builder = PageBuilder<Recommendation>(count, discoveryCount(ctx, count))
        val threads = ArrayList<InterestThread>(known?.threads.orEmpty())
        fun weights() = threads.associate { it.name.trim().lowercase() to it.weight.toDouble() }
        builder.threadWeights = weights()
        var fromModel = 0
        val prompt = buildPrompt(ctx, known, shownItems.map { it.displayTitle }, count)
        val reply = ask(prompt, thinking = known == null) { array, obj ->
            if (array == "threads") {
                if (known == null) parseThread(obj)?.let { threads += it; builder.threadWeights = weights() }
                return@ask
            }
            val p = parsePick(obj) ?: return@ask
            fromModel++
            if (p.overlap >= 2 || p.reason.isBlank() || p.title.startsWith("List of") || !skip.add(norm(p.title))) return@ask
            // The summary resolves redirects, so a read article under another name is caught here.
            val s = wiki.summary(ctx.lang, p.title) ?: return@ask
            if (norm(s.title) != norm(p.title) && !skip.add(norm(s.title))) return@ask
            val rec = Recommendation(s.lang, s.title, s.displayTitle, s.description, s.thumbnailUrl, p.reason, p.discovery, p.thread)
            if (builder.offer(rec, RankedPick(rec.title, rec.thread, rec.discovery))) onProgress(builder.page, threads.toList())
        }
        val finalThreads = if (known == null) parseThreads(reply).ifEmpty { threads } else threads
        val page = builder.finish()
        Log.i(TAG, "picks: $fromModel from the model, ${page.size} on the page")
        return Triple(reply, finalThreads, page)
    }

    /** Everything known about the reader at this moment. */
    private class ReaderContext(
        val now: Long,
        val articles: List<ArticleEntity>,
        val sessions: List<ReadingSessionEntity>,
        val events: List<EventEntity>,
        val signals: List<ArticleSignal>,
        val feedback: PickFeedback,
        val lang: String,
    )

    private suspend fun context(): ReaderContext {
        if (!hasKey) error("No OpenRouter key in this build.")
        val articles = readingRepo.allArticles().ifEmpty { error("Read a few articles first.") }
        val sessions = readingRepo.allSessions()
        val events = eventLog.all()
        val now = System.currentTimeMillis()
        val topics = TopicResolver(events)
        val signals = InterestModel.signals(articles, sessions, now) { a ->
            Labels(
                subject = topics.subjectOf(a).label,
                field = topics.fieldOf(a).takeIf { it != TopicResolver.NOT_LABELLED && it != "General" },
                kind = topics.kindOf(a).label,
            )
        }
        val lang = articles.groupingBy { it.lang }.eachCount().maxByOrNull { it.value }?.key ?: "en"
        return ReaderContext(now, articles, sessions, events, signals, Feedback.of(events, articles), lang)
    }

    private suspend fun save(set: RecommendationSet): RecommendationSet {
        withContext(Dispatchers.IO) { file.writeText(encode(set).toString()) }
        return set
    }

    private class Candidate(val title: String, val description: String?, val source: String)

    /**
     * Candidates found without the model: text-similarity neighbours of the strongest
     * all-time and current reads, and links the reader previewed but never opened.
     * Shuffled, because a model ranking a list favours whatever comes first.
     */
    private suspend fun pool(ctx: ReaderContext, skip: Set<String>): List<Candidate> = coroutineScope {
        val related = InterestModel.seeds(ctx.signals, SEEDS).map { seed ->
            async {
                wiki.related(ctx.lang, seed.article.title, PER_SEED).map {
                    Candidate(it.title, it.description, "similar to ${seed.article.displayTitle}")
                }
            }
        }.awaitAll()
        val byId = ctx.articles.associateBy { it.id }
        val previewed = ctx.events
            .filter { it.type == EventType.LINK_PREVIEW && !it.text.isNullOrBlank() }
            .sortedByDescending { it.at }
            .distinctBy { norm(it.text!!) }
            .take(PREVIEWS)
            .map { e ->
                val from = byId[e.articleId]?.displayTitle
                Candidate(e.text!!.replace('_', ' '), null, "a link you looked at" + (from?.let { " in $it" } ?: ""))
            }
        // Round-robin over the seeds so every interest is represented before the cap.
        val interleaved = ArrayList<Candidate>()
        for (i in 0 until PER_SEED) related.forEach { list -> list.getOrNull(i)?.let(interleaved::add) }
        (previewed + interleaved)
            .filter { norm(it.title) !in skip && !it.title.startsWith("List of") && "(disambiguation)" !in it.title }
            .distinctBy { norm(it.title) }
            .take(POOL)
            .shuffled(Random(ctx.now))
    }

    private fun discoveryCount(ctx: ReaderContext, count: Int) = (count * ctx.feedback.discoveryShare).roundToInt()

    private suspend fun buildPrompt(
        ctx: ReaderContext,
        known: RecommendationSet?,
        shown: List<String>,
        count: Int,
    ): String {
        val zone = ZoneId.systemDefault()
        val day = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(zone)
        fun d(ms: Long) = day.format(Instant.ofEpochMilli(ms))
        fun m(ms: Long) = "%.1f".format(Locale.US, ms / 60_000.0)

        val totalMs = ctx.signals.sumOf { it.totalMs }
        val read = ctx.signals.filter { !it.bounced }
        val bounced = ctx.signals.filter { it.bounced }

        val areas = InterestModel.areas(ctx.signals, ctx.now, zone).filter { it.totalMs >= 60_000 }.joinToString("\n") { a ->
            "${a.name} | ${m(a.totalMs)} min (${100 * a.totalMs / totalMs.coerceAtLeast(1)}%) | 30d ${m(a.ms30)} | 7d ${m(a.ms7)}" +
                " | ${a.articles} articles, ${a.deep} read properly | ${d(a.firstAt)} to ${d(a.lastAt)}, ${a.months} months | ${a.trend}"
        }
        val timeline = InterestModel.timeline(ctx.signals, ctx.sessions, zone).joinToString("\n") { (month, top) ->
            "$month: " + top.joinToString(", ") { (s, ms) -> "$s ${m(ms)} min" }
        }
        val rows = read.sortedByDescending { maxOf(it.longScore, it.recentScore) }.joinToString("\n") { s ->
            val a = s.article
            val cat = listOfNotNull(s.labels.subject, s.labels.field, s.labels.kind).joinToString(" / ")
            "${a.displayTitle} | ${m(s.totalMs)} min | read ${(100 * s.share).roundToInt().coerceAtMost(999)}%" +
                // Only what carries information: most articles were read on one day, long ago.
                (if (s.days > 1) " | ${s.days} days" else "") +
                (if (s.ms30 > 0) " | 30d ${m(s.ms30)}" else "") + (if (s.ms7 > 0) " | 7d ${m(s.ms7)}" else "") +
                " | " + (if (d(a.firstReadAt) == d(a.lastReadAt)) d(a.lastReadAt) else "${d(a.firstReadAt)} to ${d(a.lastReadAt)}") +
                " | $cat"
        }
        val bouncedList = bounced.sortedByDescending { it.article.lastReadAt }.joinToString(", ") { it.article.displayTitle }

        val fb = ctx.feedback
        val feedback = buildString {
            if (fb.hits.isNotEmpty()) appendLine("Suggested earlier, opened and really read: " +
                fb.hits.joinToString(", ") { "${it.first} (${m(it.second)} min)" })
            if (fb.dropped.isNotEmpty()) appendLine("Suggested earlier, opened and left quickly: " +
                fb.dropped.joinToString(", ") { "${it.first} (${m(it.second)} min)" })
            if (fb.seenNotOpened.isNotEmpty()) appendLine("Suggested earlier, seen and not opened (days seen): " +
                fb.seenNotOpened.entries.sortedByDescending { it.value }.take(60).joinToString(", ") { "${it.key} (${it.value})" })
        }.ifBlank { "No feedback on earlier suggestions yet.\n" }

        val skip = (ctx.articles.map { it.title } + shown).map(::norm).toSet() + fb.retired
        val candidates = pool(ctx, skip).mapIndexed { i, c ->
            "C${i + 1}. ${c.title}" + (c.description?.let { " - $it" } ?: "") + " [${c.source}]"
        }.joinToString("\n")

        val discovery = discoveryCount(ctx, count)
        val ask = count + 6
        val step1 = if (known == null) """
            STEP 1 - STEP BACK. Before suggesting anything, look at the whole history at once, months first, articles second.
            Find the reader's separate interest THREADS: 4 to 7 lasting interests, each defined by what it is really
            about underneath (the kind of story, question or mood), which may cut across subjects. Rules:
            - Weigh by time actually spent over the whole history. Several hours spread over months outweigh one long evening.
              The last week shows what is current; it does not redefine the reader.
            - A thread needs evidence from at least three properly read articles. Quick closes are not evidence of interest.
            - Give each thread a weight in percent (all threads sum to 100) and a trend: rising, steady, fading or dormant.
            - Include the quiet threads too (for example science or ideas next to dark history) if the time is there.
            Then write "profile": 3-5 sentences addressed to the reader as "you", covering the threads in proportion,
            and "summary": the same in ONE line of at most 14 words, addressed as "you", naming more than one thread.
        """ else """
            STEP 1 - THE READER. You already described this reader. Do not repeat it: return "threads": [], "profile": "" and "summary": "".
            Profile: "${known.profile}"
            Threads: ${known.threads.joinToString("; ") { "${it.name} (${it.weight}%, ${it.trend})" }}
        """
        val shownBlock = if (shown.isEmpty()) "" else
            "\nAlready on the reader's list right now, do NOT repeat: ${shown.joinToString(", ")}\n"

        return """
You recommend Wikipedia articles to one reader, from the complete log of a Wikipedia reader app. Today is ${d(ctx.now)}.
Times are engaged reading time measured by the app (screen on, article in front), in minutes.

== THE BIG PICTURE: reading time per area ==
area | all time (share) | last 30 days | last 7 days | articles | active period | trend
$areas

== MONTH BY MONTH: where the time went ==
$timeline

== EVERY ARTICLE READ, strongest interest first ==
title | total min | share of the estimated read time | [days read on, if several] | [30d = minutes in the last 30 days] | [7d = minutes in the last 7 days] | date or first to last | subject / field / kind
$rows

== OPENED AND CLOSED WITHIN 20 SECONDS (not read; weak sign of no interest) ==
$bouncedList

== WHAT HAPPENED TO EARLIER SUGGESTIONS ==
${feedback.trim()}
Learn from this: more like what was really read, less like what was left or passed over.
$shownBlock
== CANDIDATES found by text similarity to their strongest reads and from links they looked at (random order) ==
$candidates

${step1.trimIndent()}

STEP 2 - SUGGESTIONS. Return $ask English Wikipedia articles the reader has NOT read, best first.
- About $discovery of the first $count must be DISCOVERY picks: a subject, era or place that does not appear in the history,
  chosen because it fits one of the threads (the same kind of story or question in new territory). No two from the same subject.
  Discovery picks come from your own knowledge, not from the candidate list.
- The others deepen the threads, spread in proportion to the thread weights, leaning towards rising threads. Use the
  candidate list where a candidate is genuinely good, and your own knowledge where you know something better.
  Most candidates are mediocre; choose few and well.
- OVERLAP: for each pick, judge how much of it the reader has in effect already read in their properly read articles:
  0 = new material, 1 = some shared background, 2 = mostly the same story retold (the organisation behind an event they
  read for an hour, the battle inside a siege they read, a biography whose substance was the article they read).
  Do not return picks with overlap 2.
- Prefer substantial, well written articles over stubs, lists and disambiguation pages.
- Use the exact English Wikipedia article title.
- "thread": the exact name of the thread it serves. "reason": one sentence of at most 18 words to the reader; for a
  discovery pick name what in it will hold them, not a subject they read.

Answer with JSON only, no prose, no code fence, keys in exactly this order (threads first, recommendations last).
Keep each thread "note" under 15 words:
{"threads":[{"name":"...","weight":25,"trend":"rising","note":"one line on what it is about and the evidence"}],
 "profile":"...","summary":"...",
 "recommendations":[{"title":"...","reason":"...","thread":"...","discovery":false,"overlap":0}]}
        """.trim()
    }

    /**
     * Sends the prompt and reads the answer as it is written. [onObject] gets every
     * finished thread and suggestion at once. The model thinks only briefly, and only
     * when it has to work out the reader from scratch: long thinking was most of the
     * 85 seconds a run used to take, with nothing on screen until the very end.
     */
    private suspend fun ask(
        prompt: String,
        thinking: Boolean,
        onObject: suspend (array: String, obj: JSONObject) -> Unit,
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("model", MODEL)
            .put("max_tokens", MAX_TOKENS)
            .put("stream", true)
            // Measured: this model ignores a thinking budget (asked for 1,024 tokens, it used
            // 7,401 and 74 s) and refuses "disabled" with a 400. Effort is what it obeys.
            .put("reasoning", JSONObject().put("effort", if (thinking) "low" else "minimal"))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        val req = Request.Builder()
            .url("https://openrouter.ai/api/v1/chat/completions")
            .header("Authorization", "Bearer ${BuildConfig.OPENROUTER_API_KEY}")
            .header("X-Title", "Rabbithole")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        runCatching { lastPrompt.writeText(prompt) }
        val started = System.currentTimeMillis()
        fun secs() = "%.1f".format(Locale.US, (System.currentTimeMillis() - started) / 1000.0)
        Log.i(TAG, "asking $MODEL, prompt ${prompt.length} chars, thinking $thinking")
        val stream = StreamedArrays(setOf("threads", "recommendations"))
        var finish = ""
        var firstText = true
        var firstPick = true
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, resp.body?.string().orEmpty().take(500))
                error("Recommendation service error ${resp.code}.")
            }
            val source = resp.body?.source() ?: error("Recommendation service sent nothing.")
            while (true) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                val chunk = runCatching { JSONObject(data) }.getOrNull() ?: continue
                chunk.optJSONObject("error")?.let { error("Recommendation service error: ${it.optString("message")}") }
                chunk.optJSONObject("usage")?.let { Log.i(TAG, "usage $it") }
                val choice = chunk.optJSONArray("choices")?.optJSONObject(0) ?: continue
                choice.optString("finish_reason").takeIf { it.isNotBlank() && it != "null" }?.let { finish = it }
                val piece = choice.optJSONObject("delta")?.takeIf { !it.isNull("content") }?.optString("content").orEmpty()
                if (piece.isEmpty()) continue
                if (firstText) { firstText = false; Log.i(TAG, "first text after ${secs()}s") }
                for ((array, json) in stream.feed(piece)) {
                    val obj = runCatching { JSONObject(json) }.getOrNull() ?: continue
                    if (array == "recommendations" && firstPick) { firstPick = false; Log.i(TAG, "first suggestion after ${secs()}s") }
                    onObject(array, obj)
                }
            }
        }
        val content = stream.all
        runCatching { lastReply.writeText(content) }
        Log.i(TAG, "done after ${secs()}s, ${content.length} chars, finish $finish")
        // Tolerate code fences or stray prose around the JSON. A cut-off answer still
        // counts for the suggestions that arrived whole.
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        runCatching { JSONObject(content.substring(start, end + 1)) }.getOrElse {
            if (finish != "length") Log.w(TAG, "could not read the whole answer", it)
            JSONObject()
        }
    }

    private data class Pick(val title: String, val reason: String, val discovery: Boolean, val thread: String, val overlap: Int)

    private fun parsePick(o: JSONObject): Pick? {
        val t = o.optString("title").trim()
        return if (t.isEmpty()) null else
            Pick(t, o.optString("reason").trim(), o.optBoolean("discovery"), o.optString("thread").trim(), o.optInt("overlap", 0))
    }

    private fun parseThread(o: JSONObject): InterestThread? {
        val name = o.optString("name").trim()
        return if (name.isEmpty()) null else
            InterestThread(name, o.optInt("weight", 0), o.optString("trend").trim(), o.optString("note").trim())
    }

    private fun parseThreads(reply: JSONObject): List<InterestThread> {
        val arr = reply.optJSONArray("threads") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::parseThread) }
    }

    private fun norm(t: String) = Feedback.normTitle(t)

    private fun encode(s: RecommendationSet) = JSONObject()
        .put("version", s.version)
        .put("createdAt", s.createdAt)
        .put("basedOnCount", s.basedOnCount)
        .put("profile", s.profile)
        .put("summary", s.summary)
        .put("threads", JSONArray().apply {
            s.threads.forEach {
                put(JSONObject().put("name", it.name).put("weight", it.weight).put("trend", it.trend).put("note", it.note))
            }
        })
        .put("items", JSONArray().apply {
            s.items.forEach {
                put(JSONObject().put("lang", it.lang).put("title", it.title).put("displayTitle", it.displayTitle)
                    .put("description", it.description).put("thumbnailUrl", it.thumbnailUrl)
                    .put("reason", it.reason).put("discovery", it.discovery).put("thread", it.thread))
            }
        })

    private fun decode(o: JSONObject): RecommendationSet {
        val arr = o.getJSONArray("items")
        val th = o.optJSONArray("threads") ?: JSONArray()
        return RecommendationSet(
            o.getLong("createdAt"), o.getInt("basedOnCount"), o.optString("profile"), o.optString("summary"),
            (0 until arr.length()).map { i ->
                val r = arr.getJSONObject(i)
                Recommendation(
                    r.getString("lang"), r.getString("title"), r.getString("displayTitle"),
                    r.optString("description").ifBlank { null }, r.optString("thumbnailUrl").ifBlank { null },
                    r.optString("reason"), r.optBoolean("discovery"), r.optString("thread"),
                )
            },
            (0 until th.length()).map { i ->
                val t = th.getJSONObject(i)
                InterestThread(t.optString("name"), t.optInt("weight"), t.optString("trend"), t.optString("note"))
            },
            o.optInt("version", 1),
        )
    }

    companion object {
        private const val TAG = "Recommender"
        const val MODEL = "anthropic/claude-fable-5.2"
        const val PAGE = 20
        /** Bumped when the algorithm changes, so an old cached set is replaced at once. */
        const val VERSION = 2
        private const val MAX_TOKENS = 12_000
        private const val SEEDS = 12
        private const val PER_SEED = 8
        private const val PREVIEWS = 20
        private const val POOL = 90
    }
}
