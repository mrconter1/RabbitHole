package com.rabbithole.app.data.remote.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class SummaryDto(
    @Json(name = "title") val title: String? = null,
    @Json(name = "displaytitle") val displayTitle: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "extract") val extract: String? = null,
    @Json(name = "thumbnail") val thumbnail: ImageDto? = null,
    @Json(name = "originalimage") val originalImage: ImageDto? = null,
    @Json(name = "lang") val lang: String? = null,
    @Json(name = "content_urls") val contentUrls: ContentUrlsDto? = null,
)

@JsonClass(generateAdapter = true)
data class ImageDto(
    @Json(name = "source") val source: String? = null,
    @Json(name = "width") val width: Int? = null,
    @Json(name = "height") val height: Int? = null,
)

@JsonClass(generateAdapter = true)
data class ContentUrlsDto(
    @Json(name = "desktop") val desktop: UrlSetDto? = null,
    @Json(name = "mobile") val mobile: UrlSetDto? = null,
)

@JsonClass(generateAdapter = true)
data class UrlSetDto(
    @Json(name = "page") val page: String? = null,
)

// ---- Featured feed ----

@JsonClass(generateAdapter = true)
data class FeaturedFeedDto(
    @Json(name = "tfa") val tfa: SummaryDto? = null,
    @Json(name = "mostread") val mostRead: MostReadDto? = null,
)

@JsonClass(generateAdapter = true)
data class MostReadDto(
    @Json(name = "articles") val articles: List<SummaryDto>? = null,
)

// ---- Search (Action API, generator=search + pageimages for thumbnails) ----

@JsonClass(generateAdapter = true)
data class GenSearchResponseDto(
    @Json(name = "query") val query: GenSearchQueryDto? = null,
)

@JsonClass(generateAdapter = true)
data class GenSearchQueryDto(
    @Json(name = "pages") val pages: List<GenSearchPageDto>? = null,
)

@JsonClass(generateAdapter = true)
data class GenSearchPageDto(
    @Json(name = "title") val title: String? = null,
    @Json(name = "index") val index: Int? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "thumbnail") val thumbnail: ImageDto? = null,
    /** Present when requested with prop=langlinks: the same article in other languages. */
    @Json(name = "langlinks") val langlinks: List<LangLinkDto>? = null,
)

@JsonClass(generateAdapter = true)
data class LangLinkDto(
    @Json(name = "lang") val lang: String? = null,
    @Json(name = "title") val title: String? = null,
)

// ---- Link check (Action API, prop=links with pltitles, or prop=redirects) ----

@JsonClass(generateAdapter = true)
data class LinkQueryResponseDto(
    @Json(name = "query") val query: LinkQueryDto? = null,
    /** Continuation parameters to send with the next request, if the result is partial. */
    @Json(name = "continue") val cont: Map<String, String>? = null,
)

@JsonClass(generateAdapter = true)
data class LinkQueryDto(
    @Json(name = "normalized") val normalized: List<TitleMapDto>? = null,
    @Json(name = "redirects") val redirects: List<TitleMapDto>? = null,
    @Json(name = "pages") val pages: List<LinkPageDto>? = null,
)

@JsonClass(generateAdapter = true)
data class TitleMapDto(
    @Json(name = "from") val from: String? = null,
    @Json(name = "to") val to: String? = null,
)

@JsonClass(generateAdapter = true)
data class LinkPageDto(
    @Json(name = "title") val title: String? = null,
    @Json(name = "pageprops") val pageprops: PagePropsDto? = null,
    @Json(name = "links") val links: List<TitleDto>? = null,
    @Json(name = "redirects") val redirects: List<TitleDto>? = null,
)

@JsonClass(generateAdapter = true)
data class TitleDto(
    @Json(name = "title") val title: String? = null,
)

// ---- Article topics (Wikimedia Lift Wing outlink-topic-model) ----

@JsonClass(generateAdapter = true)
data class TopicRequestDto(
    @Json(name = "page_title") val pageTitle: String,
    @Json(name = "lang") val lang: String,
    @Json(name = "threshold") val threshold: Double,
)

@JsonClass(generateAdapter = true)
data class TopicResponseDto(
    @Json(name = "prediction") val prediction: TopicPredictionDto? = null,
)

@JsonClass(generateAdapter = true)
data class TopicPredictionDto(
    @Json(name = "results") val results: List<TopicScoreDto>? = null,
)

@JsonClass(generateAdapter = true)
data class TopicScoreDto(
    @Json(name = "topic") val topic: String? = null,
    @Json(name = "score") val score: Double? = null,
)

@JsonClass(generateAdapter = true)
data class PagePropsDto(
    @Json(name = "wikibase_item") val wikibaseItem: String? = null,
)

// ---- Wikidata query service (SPARQL), for "instance of" class labels ----

@JsonClass(generateAdapter = true)
data class SparqlResponseDto(
    @Json(name = "results") val results: SparqlResultsDto? = null,
)

@JsonClass(generateAdapter = true)
data class SparqlResultsDto(
    @Json(name = "bindings") val bindings: List<Map<String, SparqlValueDto>>? = null,
)

@JsonClass(generateAdapter = true)
data class SparqlValueDto(
    @Json(name = "value") val value: String? = null,
)
