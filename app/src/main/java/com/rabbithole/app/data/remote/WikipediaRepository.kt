package com.rabbithole.app.data.remote

import com.rabbithole.app.data.ProseLength
import com.rabbithole.app.data.remote.model.SummaryDto
import com.rabbithole.app.data.remote.model.TopicRequestDto
import com.rabbithole.app.domain.ArticleContent
import com.rabbithole.app.domain.ArticleSummary
import com.rabbithole.app.domain.SearchOutcome
import com.rabbithole.app.domain.SearchResult
import androidx.core.text.HtmlCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Fewer hits than this and the query is checked for a typo. */
private const val FEW_RESULTS = 3

class WikipediaRepository(private val service: WikipediaService) {

    private fun base(lang: String) = "https://$lang.wikipedia.org"

    private fun encodeTitle(title: String): String =
        URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "_")

    /** Public web URL for an article (used as WebView base so relative links resolve). */
    fun articleWebBase(lang: String) = "${base(lang)}/wiki/"

    suspend fun featured(lang: String): List<ArticleSummary> = withContext(Dispatchers.IO) {
        val feed = loadFeaturedFeed(lang) ?: return@withContext emptyList()
        val out = LinkedHashMap<String, ArticleSummary>()
        feed.tfa?.let { it.toSummary(lang)?.let { s -> out[s.id] = s } }
        feed.mostRead?.articles?.take(20)?.forEach { dto ->
            dto.toSummary(lang)?.let { s -> out.putIfAbsent(s.id, s) }
        }
        out.values.toList()
    }

    private suspend fun loadFeaturedFeed(lang: String) = runCatching {
        val today = LocalDate.now()
        try {
            service.featured(featuredUrl(lang, today))
        } catch (e: Exception) {
            // Today's feed may not be published yet in the user's timezone; fall back a day.
            service.featured(featuredUrl(lang, today.minusDays(1)))
        }
    }.getOrNull()

    private fun featuredUrl(lang: String, date: LocalDate): String {
        val fmt = DateTimeFormatter.ofPattern("yyyy/MM/dd")
        return "${base(lang)}/api/rest_v1/feed/featured/${date.format(fmt)}"
    }

    suspend fun summary(lang: String, title: String): ArticleSummary? =
        withContext(Dispatchers.IO) {
            runCatching {
                service.summary("${base(lang)}/api/rest_v1/page/summary/${encodeTitle(title)}")
                    .toSummary(lang)
            }.getOrNull()
        }

    /**
     * Searches [lang] Wikipedia. For English it also searches Swedish Wikipedia and turns
     * each Swedish hit into its English article (via the article's language link), so a
     * Swedish query like "kanelbulle" finds "Cinnamon roll". Results stay English only;
     * hits from both searches are interleaved by rank, duplicates removed.
     */
    suspend fun search(lang: String, query: String, limit: Int = 20): SearchOutcome = withContext(Dispatchers.IO) {
        val direct = searchAsTyped(lang, query, limit)
        if (query.isBlank() || direct.size >= FEW_RESULTS) return@withContext SearchOutcome(direct)
        // Hardly anything found is mostly a typo: try Wikipedia's own correction, then
        // titles spelled almost like the query.
        val corrected = suggestion(lang, query) ?: fuzzyTitle(lang, query) ?: return@withContext SearchOutcome(direct)
        val better = searchAsTyped(lang, corrected, limit)
        if (better.isEmpty()) SearchOutcome(direct)
        else SearchOutcome((better + direct).distinctBy { it.title }.take(limit), correctedTo = corrected)
    }

    private suspend fun suggestion(lang: String, query: String): String? = runCatching {
        val r = JSONObject(service.raw("${base(lang)}/w/api.php", mapOf(
            "action" to "query", "list" to "search", "srsearch" to query, "srlimit" to "1",
            "srinfo" to "suggestion", "format" to "json", "formatversion" to "2",
        )))
        r.optJSONObject("query")?.optJSONObject("searchinfo")?.optString("suggestion")?.ifBlank { null }
    }.getOrNull()

    private suspend fun fuzzyTitle(lang: String, query: String): String? = runCatching {
        JSONArray(service.raw("${base(lang)}/w/api.php", mapOf(
            "action" to "opensearch", "search" to query, "profile" to "fuzzy", "limit" to "1", "format" to "json",
        ))).optJSONArray(1)?.optString(0)?.ifBlank { null }
    }.getOrNull()

    /**
     * Well-known articles on a topic that Wikipedia's editors rate good or featured: the
     * most linked ones, from a random place in the list. Finds what neither the history
     * nor a model's favourites would. English only; empty on failure.
     */
    suspend fun notable(topic: String, limit: Int, offset: Int): List<SearchResult> = withContext(Dispatchers.IO) {
        val url = "${base("en")}/w/api.php?action=query&generator=search&gsrsort=incoming_links_desc&gsroffset=$offset" +
            "&prop=description&format=json&formatversion=2"
        suspend fun ask() = runCatching {
            service.search(url, "articletopic:$topic hastemplate:\"Good article|Featured article\"", limit).query?.pages.orEmpty()
                .mapNotNull { p -> p.title?.let { SearchResult(it, p.description, null) } }
        }.getOrElse { emptyList() }
        // This kind of search is now and then refused as "too busy"; a moment later it works.
        ask().ifEmpty { delay(2_500); ask() }
    }

    /** Length of an article's running text, or null when it cannot be fetched. */
    suspend fun proseWords(lang: String, title: String): Int? = withContext(Dispatchers.IO) {
        runCatching {
            ProseLength.ofHtml(service.articleHtml("${base(lang)}/api/rest_v1/page/html/${encodeTitle(title)}"))
        }.getOrNull()?.takeIf { it > 0 }
    }

    private suspend fun searchAsTyped(lang: String, query: String, limit: Int): List<SearchResult> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            if (lang != "en") return@withContext searchOne(lang, query, limit)
            coroutineScope {
                val english = async { searchOne("en", query, limit) }
                val viaSwedish = async { runCatching { swedishToEnglish(query, limit) }.getOrElse { emptyList() } }
                val a = english.await()
                val b = viaSwedish.await()
                val seen = HashSet<String>()
                val merged = ArrayList<SearchResult>()
                for (i in 0 until maxOf(a.size, b.size)) {
                    a.getOrNull(i)?.let { if (seen.add(it.title)) merged += it }
                    b.getOrNull(i)?.let { if (seen.add(it.title)) merged += it }
                }
                merged.take(limit)
            }
        }

    /** Swedish search hits mapped to their English articles, in Swedish relevance order. */
    private suspend fun swedishToEnglish(query: String, limit: Int): List<SearchResult> {
        val url = "${base("sv")}/w/api.php?action=query&generator=search" +
            "&prop=langlinks&lllang=en&lllimit=max&format=json&formatversion=2"
        val englishTitles = service.search(url, query, limit).query?.pages.orEmpty()
            .sortedBy { it.index ?: Int.MAX_VALUE }
            .mapNotNull { p -> p.langlinks?.firstOrNull { it.lang == "en" }?.title }
            .distinct()
        if (englishTitles.isEmpty()) return emptyList()
        // Thumbnails and English descriptions for those titles, in one request.
        val titles = URLEncoder.encode(englishTitles.joinToString("|"), "UTF-8")
        val details = service.pages(
            "${base("en")}/w/api.php?action=query&titles=$titles&redirects=1" +
                "&prop=pageimages%7Cdescription&piprop=thumbnail&pithumbsize=144" +
                "&format=json&formatversion=2"
        ).query?.pages.orEmpty().filter { it.title != null }.associateBy { it.title!! }
        return englishTitles.map { t ->
            val d = details[t]
            SearchResult(d?.title ?: t, d?.description, d?.thumbnail?.source)
        }
    }

    /**
     * Articles whose text is most like [title] (CirrusSearch "morelike:"): the
     * content-based neighbours used as recommendation candidates. Empty on failure.
     */
    suspend fun related(lang: String, title: String, limit: Int = 8): List<SearchResult> =
        searchOne(lang, "morelike:$title", limit)

    private suspend fun searchOne(lang: String, query: String, limit: Int): List<SearchResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                // generator=search + pageimages gives thumbnails and short descriptions
                // in one call; `index` restores relevance order (pages come unsorted).
                val url = "${base(lang)}/w/api.php?action=query&generator=search" +
                    "&prop=pageimages%7Cdescription&piprop=thumbnail&pithumbsize=144" +
                    "&format=json&formatversion=2"
                service.search(url, query, limit).query?.pages.orEmpty()
                    .sortedBy { it.index ?: Int.MAX_VALUE }
                    .mapNotNull { page ->
                        page.title?.let {
                            SearchResult(it, page.description, page.thumbnail?.source)
                        }
                    }
            }.getOrElse { emptyList() }
        }

    /**
     * Which of [targets] each of [sources] links to, as (source, target) title pairs using
     * the titles exactly as passed in. Batched 50x50 per request (the API maximum).
     * Throws on network failure so callers can retry later rather than record a wrong answer.
     */
    suspend fun linksBetween(
        lang: String,
        sources: Collection<String>,
        targets: Collection<String>,
    ): Set<Pair<String, String>> = withContext(Dispatchers.IO) {
        val found = HashSet<Pair<String, String>>()
        val wantedTargets = targets.associateBy { it.replace('_', ' ') }
        for (sourceChunk in sources.distinct().chunked(50)) {
            for (targetChunk in targets.distinct().chunked(50)) {
                val params = mapOf(
                    "action" to "query", "format" to "json", "formatversion" to "2",
                    "prop" to "links", "pllimit" to "max",
                    "titles" to sourceChunk.joinToString("|"),
                    "pltitles" to targetChunk.joinToString("|"),
                )
                var cont: Map<String, String> = emptyMap()
                do {
                    val r = service.linkQuery("${base(lang)}/w/api.php", params + cont)
                    // Map the API's normalized titles back to what the caller passed.
                    val back = r.query?.normalized.orEmpty()
                        .mapNotNull { n -> n.to?.let { to -> n.from?.let { to to it } } }.toMap()
                    r.query?.pages.orEmpty().forEach { page ->
                        val src = page.title?.let { back[it] ?: it } ?: return@forEach
                        page.links.orEmpty().forEach { l ->
                            val t = l.title ?: return@forEach
                            found += src to (wantedTargets[t] ?: t)
                        }
                    }
                    cont = r.cont.orEmpty()
                } while (cont.isNotEmpty())
            }
        }
        found
    }

    /** Titles that redirect to [title] (a link may point at one of these instead). */
    suspend fun redirectsTo(lang: String, title: String): List<String> = withContext(Dispatchers.IO) {
        val params = mapOf(
            "action" to "query", "format" to "json", "formatversion" to "2",
            "prop" to "redirects", "rdlimit" to "max", "redirects" to "1", "titles" to title,
        )
        val r = service.linkQuery("${base(lang)}/w/api.php", params)
        r.query?.pages.orEmpty().flatMap { p -> p.redirects.orEmpty().mapNotNull { it.title } } +
            r.query?.redirects.orEmpty().mapNotNull { it.from }
    }

    /**
     * Wikipedia's own topic labels for an article (Wikimedia's article-topic model, the
     * taxonomy behind "articletopic:" search), with scores 0..1, best first. Throws on
     * network failure so the caller can retry later.
     */
    suspend fun topics(lang: String, title: String): List<Pair<String, Double>> =
        withContext(Dispatchers.IO) {
            val r = service.topics(
                "https://api.wikimedia.org/service/lw/inference/v1/models/outlink-topic-model:predict",
                TopicRequestDto(pageTitle = title, lang = lang, threshold = 0.15),
            )
            r.prediction?.results.orEmpty()
                .mapNotNull { t -> t.topic?.let { it to (t.score ?: 0.0) } }
                .sortedByDescending { it.second }
        }

    /**
     * Wikidata's "instance of" class labels for each title ("human", "battle", "island"),
     * keyed by the title as passed in. Titles without a Wikidata item map to an empty
     * list. Two steps: the item ids from Wikipedia's page props (50 titles a request),
     * then every item's classes in one Wikidata query. Throws on network failure.
     */
    suspend fun wikidataClasses(lang: String, titles: List<String>): Map<String, List<String>> =
        withContext(Dispatchers.IO) {
            val qidOf = HashMap<String, String?>()
            for (chunk in titles.distinct().chunked(50)) {
                val r = service.linkQuery(
                    "${base(lang)}/w/api.php",
                    mapOf(
                        "action" to "query", "format" to "json", "formatversion" to "2",
                        "prop" to "pageprops", "ppprop" to "wikibase_item", "redirects" to "1",
                        "titles" to chunk.joinToString("|"),
                    ),
                )
                // Walk the API's renames back to the titles the caller passed.
                val unNormalize = r.query?.normalized.orEmpty().mapNotNull { n -> n.to?.let { it to n.from } }.toMap()
                val unRedirect = r.query?.redirects.orEmpty().mapNotNull { n -> n.to?.let { it to n.from } }.toMap()
                r.query?.pages.orEmpty().forEach { p ->
                    val t = p.title ?: return@forEach
                    val viaRedirect = unRedirect[t] ?: t
                    qidOf[unNormalize[viaRedirect] ?: viaRedirect] = p.pageprops?.wikibaseItem
                }
            }
            val qids = qidOf.values.filterNotNull().distinct()
            val classes = HashMap<String, MutableList<String>>()
            for (chunk in qids.chunked(150)) {
                val query = "SELECT ?item ?classLabel WHERE { VALUES ?item { " +
                    chunk.joinToString(" ") { "wd:$it" } +
                    " } ?item wdt:P31 ?class. SERVICE wikibase:label { bd:serviceParam wikibase:language \"en\". } }"
                service.sparql("https://query.wikidata.org/sparql", query).results?.bindings.orEmpty().forEach { b ->
                    val q = b["item"]?.value?.substringAfterLast('/') ?: return@forEach
                    val label = b["classLabel"]?.value ?: return@forEach
                    classes.getOrPut(q) { mutableListOf() } += label
                }
            }
            titles.associateWith { t -> qidOf[t]?.let { classes[it] }.orEmpty() }
        }

    /** Loads renderable HTML + the summary, returns a combined [ArticleContent]. */
    suspend fun articleContent(lang: String, title: String): ArticleContent? =
        withContext(Dispatchers.IO) {
            val summary = summary(lang, title) ?: return@withContext null
            val html = runCatching {
                service.articleHtml("${base(lang)}/api/rest_v1/page/html/${encodeTitle(title)}")
            }.getOrNull() ?: return@withContext null
            ArticleContent(
                summary = summary,
                html = html,
                baseUrl = articleWebBase(lang),
                wordCount = ProseLength.ofHtml(html),
            )
        }
}

private fun SummaryDto.toSummary(lang: String): ArticleSummary? {
    val t = title ?: return null
    return ArticleSummary(
        title = t,
        displayTitle = (displayTitle ?: t).stripHtml(),
        description = description,
        extract = extract,
        thumbnailUrl = thumbnail?.source ?: originalImage?.source,
        lang = this.lang ?: lang,
    )
}

/** Plain text from Wikipedia's HTML display title: tags removed and entities decoded (&#039; -> '). */
fun String.stripHtml(): String =
    HtmlCompat.fromHtml(this, HtmlCompat.FROM_HTML_MODE_LEGACY).toString().trim()
