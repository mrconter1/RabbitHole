package com.rabbithole.app.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.EventLog
import com.rabbithole.app.data.InterestThread
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.Recommendation
import com.rabbithole.app.data.Recommender
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.recs.Feedback
import com.rabbithole.app.data.recs.HIT_MS
import com.rabbithole.app.data.recs.PickTaps
import com.rabbithole.app.data.recs.PickTapsState
import com.rabbithole.app.data.recs.PicksJobs
import com.rabbithole.app.data.recs.Rating
import com.rabbithole.app.data.recs.PicksWorker
import com.rabbithole.app.data.remote.WikipediaRepository
import com.rabbithole.app.data.settings.SettingsRepository
import com.rabbithole.app.domain.ArticleSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FeaturedUi(
    val loading: Boolean = true,
    val articles: List<ArticleSummary> = emptyList(),
    val error: String? = null,
)

data class RecommendUi(
    val available: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val profile: String = "",
    val summary: String = "",
    val threads: List<InterestThread> = emptyList(),
    val items: List<Recommendation> = emptyList(),
    val error: String? = null,
    val taps: PickTapsState = PickTapsState(),
)

/** Less than this was a look, not a start. */
private const val STARTED_MS = 30_000L

class HomeViewModel(
    private val wikiRepo: WikipediaRepository,
    private val readingRepo: ReadingRepository,
    settingsRepo: SettingsRepository,
    private val recommender: Recommender,
    private val eventLog: EventLog,
    private val picksJobs: PicksJobs,
    private val taps: PickTaps,
) : ViewModel() {

    val homeLang: StateFlow<String> = settingsRepo.settings
        .map { it.homeLang }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "en")

    /** Articles worth going back to: really started and not read to the end. */
    val recent: StateFlow<List<ArticleEntity>> = readingRepo.observeAllArticles()
        .map { all -> all.filter { it.totalEngagedMs >= STARTED_MS && it.furthestProgress < 0.97f }.take(12) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _featured = MutableStateFlow(FeaturedUi())
    val featured: StateFlow<FeaturedUi> = _featured.asStateFlow()

    private val _picks = MutableStateFlow(
        recommender.cached().let {
            RecommendUi(
                available = recommender.hasKey, profile = it?.profile.orEmpty(), summary = it?.summary.orEmpty(),
                threads = it?.threads.orEmpty(), items = it?.items.orEmpty(),
            )
        }
    )

    /**
     * The suggestions minus anything really read since they were made (two minutes, [HIT_MS]).
     * A quick look to see what an article is about leaves it on the list.
     */
    val picks: StateFlow<RecommendUi> = combine(_picks, readingRepo.observeAllArticles(), taps.state) { ui, read, t ->
        val readProperly = read.filter { it.totalEngagedMs >= HIT_MS }.map { Feedback.normTitle(it.title) }.toSet()
        ui.copy(items = ui.items.filter { p -> Feedback.normTitle(p.title).let { it !in readProperly && it !in t.disliked } }, taps = t)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), _picks.value)

    private val seenToday = HashSet<String>()

    /**
     * A suggestion came on screen. Logged once per app run and day; the recommender
     * retires suggestions seen on several days and never opened, and learns from
     * which kind (discovery or deepening) gets read.
     */
    fun onPickSeen(pick: Recommendation, rank: Int) {
        val key = pick.title + "@" + System.currentTimeMillis() / 86_400_000L
        if (!seenToday.add(key)) return
        taps.seen(pick, rank)
    }

    fun onMore(p: Recommendation) = taps.more(p)
    fun onLess(p: Recommendation) = taps.less(p)
    fun onToggleSave(p: Recommendation) = taps.toggleSave(p, Feedback.normTitle(p.title) in picks.value.taps.saved)

    /** The article to ask about after a longer read, if any. */
    val ratingDue: StateFlow<ArticleEntity?> = combine(
        readingRepo.observeAllArticles(), readingRepo.observeAllSessions(), eventLog.observe(EventType.READ_RATING),
    ) { articles, sessions, ratings -> Rating.due(articles, sessions, ratings, System.currentTimeMillis()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Rated just now; the follow-up question is why they stopped. */
    private val _askStop = MutableStateFlow<ArticleEntity?>(null)
    val askStop: StateFlow<ArticleEntity?> = _askStop.asStateFlow()

    fun rate(a: ArticleEntity, answer: String?) {
        eventLog.log(EventType.READ_RATING, articleId = a.id, text = answer ?: "skipped")
        _askStop.value = if (answer != null) a else null
    }

    fun stopReason(a: ArticleEntity, reason: String?) {
        if (reason != null) eventLog.log(EventType.STOP_REASON, articleId = a.id, text = reason)
        _askStop.value = null
    }

    val savedCount: StateFlow<Int> = taps.state.map { it.saved.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    init {
        viewModelScope.launch {
            homeLang.collect { lang -> loadFeatured(lang) }
        }
        // The job decides for itself whether a refresh is due; asking is cheap.
        if (recommender.hasKey) picksJobs.run(PicksWorker.AUTO)
        // While a set is being made, show it growing: the first article lands seconds in.
        viewModelScope.launch {
            recommender.live.collect { set ->
                if (set != null && set.items.isNotEmpty()) {
                    _picks.value = _picks.value.copy(items = set.items, threads = set.threads.ifEmpty { _picks.value.threads })
                }
            }
        }
        viewModelScope.launch {
            var wasRunning = false
            picksJobs.state.collect { job ->
                val more = job.mode == PicksWorker.MORE
                if (job.running) {
                    wasRunning = true
                    // A silent automatic check shows no spinner unless it is the first set.
                    val show = job.mode != PicksWorker.AUTO || _picks.value.items.isEmpty()
                    _picks.value = _picks.value.copy(loading = show && !more, loadingMore = more, error = null)
                } else {
                    val set = recommender.cached()
                    _picks.value = _picks.value.copy(
                        loading = false, loadingMore = false,
                        profile = set?.profile ?: _picks.value.profile,
                        summary = set?.summary ?: _picks.value.summary,
                        threads = set?.threads ?: _picks.value.threads,
                        items = set?.items ?: _picks.value.items,
                        // An old failure from an earlier run is not news; only one seen happening is shown.
                        error = if (wasRunning) job.error else null,
                    )
                    wasRunning = false
                }
            }
        }
    }

    /** Asks for a fresh set of suggestions; the current ones stay visible until it lands. */
    fun refreshPicks() {
        if (_picks.value.loading || _picks.value.loadingMore) return
        _picks.value = _picks.value.copy(loading = true, error = null)
        picksJobs.run(PicksWorker.FORCE)
    }

    /** Appends another page of suggestions for the same profile, no repeats. */
    fun loadMorePicks() {
        if (_picks.value.loading || _picks.value.loadingMore) return
        _picks.value = _picks.value.copy(loadingMore = true, error = null)
        picksJobs.run(PicksWorker.MORE)
    }

    fun refresh() {
        viewModelScope.launch { loadFeatured(homeLang.value) }
    }

    private suspend fun loadFeatured(lang: String) {
        _featured.value = FeaturedUi(loading = true)
        val list = wikiRepo.featured(lang)
        _featured.value = if (list.isEmpty()) {
            FeaturedUi(loading = false, error = "Couldn't load featured articles.")
        } else {
            FeaturedUi(loading = false, articles = list)
        }
    }

    suspend fun search(lang: String, query: String) = wikiRepo.search(lang, query)
}
