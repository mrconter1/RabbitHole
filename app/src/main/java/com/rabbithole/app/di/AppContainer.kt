package com.rabbithole.app.di

import android.content.Context
import com.rabbithole.app.data.ArticleTextStore
import com.rabbithole.app.data.EventLog
import com.rabbithole.app.data.ImageCache
import com.rabbithole.app.data.LegacyEdgeClassifier
import com.rabbithole.app.data.LengthRepairer
import com.rabbithole.app.data.ReadingList
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.Recommender
import com.rabbithole.app.data.recs.PickTaps
import com.rabbithole.app.data.recs.PicksJobs
import com.rabbithole.app.data.TopicFetcher
import com.rabbithole.app.data.local.RabbitDatabase
import com.rabbithole.app.data.remote.WikipediaRepository
import com.rabbithole.app.data.remote.WikipediaService
import com.rabbithole.app.data.settings.SettingsRepository
import com.squareup.moshi.Moshi
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.converter.scalars.ScalarsConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Manual dependency container. Constructed once by [com.rabbithole.app.RabbitholeApp]
 * and exposed to ViewModels via a factory.
 */
class AppContainer(context: Context) {

    private val userAgent =
        "Rabbithole/0.1 (https://github.com/mrconter1/RabbitHole; on-device Wikipedia reader)"

    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("User-Agent", userAgent)
                .header("Accept", "application/json, text/html")
                .build()
            chain.proceed(req)
        }
        .addInterceptor(HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        })
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val moshi: Moshi = Moshi.Builder().build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl("https://en.wikipedia.org/")
        .client(okHttp)
        .addConverterFactory(ScalarsConverterFactory.create())
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    private val service: WikipediaService = retrofit.create(WikipediaService::class.java)

    val wikiRepository: WikipediaRepository = WikipediaRepository(service)

    private val db: RabbitDatabase = RabbitDatabase.get(context)

    val eventLog: EventLog = EventLog(db.eventDao())

    val readingRepository: ReadingRepository = ReadingRepository(
        db.articleDao(), db.sessionDao(), db.graphDao(), db.nodePositionDao(), db.eventDao(),
    )

    val settingsRepository: SettingsRepository = SettingsRepository(context)

    val legacyEdgeClassifier: LegacyEdgeClassifier = LegacyEdgeClassifier(eventLog, wikiRepository)

    val topicFetcher: TopicFetcher = TopicFetcher(eventLog, readingRepository, wikiRepository)

    val readingList: ReadingList = ReadingList(eventLog)

    /** Every opened article's text, kept forever (newest version only). */
    val articleTextStore: ArticleTextStore = ArticleTextStore(context)

    val pickTaps: PickTaps = PickTaps(eventLog, readingList)

    val lengthRepairer: LengthRepairer = LengthRepairer(eventLog, readingRepository, articleTextStore, wikiRepository)

    /** LLM reading suggestions from the whole read history. */
    val recommender: Recommender = Recommender(context, okHttp, readingRepository, eventLog, wikiRepository, topicFetcher)

    /** Runs the recommender as a background job, so it survives leaving the app. */
    val picksJobs: PicksJobs = PicksJobs(context)

    /** Article images, kept for 30 days. */
    val imageCache: ImageCache = ImageCache(context, okHttp)
}
