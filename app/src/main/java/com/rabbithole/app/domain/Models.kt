package com.rabbithole.app.domain

/** Lightweight summary used across home, search and previews. */
data class ArticleSummary(
    val title: String,
    val displayTitle: String,
    val description: String?,
    val extract: String?,
    val thumbnailUrl: String?,
    val lang: String,
) {
    val id: String get() = "$lang:$title"
}

data class SearchResult(
    val title: String,
    val description: String?,
    val thumbnailUrl: String?,
)

/** Full article payload for the reader. */
data class ArticleContent(
    val summary: ArticleSummary,
    val html: String,
    val baseUrl: String,
    val wordCount: Int,
    /** Set when this is the saved offline copy (Wikipedia unreachable): when it was saved. */
    val savedCopyAt: Long? = null,
)
