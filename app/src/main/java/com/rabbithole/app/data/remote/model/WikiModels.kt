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

// ---- Search (Action API) ----

@JsonClass(generateAdapter = true)
data class SearchResponseDto(
    @Json(name = "query") val query: SearchQueryDto? = null,
)

@JsonClass(generateAdapter = true)
data class SearchQueryDto(
    @Json(name = "search") val search: List<SearchHitDto>? = null,
)

@JsonClass(generateAdapter = true)
data class SearchHitDto(
    @Json(name = "title") val title: String? = null,
    @Json(name = "snippet") val snippet: String? = null,
    @Json(name = "wordcount") val wordCount: Int? = null,
)
