package com.rabbithole.app.data.remote

import com.rabbithole.app.data.remote.model.SummaryDto
import com.rabbithole.app.domain.ArticleContent
import com.rabbithole.app.domain.ArticleSummary
import com.rabbithole.app.domain.SearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter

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

    suspend fun search(lang: String, query: String, limit: Int = 20): List<SearchResult> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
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
                wordCount = estimateWordCount(html),
            )
        }

    /** Rough word count from rendered HTML by stripping tags. */
    private fun estimateWordCount(html: String): Int {
        val text = html
            .replace(Regex("(?s)<script.*?</script>"), " ")
            .replace(Regex("(?s)<style.*?</style>"), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("&[a-zA-Z#0-9]+;"), " ")
        val words = text.trim().split(Regex("\\s+")).filter { it.any(Char::isLetterOrDigit) }
        return words.size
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

private fun String.stripHtml(): String = replace(Regex("<[^>]+>"), "")
