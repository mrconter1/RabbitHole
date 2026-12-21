package com.rabbithole.app.data.remote

import com.rabbithole.app.data.remote.model.FeaturedFeedDto
import com.rabbithole.app.data.remote.model.GenSearchResponseDto
import com.rabbithole.app.data.remote.model.LinkQueryResponseDto
import com.rabbithole.app.data.remote.model.SparqlResponseDto
import com.rabbithole.app.data.remote.model.SummaryDto
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import com.rabbithole.app.data.remote.model.TopicRequestDto
import com.rabbithole.app.data.remote.model.TopicResponseDto
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.QueryMap
import retrofit2.http.Url

/**
 * Wikimedia REST + Action API. Base URLs vary by language, so absolute [Url]s are built
 * in [WikipediaRepository] and passed through here.
 */
interface WikipediaService {

    @GET
    suspend fun summary(@Url url: String): SummaryDto

    @GET
    suspend fun featured(@Url url: String): FeaturedFeedDto

    @GET
    suspend fun articleHtml(@Url url: String): String

    @GET
    suspend fun search(
        @Url url: String,
        @Query("gsrsearch") query: String,
        @Query("gsrlimit") limit: Int,
    ): GenSearchResponseDto

    /** A plain Action API query whose result has the same shape as a search (pages list). */
    @GET
    suspend fun pages(@Url url: String): GenSearchResponseDto

    @GET
    suspend fun raw(@Url url: String, @QueryMap params: Map<String, String>): String

    @GET
    suspend fun linkQuery(@Url url: String, @QueryMap params: Map<String, String>): LinkQueryResponseDto

    @FormUrlEncoded
    @POST
    suspend fun sparql(
        @Url url: String,
        @Field("query") query: String,
        @Field("format") format: String = "json",
    ): SparqlResponseDto

    @POST
    suspend fun topics(@Url url: String, @Body body: TopicRequestDto): TopicResponseDto
}
